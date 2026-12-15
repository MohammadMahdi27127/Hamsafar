package app.hamsafar.android

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Schedules one-time task reminders and posts the notification (Section 4). */
object Reminders {
    const val CHANNEL_ID = "task_reminders"
    private const val CHANNEL_NAME = "یادآوری کارها"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    fun schedule(context: Context, taskId: String, title: String, triggerAtMs: Long) {
        ensureChannel(context)
        val delay = (triggerAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
        val data = Data.Builder()
            .putString(KEY_TASK_ID, taskId)
            .putString(KEY_TITLE, title)
            .build()
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(data)
            .addTag(tagOf(taskId))
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(tagOf(taskId), ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context, taskId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(tagOf(taskId))
    }

    fun postNotification(context: Context, title: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("هم‌سفر • یادآوری")
            .setContentText(title)
            .setAutoCancel(true)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(title.hashCode(), notification)
    }

    private fun tagOf(taskId: String) = "reminder-$taskId"
    private const val KEY_TASK_ID = "taskId"
    private const val KEY_TITLE = "title"
}

/** Worker that fires a reminder notification at the scheduled time. */
class ReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : Worker(appContext, params) {
    override fun doWork(): Result {
        val title = inputData.getString("title") ?: "یادآوری کار"
        Reminders.postNotification(applicationContext, title)
        return Result.success()
    }
}
