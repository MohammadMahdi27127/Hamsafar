package com.hamsafar.app.domain.model

/** Application-level task model. Room entities must never cross into feature/UI code. */
data class Task(
    val id: Long = 0L,
    val title: String,
    val dueAtMillis: Long? = null,
    val reminderAtMillis: Long? = null,
    val isDone: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val googleEventId: String? = null
)
