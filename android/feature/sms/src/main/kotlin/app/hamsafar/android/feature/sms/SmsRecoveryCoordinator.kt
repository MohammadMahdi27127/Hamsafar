package app.hamsafar.android.feature.sms

import android.content.Context
import android.util.Log

/**
 * Coordinates recovery of stalled SMS processing.
 *
 * Stalled work includes:
 * - Records in [SmsRoomStore.STATUS_RECEIVED] that were never picked up.
 * - Records in [SmsRoomStore.STATUS_PROCESSING] that have been active too long (e.g. process died).
 */
class SmsRecoveryCoordinator(
    private val dependencies: SmsDependencies,
    private val context: Context
) {
    suspend fun recover() {
        val store = dependencies.store()
        val now = dependencies.clockMs()
        
        // 1. Recover records stuck in 'received' or 'processing'
        // We use a simple limit to avoid overwhelming WorkManager in case of large backlogs
        val pending = store.pendingRecords(100)
        
        for (record in pending) {
            val isStale = when (record.processingStatus) {
                SmsRoomStore.STATUS_RECEIVED -> true
                SmsRoomStore.STATUS_PROCESSING -> {
                    // Consider it stale if it's been in 'processing' for more than 10 minutes
                    (now - record.updatedAtEpochMs) > STALE_THRESHOLD_MS
                }
                else -> false
            }
            
            if (isStale) {
                Log.i("SmsRecovery", "Recovering stale SMS record: ${record.id} (status=${record.processingStatus})")
                SmsScheduler.enqueueProcessing(context, record.id)
            }
        }
        
    }

    companion object {
        private const val STALE_THRESHOLD_MS = 10 * 60 * 1000L // 10 minutes
    }
}
