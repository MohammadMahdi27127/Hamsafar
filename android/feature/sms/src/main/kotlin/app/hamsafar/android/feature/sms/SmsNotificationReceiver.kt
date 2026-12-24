package app.hamsafar.android.feature.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles background actions from SMS notifications (e.g., Dismiss).
 * 
 * Invariants:
 * - Updates the local persistent state of the notification delivery.
 * - Respects the security model (local only).
 */
class SmsNotificationReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_DISMISS = "app.hamsafar.android.feature.sms.ACTION_DISMISS"
        const val EXTRA_NOTIFICATION_ID = "notificationId"
        const val EXTRA_MATCH_ID = "matchId"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION_DISMISS) return
        val deps = SmsRuntime.dependencies ?: return
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val matchId = intent.getStringExtra(EXTRA_MATCH_ID) ?: return
        val ownerKey = deps.currentOwnerKey()

        SmsNotifier(context.applicationContext).dismiss(notificationId)

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (deps.currentOwnerKey() != ownerKey) return@launch
                val store = deps.storeFor(ownerKey)
                val generation = store.currentGeneration()
                val delivery = store.notificationByMatchId(matchId) ?: return@launch
                // CAS prevents an old dismiss intent from overwriting a terminal
                // state or racing the delivery worker.
                store.transitionNotificationDelivery(
                    deliveryId = delivery.id,
                    expectedStatuses = setOf(
                        SmsRoomStore.NOTIFY_PENDING,
                        SmsRoomStore.NOTIFY_RETRY_PENDING,
                        SmsRoomStore.NOTIFY_SUPPRESSED,
                        SmsRoomStore.NOTIFY_CLAIMED,
                        SmsRoomStore.NOTIFY_DELIVERED,
                    ),
                    status = SmsRoomStore.NOTIFY_CANCELLED,
                    notificationId = null,
                    generation = generation,
                    atEpochMs = deps.clockMs(),
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
