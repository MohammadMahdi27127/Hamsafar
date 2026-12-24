package app.hamsafar.android.feature.sms

import android.content.Context

/**
 * Coordinates recovery of stalled SMS processing and notification delivery.
 *
 * Runs for one owner key only and stops if the active account changes or the
 * owner's purge generation advances.
 */
class SmsRecoveryCoordinator(
    private val dependencies: SmsDependencies,
    private val context: Context,
    private val ownerKey: String = dependencies.currentOwnerKey(),
) {
    suspend fun recover() {
        if (dependencies.currentOwnerKey() != ownerKey) return
        val store = dependencies.storeFor(ownerKey)
        val generation = store.currentGeneration()
        val now = dependencies.clockMs()

        // 1. Recover records stuck in received/queued/retry or stale processing.
        val pending = store.pendingRecords(100)
        for (record in pending) {
            if (!isStillCurrent(store, generation)) return
            val isStale = when (record.processingStatus) {
                SmsRoomStore.STATUS_RECEIVED,
                SmsRoomStore.STATUS_QUEUED,
                SmsRoomStore.STATUS_RETRY_PENDING -> true
                SmsRoomStore.STATUS_PROCESSING -> (now - record.updatedAtEpochMs) > STALE_THRESHOLD_MS
                else -> false
            }
            if (!isStale) continue
            if (record.processingStatus == SmsRoomStore.STATUS_PROCESSING) {
                if (record.attemptCount >= MAX_ATTEMPTS) {
                    store.markFailed(record.id, "processing_timeout")
                    continue
                }
                store.markRetryPending(record.id, "processing_timeout")
            }
            SmsScheduler.enqueueProcessing(context, record.id, ownerKey)
        }

        // 2. Recover notifications that are pending, deferred, retryable, or
        //    abandoned in a stale claim. Delivered/cancelled/failed are skipped.
        val deliveries = store.recoverableNotifications(100)
        for (delivery in deliveries) {
            if (!isStillCurrent(store, generation)) return
            val match = store.matchById(delivery.matchId)
            val spec = match?.let { store.ruleById(it.ruleId) }?.let { SmsRuleCodec.decodeOrNull(it.specJson) }
            val engine = SmsRuleEngine(dependencies.clockMs)
            val delayMs = SmsRecoveryPlan.notificationDelayMs(
                status = delivery.status,
                updatedAtEpochMs = delivery.updatedAtEpochMs,
                nowEpochMs = dependencies.clockMs(),
                staleClaimMs = SmsNotificationDeliveryWorker.STALE_CLAIM_MS,
                quietHoursRemainingMs = engine.quietHoursRemainingMs(
                    spec?.schedule,
                    dependencies.clockMs(),
                ),
            ) ?: continue
            SmsScheduler.enqueueNotificationDelivery(
                context,
                delivery.matchId,
                ownerKey,
                delayMs,
            )
        }
    }

    private suspend fun isStillCurrent(store: SmsLocalStore, generation: Long): Boolean =
        dependencies.currentOwnerKey() == ownerKey && store.currentGeneration() == generation

    private companion object {
        const val STALE_THRESHOLD_MS = 10 * 60 * 1000L
        const val MAX_ATTEMPTS = 3
    }
}
