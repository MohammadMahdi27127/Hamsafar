package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.domain.repository.TaskRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskUseCasesTest {
    private class FakeTaskRepository : TaskRepository {
        private val state = MutableStateFlow<List<Task>>(emptyList())
        val snapshot: List<Task> get() = state.value
        private var nextId = 1L

        override fun observeTasks(): Flow<List<Task>> = state

        override fun observePendingTaskCount(): Flow<Int> = state.map { tasks ->
            tasks.count { !it.isDone }
        }

        override fun observeTasksBetween(fromMillis: Long, untilMillis: Long): Flow<List<Task>> =
            MutableStateFlow(state.value.filter { task ->
                task.dueAtMillis?.let { it >= fromMillis && it < untilMillis } == true
            })

        override suspend fun save(task: Task): Long {
            val id = if (task.id == 0L) nextId++ else task.id
            val saved = task.copy(id = id)
            state.value = state.value.filterNot { it.id == id } + saved
            return id
        }

        override suspend fun delete(taskId: Long) {
            state.value = state.value.filterNot { it.id == taskId }
        }

        override suspend fun setGoogleEventId(taskId: Long, eventId: String) {
            state.value = state.value.map {
                if (it.id == taskId) it.copy(googleEventId = eventId) else it
            }
        }

        override suspend fun pendingReminders(): List<Task> =
            state.value.filter { !it.isDone && it.reminderAtMillis != null }
    }

    @Test
    fun saveTaskTrimsTitleAndPersistsDomainModel() = runBlocking {
        val repository = FakeTaskRepository()
        val saveTask = SaveTask(repository)

        val id = saveTask(Task(title = "  تماس با تیم  "))
        val saved = repository.snapshot

        assertEquals(1L, id)
        assertEquals("تماس با تیم", saved.single().title)
    }

    @Test
    fun toggleTaskChangesCompletionState() = runBlocking {
        val repository = FakeTaskRepository()
        val saveTask = SaveTask(repository)
        val id = saveTask(Task(title = "ارسال گزارش"))
        val task = repository.snapshot.single()

        ToggleTask(saveTask)(task)

        assertTrue(repository.snapshot.single { it.id == id }.isDone)
    }

    @Test
    fun deleteTaskRemovesOnlyRequestedTask() = runBlocking {
        val repository = FakeTaskRepository()
        val saveTask = SaveTask(repository)
        val first = saveTask(Task(title = "کار اول"))
        saveTask(Task(title = "کار دوم"))

        DeleteTask(repository)(first)

        val remaining = repository.snapshot
        assertEquals(1, remaining.size)
        assertEquals("کار دوم", remaining.single().title)
        assertFalse(remaining.any { it.id == first })
    }

    @Test
    fun pendingTaskCountDoesNotIncludeCompletedTasks() = runBlocking {
        val repository = FakeTaskRepository()
        val saveTask = SaveTask(repository)
        saveTask(Task(title = "کار باز"))
        val completedId = saveTask(Task(title = "کار انجام‌شده"))
        repository.save(repository.snapshot.first { it.id == completedId }.copy(isDone = true))

        val count = ObservePendingTaskCount(repository)().first()

        assertEquals(1, count)
    }

}
