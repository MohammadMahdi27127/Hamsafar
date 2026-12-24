package app.hamsafar.android.feature.sms

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException

/**
 * Durable notification delivery worker.
 *
 * Driven by persistent match/delivery/rule records, so process death or
 * retries cannot lose a notification or create a duplicate after delivery.
 * Quiet-hours matches remain SUPPRESSED and are rescheduled for the end of
 * the window instead of being discarded. No raw SMS body is ever posted.
 */
class SmsNotificationDeliveryWorker(
    appContext: Context,
    params: WorkerParameters,
    private val dependencies: SmsDependencies,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val matchId = inputData.getString(SmsScheduler.KEY_MATCH_ID) ?: return Result.failure()
        val store = dependencies.store()
        return try {
            deliver(matchId, store)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            val delivery = runCatching { store.notificationByMatchId(matchId) }.getOrNull()
            if (runAttemptCount + 1 < MAX_ATTEMPTS && delivery != null) {
                runCatching {
                    store.updateNotificationDelivery(
                        delivery.id,
                        SmsRoomStore.NOTIFY_RETRY_PENDING,
                        delivery.notificationId,
                        dependencies.clockMs(),
                    )
                }
                Result.retry()
            } else {
                if (delivery != null) {
                    runCatching {
                        store.updateNotificationDelivery(
                            delivery.id,
                            SmsRoomStore.NOTIFY_FAILED,
                            delivery.notificationId,
                            dependencies.clockMs(),
                        )
                    }
                }
                Result.failure()
            }
        }
    }

    private suspend fun deliver(matchId: String, store: SmsLocalStore) {
        val match = store.matchById(matchId) ?: return
        val delivery = store.notificationByMatchId(matchId) ?: return
        if (delivery.status == SmsRoomStore.NOTIFY_DELIVERED ||
            delivery.status == SmsRoomStore.NOTIFY_CANCELLED
        ) {
            return
        }
        val spec = SmsRuleCodec.decodeOrNull(store.ruleById(match.ruleId)?.specJson)
        val now = dependencies.clockMs()
        val engine = SmsRuleEngine(dependencies.clockMs)
        if (engine.isWithinQuietHours(spec?.schedule, now)) {
            store.updateNotificationDelivery(
                delivery.id,
                SmsRoomStore.NOTIFY_SUPPRESSED,
                delivery.notificationId,
                now,
            )
            SmsScheduler.enqueueNotificationDelivery(
                applicationContext,
                matchId,
                engine.quietHoursRemainingMs(spec?.schedule, now),
                replaceExisting = false,
            )
            return
        }

        store.updateNotificationDelivery(
            delivery.id,
            SmsRoomStore.NOTIFY_CLAIMED,
            delivery.notificationId,
            now,
        )
        val notifier = dependencies.notifier(applicationContext)
        notifier.ensureChannels()
        val notificationId = notifier.notifyMatch(match, delivery.channelId)
        if (notificationId != null) {
            store.updateNotificationDelivery(
                delivery.id,
                SmsRoomStore.NOTIFY_DELIVERED,
                notificationId,
                dependencies.clockMs(),
            )
            return
        }
        store.updateNotificationDelivery(
            delivery.id,
            if (runAttemptCount + 1 < MAX_ATTEMPTS) {
                SmsRoomStore.NOTIFY_RETRY_PENDING
            } else {
                SmsRoomStore.NOTIFY_FAILED
            },
            delivery.notificationId,
            dependencies.clockMs(),
        )
        if (runAttemptCount + 1 < MAX_ATTEMPTS) {
            throw IllegalStateException("notification delivery unavailable; retry scheduled")
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}
