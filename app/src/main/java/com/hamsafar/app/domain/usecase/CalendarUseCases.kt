package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.model.CalendarEvent
import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.domain.repository.CalendarRepository

data class CalendarSyncResult(
    val events: List<CalendarEvent>,
    val createdCount: Int,
    val updatedCount: Int
)

class LoadCalendarEvents(private val repository: CalendarRepository) {
    suspend operator fun invoke(accessToken: String, fromMillis: Long, untilMillis: Long): List<CalendarEvent> =
        repository.observeEvents(accessToken, fromMillis, untilMillis)
}

class SyncTasksWithCalendar(
    private val repository: CalendarRepository,
    private val setGoogleEventId: SetGoogleEventId
) {
    suspend operator fun invoke(
        accessToken: String,
        tasks: List<Task>,
        fromMillis: Long,
        untilMillis: Long
    ): CalendarSyncResult {
        val existingEvents = repository.observeEvents(accessToken, fromMillis, untilMillis)
        val eventsByTaskId = existingEvents.mapNotNull { event ->
            event.linkedTaskId?.let { taskId -> taskId to event }
        }.toMap()

        var created = 0
        var updated = 0
        tasks.asSequence()
            .filter { task ->
                val dueAt = task.dueAtMillis
                !task.isDone && dueAt != null && dueAt >= fromMillis && dueAt < untilMillis
            }
            .forEach { task ->
                val linkedEvent = task.googleEventId?.let { eventId ->
                    existingEvents.firstOrNull { it.id == eventId }
                } ?: eventsByTaskId[task.id]

                val eventId = when {
                    linkedEvent != null -> repository.updateTaskEvent(accessToken, task, linkedEvent.id)
                        .also { updated++ }
                    task.googleEventId != null -> repository.updateTaskEvent(accessToken, task, task.googleEventId)
                        .also { updated++ }
                    else -> repository.createTaskEvent(accessToken, task).also { created++ }
                }
                if (eventId != task.googleEventId) setGoogleEventId(task.id, eventId)
            }

        return CalendarSyncResult(
            events = repository.observeEvents(accessToken, fromMillis, untilMillis),
            createdCount = created,
            updatedCount = updated
        )
    }
}
