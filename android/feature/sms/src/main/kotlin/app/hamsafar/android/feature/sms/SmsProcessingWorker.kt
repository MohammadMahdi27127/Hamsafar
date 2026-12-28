package app.hamsafar.android.feature.sms

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException

/**
 * Durable, process-death-safe processing of one SMS ingestion record against the
 * active rule set. Runs entirely on-device.
 *
 * Identity is deterministic: execution, match, notification-delivery and
 * pending-proposal ids are derived from the opaque ingest record id + rule id
 * (namespaced by owner), so retries/process death cannot create duplicate
 * logical records. All writes are fenced by the account purge generation.
 *
 * The raw body never leaves this worker; no network call is made here.
 */
class SmsProcessingWorker(
    appContext: Context,
    params: WorkerParameters,
    private val dependencies: SmsDependencies,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val recordId = inputData.getString(SmsScheduler.KEY_RECORD_ID) ?: return Result.failure()
        val inputOwner = inputData.getString(SmsScheduler.KEY_OWNER_KEY)
        val currentOwner = dependencies.currentOwnerKey()
        if (inputOwner != null && inputOwner != currentOwner) return Result.success()
        val ownerKey = inputOwner ?: currentOwner
        val store = dependencies.storeFor(ownerKey)

        return try {
            process(recordId, store, ownerKey)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "SMS processing failed (record=$recordId, attempt=${runAttemptCount + 1})", e)
            if (isOwnerActive(ownerKey)) {
                runCatching {
                    if (runAttemptCount + 1 < MAX_ATTEMPTS) {
                        store.markRetryPending(recordId, "processing_error")
                    } else {
                        store.markFailed(recordId, "processing_error")
                    }
                }
            }
            if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    private suspend fun process(recordId: String, store: SmsLocalStore, ownerKey: String) {
        if (!isOwnerActive(ownerKey)) return
        if (!SmsPermissions.hasMonitoringPermission(applicationContext)) {
            store.markSkipped(recordId, "permission_revoked")
            return
        }
        val generation = store.currentGeneration()
        val startedAt = dependencies.clockMs()
        val record = store.recordById(recordId) ?: return

        // Atomic CAS claim: only one worker may transition a pending record to
        // PROCESSING; duplicate WorkManager runs exit without side effects.
        if (!store.claimProcessing(recordId, MAX_ATTEMPTS)) return
        if (!isStillCurrent(store, generation, ownerKey)) return

        // 1. Sensitive pre-filter — before any extraction or derived storage.
        if (SmsSensitiveFilter.isSensitiveAuto(record.body)) {
            store.markSkipped(recordId, "sensitive_otp")
            return
        }

        // 2. General local intelligence always runs, independently of rules.
        val extraction = SmsExtractor.extract(record.body)
        val analysis = SmsLocalIntelligence.analyze(record, extraction)
        if (analysis.importanceScore >= SmsLocalIntelligence.IMPORTANT_THRESHOLD) {
            store.upsertAnalysis(analysis, generation)
            val generalMatch = SmsMatchRecord(
                matchId = analysis.analysisId, ruleId = GENERAL_RULE_ID, recordId = record.id,
                senderLabel = SmsSenderResolver.masked(record.senderAddress),
                matchedAtEpochMs = analysis.analyzedAtEpochMs, extractionJson = analysis.extractionJson,
                confidenceScore = analysis.confidence, confidenceBucket = extraction.bucket.name,
                feedbackUseful = null, feedbackNote = null,
            )
            store.insertMatchFenced(generalMatch, generation)
            if (store.notificationByMatchId(generalMatch.matchId) == null) {
                store.insertNotificationDeliveryFenced(
                    SmsNotificationDeliveryRecord(
                        id = SmsIdentity.notificationDeliveryId(ownerKey, generalMatch.matchId),
                        matchId = generalMatch.matchId, notificationId = 0,
                        channelId = SmsNotifier.CHANNEL_IMPORTANT, status = SmsRoomStore.NOTIFY_PENDING,
                        postedAtEpochMs = analysis.analyzedAtEpochMs, updatedAtEpochMs = analysis.analyzedAtEpochMs,
                    ), generation,
                )
            }
            SmsScheduler.enqueueNotificationDelivery(applicationContext, generalMatch.matchId, ownerKey)
        }

        // 3. Deterministic local extraction + user-rule evaluation.
        val rules = store.activeRules()
        val engine = SmsRuleEngine(dependencies.clockMs)
        val outcome = engine.evaluateAll(record, rules, extraction, ownerKey)
        val now = dependencies.clockMs()

        // 4. Persist sanitized executions with deterministic ids.
        for (evaluation in outcome.evaluations) {
            if (!isStillCurrent(store, generation, ownerKey)) return
            store.insertExecutionFenced(
                SmsRuleExecutionRecord(
                    id = SmsIdentity.executionId(ownerKey, record.id, evaluation.ruleId),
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
                generation,
            )
        }

        // 5. Persist deterministic matches, durable notification records and
        //    pending proposals. Actual notification posting is performed only
        //    by SmsNotificationDeliveryWorker via an atomic claim.
        for (match in outcome.matches) {
            if (!isStillCurrent(store, generation, ownerKey)) return
            store.insertMatchFenced(match, generation)

            val spec = SmsRuleCodec.decodeOrNull(store.ruleById(match.ruleId)?.specJson)
            val notifyAction = spec?.actions?.filterIsInstance<SmsAction.NotifyUser>()?.firstOrNull()
            if (spec != null && notifyAction != null) {
                var delivery = store.notificationByMatchId(match.matchId)
                if (delivery == null) {
                    val channelId = notifyAction.channelId.takeIf { it.isNotBlank() }
                        ?: SmsNotifier.CHANNEL_DEFAULT
                    val inQuietHours = engine.isWithinQuietHours(spec.schedule, now)
                    store.insertNotificationDeliveryFenced(
                        SmsNotificationDeliveryRecord(
                            id = SmsIdentity.notificationDeliveryId(ownerKey, match.matchId),
                            matchId = match.matchId,
                            notificationId = 0,
                            channelId = channelId,
                            status = if (inQuietHours) SmsRoomStore.NOTIFY_SUPPRESSED
                            else SmsRoomStore.NOTIFY_PENDING,
                            postedAtEpochMs = now,
                            updatedAtEpochMs = now,
                        ),
                        generation,
                    )
                    delivery = store.notificationByMatchId(match.matchId)
                }

                if (delivery != null && isStillCurrent(store, generation, ownerKey)) {
                    if (delivery.status == SmsRoomStore.NOTIFY_PENDING ||
                        delivery.status == SmsRoomStore.NOTIFY_RETRY_PENDING ||
                        delivery.status == SmsRoomStore.NOTIFY_SUPPRESSED
                    ) {
                        val delay = if (delivery.status == SmsRoomStore.NOTIFY_SUPPRESSED) {
                            engine.quietHoursRemainingMs(spec.schedule, now)
                        } else {
                            0L
                        }
                        SmsScheduler.enqueueNotificationDelivery(
                            applicationContext,
                            match.matchId,
                            ownerKey,
                            delay,
                        )
                    }
                }
            }

            val proposalAction = spec?.actions?.filterIsInstance<SmsAction.CreatePlannerProposal>()?.firstOrNull()
            if (proposalAction != null && isStillCurrent(store, generation, ownerKey)) {
                store.insertPendingProposalFenced(
                    SmsPendingProposalRecord(
                        proposalId = SmsIdentity.proposalId(ownerKey, match.matchId, match.ruleId),
                        matchId = match.matchId,
                        ruleId = match.ruleId,
                        summary = proposalAction.proposalSummary,
                        itemsJson = match.extractionJson,
                        status = "pending",
                        createdAtEpochMs = now,
                        resolvedAtEpochMs = null,
                    ),
                    generation,
                )
            }
        }

        // 6. Finish + raw retention (sanitized history is never purged here).
        if (isStillCurrent(store, generation, ownerKey)) {
            store.markProcessed(recordId, dependencies.clockMs())
            runCatching {
                store.purgeExpiredRaw(SmsRoomStore.DEFAULT_RETENTION_MS, dependencies.clockMs())
            }
        }
    }

    private fun isOwnerActive(ownerKey: String): Boolean =
        dependencies.currentOwnerKey() == ownerKey

    private suspend fun isStillCurrent(
        store: SmsLocalStore,
        generation: Long,
        ownerKey: String,
    ): Boolean = isOwnerActive(ownerKey) && store.currentGeneration() == generation

    private companion object {
        const val TAG = "SmsProcessingWorker"
        const val MAX_ATTEMPTS = 3
        const val GENERAL_RULE_ID = "__general_sms_importance__"
    }
}
