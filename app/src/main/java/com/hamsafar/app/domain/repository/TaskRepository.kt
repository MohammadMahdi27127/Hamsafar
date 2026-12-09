package com.hamsafar.app.domain.repository

import com.hamsafar.app.domain.model.Task
import kotlinx.coroutines.flow.Flow

/** The single source-of-truth contract for local tasks. */
interface TaskRepository {
    fun observeTasks(): Flow<List<Task>>
    fun observePendingTaskCount(): Flow<Int>
    fun observeTasksBetween(fromMillis: Long, untilMillis: Long): Flow<List<Task>>
    suspend fun save(task: Task): Long
    suspend fun delete(taskId: Long)
    suspend fun setGoogleEventId(taskId: Long, eventId: String)
    suspend fun pendingReminders(): List<Task>
}
