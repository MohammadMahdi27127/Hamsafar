package com.hamsafar.app.domain.model

data class ConversationSummary(
    val id: String,
    val sourceConversationId: String,
    val sourceTitle: String,
    val summaryText: String,
    val generatedAtMillis: Long,
    val sourceUpdatedAtMillis: Long,
    val sourceMessageCount: Int,
    val summarizerVersion: String
)

data class ConversationSummaryDraft(
    val summaryText: String,
    val summarizerVersion: String
)
