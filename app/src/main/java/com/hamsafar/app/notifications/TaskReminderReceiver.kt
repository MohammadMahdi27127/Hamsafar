package com.hamsafar.app.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

class TaskReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "یادآوری‌های هم‌سفر", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "یادآوری هم‌سفر"
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("زمان انجام کار رسیده است")
                .setContentText(title)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("زمان انجام کار رسیده است")
                .setContentText(title)
                .setAutoCancel(true)
                .build()
        }
        manager.notify(intent.getLongExtra(EXTRA_TASK_ID, System.currentTimeMillis()).toInt(), notification)
    }

    companion object {
        const val CHANNEL_ID = "hamsafar_task_reminders"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_TITLE = "task_title"
    }
}
