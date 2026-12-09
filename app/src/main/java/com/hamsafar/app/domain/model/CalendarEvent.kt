package com.hamsafar.app.domain.model

data class CalendarEvent(
    val id: String,
    val title: String,
    val startAtMillis: Long,
    val endAtMillis: Long?,
    val allDay: Boolean,
    val linkedTaskId: Long? = null
)
