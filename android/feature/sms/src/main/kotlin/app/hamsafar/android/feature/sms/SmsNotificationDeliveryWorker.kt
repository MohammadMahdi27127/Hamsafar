package app.hamsafar.android.feature.sms

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException

/**
 * Durable notification delivery worker.
 *
 * Claims are atomic compare-and-set transitions in Room; a second worker for
 * the same delivery exits without side effects. Terminal states
 * (DELIVERED/CANCELLED/FAILED) are never reposted. Permission denial preserves
 * the delivery as RETRY_PENDING for recovery after the user grants permission.
 * Android delivery is at-least-once with a stable notification id, never
 * presented as exactly-once OS delivery.
 */
class SmsNotificationDeliveryWorker(
    appContext: Context,
    params: WorkerParameters,
    private val dependencies: SmsDependencies,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val matchId = inputData.getString(SmsScheduler.KEY_MATCH_ID) ?: return Result.failure()
        val inputOwner = inputData.getString(SmsScheduler.KEY_OWNER_KEY)
        val currentOwner = dependencies.currentOwnerKey()
        if (inputOwner != null && inputOwner != currentOwner) return Result.success()
        val ownerKey = inputOwner ?: currentOwner
        val store = dependencies.storeFor(ownerKey)

        return try {
            deliver(matchId, store, ownerKey)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (!isOwnerActive(ownerKey)) return Result.success()
            val delivery = runCatching { store.notificationByMatchId(matchId) }.getOrNull()
                ?: return Result.success()
            val generation = runCatching { store.currentGeneration() }.getOrNull() ?: return Result.success()
            val now = dependencies.clockMs()
            val retryAllowed = runAttemptCount + 1 < MAX_ATTEMPTS
            if (isPermissionBlocked()) {
                runCatching {
                    store.transitionNotificationDelivery(
                        delivery.id,
                        setOf(
                            SmsRoomStore.NOTIFY_CLAIMED,
                            SmsRoomStore.NOTIFY_RETRY_PENDING,
                            SmsRoomStore.NOTIFY_PENDING,
                            SmsRoomStore.NOTIFY_SUPPRESSED,
                        ),
                        SmsRoomStore.NOTIFY_RETRY_PENDING,
                        null,
                        generation,
                        now,
                    )
                }
                return Result.success()
            }
            val updated = runCatching {
                store.transitionNotificationDelivery(
                    delivery.id,
                    setOf(
                        SmsRoomStore.NOTIFY_CLAIMED,
                        SmsRoomStore.NOTIFY_RETRY_PENDING,
                        SmsRoomStore.NOTIFY_PENDING,
                        SmsRoomStore.NOTIFY_SUPPRESSED,
                    ),
                    if (retryAllowed) SmsRoomStore.NOTIFY_RETRY_PENDING else SmsRoomStore.NOTIFY_FAILED,
                    null,
                    generation,
                    now,
                )
            }.getOrDefault(false)
            if (retryAllowed && updated) Result.retry() else Result.failure()
        }
    }

    private suspend fun deliver(matchId: String, store: SmsLocalStore, ownerKey: String) {
        if (!isOwnerActive(ownerKey)) return
        val generation = store.currentGeneration()
        val match = store.matchById(matchId) ?: return
        val initial = store.notificationByMatchId(matchId) ?: return
        if (initial.status == SmsRoomStore.NOTIFY_DELIVERED ||
            initial.status == SmsRoomStore.NOTIFY_CANCELLED ||
            initial.status == SmsRoomStore.NOTIFY_FAILED
        ) {
            return
        }

        val now = dependencies.clockMs()
        val claimed = store.claimNotificationDelivery(
            deliveryId = initial.id,
            generation = generation,
            staleBeforeEpochMs = now - STALE_CLAIM_MS,
            nowEpochMs = now,
        )
        if (!claimed) return // another worker owns it or it became terminal

        val delivery = store.notificationByMatchId(matchId) ?: return
        if (!isOwnerActive(ownerKey) || store.currentGeneration() != generation) {
            runCatching {
                store.transitionNotificationDelivery(
                    delivery.id,
                    setOf(SmsRoomStore.NOTIFY_CLAIMED),
                    SmsRoomStore.NOTIFY_RETRY_PENDING,
                    null,
                    generation,
                    dependencies.clockMs(),
                )
            }
            return
        }

        val spec = SmsRuleCodec.decodeOrNull(store.ruleById(match.ruleId)?.specJson)
        val engine = SmsRuleEngine(dependencies.clockMs)
        if (engine.isWithinQuietHours(spec?.schedule, now)) {
            store.transitionNotificationDelivery(
                delivery.id,
                setOf(SmsRoomStore.NOTIFY_CLAIMED),
                SmsRoomStore.NOTIFY_SUPPRESSED,
                null,
                generation,
                now,
            )
            if (isOwnerActive(ownerKey) && store.currentGeneration() == generation) {
                SmsScheduler.enqueueNotificationDelivery(
                    applicationContext,
                    matchId,
                    ownerKey,
                    engine.quietHoursRemainingMs(spec?.schedule, now),
                )
            }
            return
        }

        val notifier = dependencies.notifier(applicationContext)
        if (isPermissionBlocked(notifier)) {
            // Preserve the match/delivery for recovery when permission is
            // granted later; do not exhaust retries into FAILED.
            store.transitionNotificationDelivery(
                delivery.id,
                setOf(SmsRoomStore.NOTIFY_CLAIMED),
                SmsDeliveryPolicy.statusWhenPermissionBlocked(),
                null,
                generation,
                now,
            )
            return
        }

        notifier.ensureChannels()
        val notificationId = notifier.notifyMatch(match, delivery.channelId)
        if (notificationId != null) {
            if (!isOwnerActive(ownerKey) || store.currentGeneration() != generation) {
                // The account switched or data was purged while posting.
                notifier.dismiss(notificationId)
                runCatching {
                    store.transitionNotificationDelivery(
                        delivery.id,
                        setOf(SmsRoomStore.NOTIFY_CLAIMED),
                        SmsRoomStore.NOTIFY_RETRY_PENDING,
                        null,
                        generation,
                        dependencies.clockMs(),
                    )
                }
                return
            }
            val completed = store.transitionNotificationDelivery(
                delivery.id,
                setOf(SmsRoomStore.NOTIFY_CLAIMED),
                SmsRoomStore.NOTIFY_DELIVERED,
                notificationId,
                generation,
                dependencies.clockMs(),
            )
            if (!completed) {
                val latest = store.notificationByMatchId(matchId)
                if (latest?.status == SmsRoomStore.NOTIFY_CANCELLED) {
                    notifier.dismiss(SmsIdentity.notificationId(matchId))
                }
            }
            return
        }

        val nextStatus = SmsDeliveryPolicy.statusAfterTransientFailure(
            attemptCount = runAttemptCount,
            maxAttempts = MAX_ATTEMPTS,
        )
        val retryAllowed = nextStatus != SmsRoomStore.NOTIFY_FAILED
        store.transitionNotificationDelivery(
            delivery.id,
            setOf(SmsRoomStore.NOTIFY_CLAIMED),
            nextStatus,
            null,
            generation,
            dependencies.clockMs(),
        )
        if (retryAllowed) {
            throw IllegalStateException("notification delivery unavailable; retry scheduled")
        }
    }

    private fun isOwnerActive(ownerKey: String): Boolean =
        dependencies.currentOwnerKey() == ownerKey

    private fun isPermissionBlocked(): Boolean {
        if (!SmsPermissions.hasNotificationsPermission(applicationContext)) return true
        return !dependencies.notifier(applicationContext).areNotificationsEnabled()
    }

    private fun isPermissionBlocked(notifier: SmsNotifier): Boolean =
        SmsDeliveryPolicy.isPermissionBlocked(
            hasNotificationPermission = SmsPermissions.hasNotificationsPermission(applicationContext),
            notificationsEnabled = notifier.areNotificationsEnabled(),
        )

    companion object {
        const val STALE_CLAIM_MS = 10 * 60 * 1000L
        private const val MAX_ATTEMPTS = SmsDeliveryPolicy.DEFAULT_MAX_ATTEMPTS
    }
}
