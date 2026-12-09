package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.engine.ConversationSummarizer
import com.hamsafar.app.domain.model.ConversationSummary
import com.hamsafar.app.domain.repository.ConversationRepository
import com.hamsafar.app.domain.repository.ConversationSummaryRepository
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class GenerateConversationSummary(
    private val conversations: ConversationRepository,
    private val summaries: ConversationSummaryRepository,
    private val summarizer: ConversationSummarizer
) {
    suspend operator fun invoke(sourceConversationId: String): ConversationSummary =
        withContext(Dispatchers.Default) {
            val conversation = conversations.getConversation(sourceConversationId)
                ?: throw IllegalArgumentException("گفتگوی موردنظر پیدا نشد.")
            val messages = conversations.getMessagesForSummary(
                sourceConversationId,
                MAX_MESSAGES
            )
            val totalMessageCount = conversations.getMessageCount(sourceConversationId)
            require(messages.isNotEmpty() && totalMessageCount > 0) {
                "این گفتگو هنوز پیامی برای خلاصه‌سازی ندارد."
            }

            val existing = summaries.getLatestSummary(sourceConversationId)
            if (
                existing != null &&
                existing.sourceUpdatedAtMillis == conversation.updatedAtMillis &&
                existing.sourceMessageCount == totalMessageCount &&
                existing.summarizerVersion == summarizer.version
            ) {
                // Recheck the source snapshot before reusing a cached summary.
                val latestConversation = conversations.getConversation(sourceConversationId)
                val latestMessageCount = conversations.getMessageCount(sourceConversationId)
                if (
                    latestConversation?.updatedAtMillis == conversation.updatedAtMillis &&
                    latestMessageCount == totalMessageCount
                ) {
                    return@withContext existing
                }
            }

            val draft = summarizer.summarize(conversation, messages)
            val summary = ConversationSummary(
                id = UUID.randomUUID().toString(),
                sourceConversationId = sourceConversationId,
                sourceTitle = conversation.title,
                summaryText = draft.summaryText,
                generatedAtMillis = System.currentTimeMillis(),
                sourceUpdatedAtMillis = conversation.updatedAtMillis,
                sourceMessageCount = totalMessageCount,
                summarizerVersion = draft.summarizerVersion
            )
            summaries.saveSummary(summary)
            summary
        }

    private companion object {
        const val MAX_MESSAGES = 300
    }
}

class AttachConversationSummary(
    private val summaries: ConversationSummaryRepository
) {
    suspend operator fun invoke(targetConversationId: String, summaryId: String) {
        require(targetConversationId.isNotBlank() && summaryId.isNotBlank())
        summaries.attachSummary(targetConversationId, summaryId)
    }
}
