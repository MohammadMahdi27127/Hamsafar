package com.hamsafar.app.domain.engine

import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.domain.model.ConversationSummaryDraft

/** Local-only boundary. A future on-device LLM can replace the extractive implementation. */
interface ConversationSummarizer {
    val version: String

    suspend fun summarize(
        conversation: Conversation,
        messages: List<ChatMessage>
    ): ConversationSummaryDraft
}
