package com.hamsafar.app.domain.scheduler

import com.hamsafar.app.domain.model.Task

/** Platform-neutral reminder boundary used by the task ViewModel. */
interface TaskReminderScheduler {
    fun schedule(task: Task)
    fun cancel(taskId: Long)
}
