package com.hamsafar.app.domain.model

/** Domain-only conversation metadata; encrypted persistence is provided by the data layer. */
data class Conversation(
    val id: String,
    val title: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val isArchived: Boolean = false,
    val isPinned: Boolean = false,
    val pinnedAtMillis: Long? = null
)
