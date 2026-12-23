package app.hamsafar.android.feature.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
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

    @OptIn(DelicateCoroutinesApi::class)
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val deps = SmsRuntime.dependencies ?: return
        val store = deps.store()
        val now = deps.clockMs()

        when (action) {
            ACTION_DISMISS -> {
                val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                val matchId = intent.getStringExtra(EXTRA_MATCH_ID) ?: return
                
                // Cancel the notification
                SmsNotifier(context).dismiss(notificationId)
                
                // Update persistent status
                GlobalScope.launch {
                    val delivery = store.notificationByMatchId(matchId)
                    if (delivery != null) {
                        store.updateNotificationStatus(delivery.id, "dismissed", now)
                    }
                }
            }
        }
    }
}
