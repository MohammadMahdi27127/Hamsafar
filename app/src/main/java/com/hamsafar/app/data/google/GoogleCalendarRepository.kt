package com.hamsafar.app.data.google

import com.hamsafar.app.domain.model.CalendarEvent
import com.hamsafar.app.domain.model.Task
import com.hamsafar.app.domain.repository.CalendarRepository
import java.time.Instant

class GoogleCalendarRepository(
    private val api: GoogleCalendarApi
) : CalendarRepository {
    override suspend fun observeEvents(
        accessToken: String,
        fromMillis: Long,
        untilMillis: Long
    ): List<CalendarEvent> = api.listEvents(
        accessToken,
        Instant.ofEpochMilli(fromMillis),
        Instant.ofEpochMilli(untilMillis)
    ).map { event ->
        CalendarEvent(
            id = event.id,
            title = event.title,
            startAtMillis = event.startAtMillis,
            endAtMillis = event.endAtMillis,
            allDay = event.allDay,
            linkedTaskId = event.hamsafarTaskId
        )
    }

    override suspend fun createTaskEvent(accessToken: String, task: Task): String =
        api.createTaskEvent(accessToken, task)

    override suspend fun updateTaskEvent(accessToken: String, task: Task, eventId: String): String =
        api.updateTaskEvent(accessToken, task, eventId)
}
