package com.hamsafar.app.domain.model

/** Explicit user-owned preferences. Sensitive or inferred facts must not be stored silently. */
data class UserPreference(
    val key: String,
    val value: String,
    val updatedAtMillis: Long,
    val isEnabled: Boolean = true
)

data class MemoryFact(
    val id: String,
    val value: String,
    val source: String,
    val createdAtMillis: Long,
    val lastConfirmedAtMillis: Long? = null,
    val isEnabled: Boolean = true
)
