package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.domain.repository.TaskRepository
import kotlinx.coroutines.flow.Flow

class ObserveTasks(private val repository: TaskRepository) {
    operator fun invoke(): Flow<List<Task>> = repository.observeTasks()
}

class ObservePendingTaskCount(private val repository: TaskRepository) {
    operator fun invoke(): Flow<Int> = repository.observePendingTaskCount()
}

class ObserveTasksBetween(private val repository: TaskRepository) {
    operator fun invoke(fromMillis: Long, untilMillis: Long): Flow<List<Task>> =
        repository.observeTasksBetween(fromMillis, untilMillis)
}

class SaveTask(private val repository: TaskRepository) {
    suspend operator fun invoke(task: Task): Long {
        require(task.title.isNotBlank()) { "Task title cannot be blank" }
        return repository.save(task.copy(title = task.title.trim()))
    }
}

class ToggleTask(private val saveTask: SaveTask) {
    suspend operator fun invoke(task: Task): Long = saveTask(task.copy(isDone = !task.isDone))
}

class DeleteTask(private val repository: TaskRepository) {
    suspend operator fun invoke(taskId: Long) {
        require(taskId > 0L) { "A persisted task ID is required" }
        repository.delete(taskId)
    }
}

class SetGoogleEventId(private val repository: TaskRepository) {
    suspend operator fun invoke(taskId: Long, eventId: String) {
        if (taskId > 0L && eventId.isNotBlank()) repository.setGoogleEventId(taskId, eventId)
    }
}

class LoadPendingReminders(private val repository: TaskRepository) {
    suspend operator fun invoke(): List<Task> = repository.pendingReminders()
}
