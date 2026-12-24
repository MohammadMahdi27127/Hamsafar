package app.hamsafar.android.feature.sms

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * Native Android notifications for SMS monitoring matches.
 *
 * Channels (created once via [ensureChannels]):
 *  - sms_monitoring_default (IMPORTANCE_DEFAULT)
 *  - sms_monitoring_important (IMPORTANCE_HIGH)
 *  - planner_reminders (IMPORTANCE_HIGH)
 *  - proposal_approval (IMPORTANCE_DEFAULT)
 *
 * Notifications are privacy-aware: the title is generic and the body is only the
 * sanitized sender label — the raw SMS body is NEVER placed in a notification.
 * Dedup is enforced by the caller through the persistent
 * `sms_notification_deliveries` gate, not by in-memory state.
 */
class SmsNotifier(private val context: Context) {

    private val notificationManager: NotificationManager?
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    companion object {
        const val CHANNEL_DEFAULT = "sms_monitoring_default"
        const val CHANNEL_IMPORTANT = "sms_monitoring_important"
        const val CHANNEL_PLANNER_REMINDERS = "planner_reminders"
        const val CHANNEL_PROPOSAL_APPROVAL = "proposal_approval"
    }

    /** True only when the OS currently permits this app to post notifications. */
    fun areNotificationsEnabled(): Boolean = notificationManager?.areNotificationsEnabled() == true

    /** Create all notification channels (idempotent). */
    fun ensureChannels() {
        val nm = notificationManager ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DEFAULT, "SMS Monitoring", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_IMPORTANT, "SMS Monitoring (Important)", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PLANNER_REMINDERS, "Planner Reminders", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROPOSAL_APPROVAL, "Proposal Approval", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    /**
     * Post a notification for a matched message. Returns the posted notification
     * id for later status updates ([SmsNotificationDeliveryRecord.notificationId]),
     * or null when suppressed (quiet hours) or when notifications are unavailable.
     */
    fun notifyMatch(match: SmsMatchRecord, channelId: String, suppress: Boolean = false): Int? {
        if (suppress) return null
        val nm = notificationManager ?: return null
        if (!nm.areNotificationsEnabled()) return null

        val notificationId = SmsIdentity.notificationId(match.matchId)
        
        // Main tap intent - open Dashboard
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(Intent.ACTION_MAIN).setPackage(context.packageName)
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val contentIntent = PendingIntent.getActivity(
            context,
            notificationId,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // Action: View Details (opens the app)
        val viewAction = Notification.Action.Builder(
            null, "مشاهده جزئیات", contentIntent
        ).build()

        // Action: Dismiss (background)
        val dismissIntent = Intent(context, SmsNotificationReceiver::class.java).apply {
            action = SmsNotificationReceiver.ACTION_DISMISS
            putExtra(SmsNotificationReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(SmsNotificationReceiver.EXTRA_MATCH_ID, match.matchId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 100,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val dismissAction = Notification.Action.Builder(
            null, "رد کردن", dismissPendingIntent
        ).build()

        val notification = Notification.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("پیامک رصد‌شده")
            .setContentText("فرستنده: ${match.senderLabel} · اطمینان: ${match.confidenceBucket}")
            .setContentIntent(contentIntent)
            .addAction(viewAction)
            .addAction(dismissAction)
            .setAutoCancel(true)
            .build()

        nm.notify(notificationId, notification)
        return notificationId
    }

    /** Cancel a previously posted match notification. */
    fun dismiss(notificationId: Int) {
        notificationManager?.cancel(notificationId)
    }

    /** Remove only SMS-monitoring notifications (e.g. on account switch/logout/purge). */
    fun dismissAllSmsNotifications() {
        val nm = notificationManager ?: return
        val channels = setOf(
            CHANNEL_DEFAULT,
            CHANNEL_IMPORTANT,
            CHANNEL_PLANNER_REMINDERS,
            CHANNEL_PROPOSAL_APPROVAL,
        )
        nm.activeNotifications.orEmpty()
            .filter { it.notification.channelId in channels }
            .forEach { nm.cancel(it.id) }
    }
}
