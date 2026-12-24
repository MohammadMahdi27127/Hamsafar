package app.hamsafar.android.feature.sms

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * Durable, process-death-safe processing of one SMS ingestion record against the
 * active rule set. Runs entirely on-device.
 *
 * Lifecycle:
 *  1. Load the ingest record; no-op if already processed/skipped (idempotent).
 *  2. Sensitive filter (OTP / auth) runs BEFORE extraction — such messages are
 *     marked skipped and never evaluated, extracted, or notified.
 *  3. Load active rules; if none, mark processed.
 *  4. Deterministic local extraction ([SmsExtractor]).
 *  5. Rule evaluation ([SmsRuleEngine]) → executions + sanitized matches.
 *  6. Post-processing: persist matches, post deduped privacy-aware notifications
 *     (respecting quiet hours) and create pending Planner proposals. Raw bodies
 *     are never copied into any of these records.
 *  7. Mark processed and purge expired raw bodies per retention policy.
 *
 * Security invariants: no raw SMS body leaves this worker; no network call is
 * made here; notification dedup is enforced by the persistent store.
 */
class SmsProcessingWorker(
    appContext: Context,
    params: WorkerParameters,
    private val dependencies: SmsDependencies,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val recordId = inputData.getString(SmsScheduler.KEY_RECORD_ID) ?: return Result.failure()
        val store = dependencies.store()

        return try {
            process(recordId, store)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "SMS processing failed (record=$recordId, attempt=${runAttemptCount + 1})", e)
            runCatching {
                if (runAttemptCount + 1 < MAX_ATTEMPTS) {
                    store.markRetryPending(recordId, "processing_error")
                } else {
                    store.markFailed(recordId, "processing_error")
                }
            }
            if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    private suspend fun process(recordId: String, store: SmsLocalStore) {
        val startedAt = dependencies.clockMs()
        val record = store.recordById(recordId) ?: return

        // Atomic CAS claim: only one worker may transition a pending record to
        // PROCESSING; duplicate WorkManager runs exit without side effects.
        if (!store.claimProcessing(recordId, MAX_ATTEMPTS)) return

        // 1. Sensitive pre-filter — before any extraction or derived storage.
        if (SmsSensitiveFilter.isSensitiveAuto(record.body)) {
            store.markSkipped(recordId, "sensitive_otp")
            return
        }

        // 2. Active monitoring rules.
        val rules = store.activeRules()
        if (rules.isEmpty()) {
            store.markProcessed(recordId, dependencies.clockMs())
            return
        }

        // 3. Deterministic local extraction.
        val extraction = SmsExtractor.extract(record.body)

        // 4. Evaluate every rule.
        val engine = SmsRuleEngine(dependencies.clockMs)
        val outcome = engine.evaluateAll(record, rules, extraction)
        val now = dependencies.clockMs()

        // 5. Persist sanitized executions.
        for (evaluation in outcome.evaluations) {
            store.insertExecution(
                SmsRuleExecutionRecord(
                    id = UUID.randomUUID().toString(),
                    ruleId = evaluation.ruleId,
                    recordId = record.id,
                    startedAtEpochMs = startedAt,
                    completedAtEpochMs = now,
                    outcome = when {
                        evaluation.matched -> "matched"
                        evaluation.skipReason == "outside_schedule" -> "skipped_schedule"
                        evaluation.skipReason == "invalid_spec" -> "error"
                        else -> "not_matched"
                    },
                    confidenceScore = evaluation.confidence,
                    errorCode = evaluation.skipReason,
                    detailJson = "{\"matchedConditions\":${evaluation.matchedConditions.size}}",
                ),
            )
        }

        // 6. Persist matches + notifications + proposals.
        val notifier = dependencies.notifier(applicationContext)
        notifier.ensureChannels()

        for (match in outcome.matches) {
            store.insertMatch(match)

            val spec = SmsRuleCodec.decodeOrNull(store.ruleById(match.ruleId)?.specJson)
            val existingDelivery = store.notificationByMatchId(match.matchId)
            if (existingDelivery?.status != SmsRoomStore.NOTIFY_DELIVERED &&
                existingDelivery?.status != SmsRoomStore.NOTIFY_CANCELLED
            ) {
                val notifyAction = spec?.actions?.filterIsInstance<SmsAction.NotifyUser>()?.firstOrNull()
                val channelId = notifyAction?.channelId?.takeIf { it.isNotBlank() }
                    ?: if (notifyAction?.importance == "high") SmsNotifier.CHANNEL_IMPORTANT
                    else SmsNotifier.CHANNEL_DEFAULT
                val deliveryId = existingDelivery?.id ?: UUID.randomUUID().toString()

                if (engine.isWithinQuietHours(spec?.schedule, now)) {
                    if (existingDelivery == null) {
                        store.insertNotificationDelivery(
                            SmsNotificationDeliveryRecord(
                                id = deliveryId,
                                matchId = match.matchId,
                                notificationId = 0,
                                channelId = channelId,
                                status = SmsRoomStore.NOTIFY_SUPPRESSED,
                                postedAtEpochMs = now,
                                updatedAtEpochMs = now,
                            ),
                        )
                    } else {
                        store.updateNotificationDelivery(
                            deliveryId,
                            SmsRoomStore.NOTIFY_SUPPRESSED,
                            existingDelivery.notificationId,
                            now,
                        )
                    }
                    // Durable deferred delivery at the end of quiet hours.
                    SmsScheduler.enqueueNotificationDelivery(
                        applicationContext,
                        match.matchId,
                        engine.quietHoursRemainingMs(spec?.schedule, now),
                    )
                } else {
                    if (existingDelivery == null) {
                        store.insertNotificationDelivery(
                            SmsNotificationDeliveryRecord(
                                id = deliveryId,
                                matchId = match.matchId,
                                notificationId = 0,
                                channelId = channelId,
                                status = SmsRoomStore.NOTIFY_CLAIMED,
                                postedAtEpochMs = now,
                                updatedAtEpochMs = now,
                            ),
                        )
                    } else {
                        store.updateNotificationDelivery(
                            deliveryId,
                            SmsRoomStore.NOTIFY_CLAIMED,
                            existingDelivery.notificationId,
                            now,
                        )
                    }
                    val notificationId = notifier.notifyMatch(match, channelId)
                    if (notificationId != null) {
                        store.updateNotificationDelivery(
                            deliveryId,
                            SmsRoomStore.NOTIFY_DELIVERED,
                            notificationId,
                            dependencies.clockMs(),
                        )
                    } else {
                        // Notification permission/channel may be temporarily
                        // unavailable; keep a durable retry instead of losing it.
                        store.updateNotificationDelivery(
                            deliveryId,
                            SmsRoomStore.NOTIFY_RETRY_PENDING,
                            0,
                            dependencies.clockMs(),
                        )
                        SmsScheduler.enqueueNotificationDelivery(
                            applicationContext,
                            match.matchId,
                            15_000L,
                        )
                    }
                }
            }

            val proposalAction = spec?.actions?.filterIsInstance<SmsAction.CreatePlannerProposal>()?.firstOrNull()
            if (proposalAction != null) {
                store.insertPendingProposal(
                    SmsPendingProposalRecord(
                        proposalId = UUID.randomUUID().toString(),
                        matchId = match.matchId,
                        ruleId = match.ruleId,
                        summary = proposalAction.proposalSummary,
                        itemsJson = match.extractionJson,
                        status = "pending",
                        createdAtEpochMs = now,
                        resolvedAtEpochMs = null,
                    ),
                )
            }
        }

        // 7. Finish + retention.
        store.markProcessed(recordId, dependencies.clockMs())
        runCatching { store.purgeExpiredRaw(SmsRoomStore.DEFAULT_RETENTION_MS, dependencies.clockMs()) }
    }

    private companion object {
        const val TAG = "SmsProcessingWorker"
        const val MAX_ATTEMPTS = 3
    }
}
