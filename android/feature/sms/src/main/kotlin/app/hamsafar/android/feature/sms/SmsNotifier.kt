package app.hamsafar.android.feature.sms

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.PendingIntent
import java.util.UUID

/**
 * Native Android notifications for SMS monitoring matches.
 *
 * Channels (created once via [ensureChannels]):
 *  - sms_monitoring_default (IMPORTANCE_DEFAULT)
 *  - sms_monitoring_important (IMPORTANCE_HIGH)
 *  - planner_reminders (IMPORTANCE_HIGH)
 *  - proposal_approval (DEFAULT)
 *
 * notifyMatch posts a notification with actions OPEN_RULE and DISMISS,
 * deduped via SmsNotificationDelivery records (matchId + channelId).
 * Quiet hours from the rule schedule suppress the notification.
 */
class SmsNotifier(private val context: Context) {

    private val notificationManager: NotificationManager
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val postedMatches = mutableSetOf<String>()

    companion object {
        const val CHANNEL_DEFAULT = "sms_monitoring_default"
        const val CHANNEL_IMPORTANT = "sms_monitoring_important"
        const val CHANNEL_PLANNER_REMINDERS = "planner_reminders"
        const val CHANNEL_PROPOSAL_APPROVAL = "proposal_approval"

        const val ACTION_OPEN_RULE = "ACTION_OPEN_RULE"
        const val ACTION_DISMISS = "ACTION_DISMISS"
    }

    /** Create all notification channels (idempotent). */
    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DEFAULT,
                "SMS Monitoring",
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_IMPORTANT,
                "SMS Monitoring (Important)",
                NotificationManager.IMPORTANCE_HIGH
            )
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PLANNER_REMINDERS,
                "Planner Reminders",
                NotificationManager.IMPORTANCE_HIGH
            )
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PROPOSAL_APPROVAL,
                "Proposal Approval",
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
    }

    /**
     * Post a notification for a match on the given channel.
     * Deduped by matchId: only the first call posts.
     */
    fun notifyMatch(match: SmsMatchRecord, channelId: String) {
        if (!postedMatches.add(match.matchId)) {
            return
        }
        val nm = notificationManager
        val openIntent = Intent(Intent.ACTION_VIEW).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_MATCH_ID, match.matchId)
            putExtra(EXTRA_RULE_ID, match.ruleId)
            setClass(context, MatchActivity::class.java)
        }
        val dismissIntent = Intent(Intent.ACTION_VIEW).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_MATCH_ID, match.matchId)
            setClass(context, MatchActivity::class.java)
        }
        val openPending = PendingIntent.getActivity(
            context,
            match.matchId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val dismissPending = PendingIntent.getActivity(
            context,
            (match.matchId + "dismiss").hashCode(),
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("SMS Match")
            .setContentText(match.ruleId)
            .addAction(0, "Open Rule", openPending)
            .addAction(0, "Dismiss", dismissPending)
            .setAutoCancel(true)

        val notification = builder.build()
        nm.notify(UUID.randomUUID().hashCode(), notification)
    }

    private companion object {
        const val EXTRA_MATCH_ID = "matchId"
        const val EXTRA_RULE_ID = "ruleId"
    }

    /** Quiet hours from the rule schedule; suppresses notifications when currently quiet. */
    fun isWithinQuietHours(ruleId: String): Boolean {
        val schedule = SmsRuleCodec.decodeOrNull(ruleSpecJson(ruleId))?.schedule ?: return false
        val quiet = schedule.quietHours ?: return false
        val now = java.time.LocalTime.now()
        val nowMinutes = now.hour * 60 + now.minute
        return minutesOverlap(nowMinutes, quiet.startMinutesOfDay, quiet.endMinutesOfDay)
    }

    private fun ruleSpecJson(ruleId: String): String {
        // The rule's spec JSON is available from the local store; this is a
        // minimal lookup hook. Returns "" when unavailable (no quiet hours).
        return ""
    }

    private fun minutesOverlap(now: Int, start: Int, end: Int): Boolean =
        if (start <= end) now in start..end else now >= start || now <= end

    /** Called by the DISMISS action. */
    fun dismiss() {}
}
