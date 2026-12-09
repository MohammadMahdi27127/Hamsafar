package com.hamsafar.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hamsafar.app.HamsafarApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as HamsafarApplication
                app.container.loadPendingReminders().forEach { task ->
                    app.container.reminderScheduler.schedule(task)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
