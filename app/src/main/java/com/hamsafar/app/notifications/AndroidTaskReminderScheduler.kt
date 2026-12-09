package com.hamsafar.app.notifications

import android.content.Context
import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.domain.scheduler.TaskReminderScheduler

class AndroidTaskReminderScheduler(context: Context) : TaskReminderScheduler {
    private val appContext = context.applicationContext

    override fun schedule(task: Task) {
        ReminderScheduler.schedule(appContext, task)
    }

    override fun cancel(taskId: Long) {
        ReminderScheduler.cancel(appContext, taskId)
    }
}
