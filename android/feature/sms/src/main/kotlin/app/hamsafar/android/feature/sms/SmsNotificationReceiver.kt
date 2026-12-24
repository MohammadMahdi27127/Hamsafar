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

        SmsNotifier(context.applicationContext).dismiss(notificationId)

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val store = deps.store()
                val delivery = store.notificationByMatchId(matchId)
                if (delivery != null &&
                    delivery.status != SmsRoomStore.NOTIFY_CANCELLED
                ) {
                    store.updateNotificationStatus(
                        delivery.id,
                        SmsRoomStore.NOTIFY_CANCELLED,
                        deps.clockMs(),
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
