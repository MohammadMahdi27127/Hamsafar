package com.hamsafar.app.domain.repository

import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.MessageFeedback
import com.hamsafar.app.domain.model.MessageVersion

/** Local-only message actions. Implementations must encrypt message/version/feedback content at rest. */
interface ChatInteractionRepository {
    suspend fun getMessage(id: String): ChatMessage?
    suspend fun updateMessage(message: ChatMessage)
    suspend fun softDeleteMessage(id: String)
    suspend fun softDeleteMessagesAfter(conversationId: String, createdAtMillis: Long): List<String>
    suspend fun restoreMessages(ids: List<String>)
    suspend fun saveVersion(version: MessageVersion, activate: Boolean = true)
    suspend fun getVersions(messageId: String): List<MessageVersion>
    suspend fun activateVersion(messageId: String, versionId: String)
    suspend fun saveFeedback(feedback: MessageFeedback)
    suspend fun getFeedback(messageId: String, versionId: String): MessageFeedback?
    suspend fun removeFeedback(messageId: String, versionId: String, rating: String)
}
