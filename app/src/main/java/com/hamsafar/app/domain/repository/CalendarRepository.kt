package com.hamsafar.app.domain.repository

import com.hamsafar.app.domain.model.CalendarEvent
import com.hamsafar.app.domain.model.Task

/** Provider-neutral calendar contract. Google Calendar is one possible implementation. */
interface CalendarRepository {
    suspend fun observeEvents(accessToken: String, fromMillis: Long, untilMillis: Long): List<CalendarEvent>
    suspend fun createTaskEvent(accessToken: String, task: Task): String
    suspend fun updateTaskEvent(accessToken: String, task: Task, eventId: String): String
}
