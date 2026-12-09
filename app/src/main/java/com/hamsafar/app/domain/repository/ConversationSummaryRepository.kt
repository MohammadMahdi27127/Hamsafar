package com.hamsafar.app.domain.repository

import com.hamsafar.app.domain.model.ConversationSummary

interface ConversationSummaryRepository {
    suspend fun getLatestSummary(sourceConversationId: String): ConversationSummary?
    suspend fun getSummary(summaryId: String): ConversationSummary?
    suspend fun saveSummary(summary: ConversationSummary)
    suspend fun attachSummary(targetConversationId: String, summaryId: String)
    suspend fun getAttachedSummaries(targetConversationId: String): List<ConversationSummary>
}
