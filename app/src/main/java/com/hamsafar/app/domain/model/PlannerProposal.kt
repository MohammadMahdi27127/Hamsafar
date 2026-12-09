package com.hamsafar.app.domain.model

/** A suggestion produced by an assistant engine; it is not a persisted task. */
data class PlannerProposal(
    val id: String,
    val title: String,
    val dueAtMillis: Long? = null,
    val reminderAtMillis: Long? = null,
    val confidence: Float? = null,
    val clarification: String? = null
)
