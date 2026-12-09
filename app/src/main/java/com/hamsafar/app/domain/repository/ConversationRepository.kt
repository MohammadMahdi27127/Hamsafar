package com.hamsafar.app.domain.repository

import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.Conversation
import kotlinx.coroutines.flow.Flow

interface ConversationRepository {
    fun observeConversations(): Flow<List<Conversation>>
    fun observeConversations(limit: Int): Flow<List<Conversation>>
    suspend fun loadConversationPage(offset: Int, limit: Int = 20): List<Conversation>
    suspend fun getConversation(id: String): Conversation?
    suspend fun getLatestConversation(idPrefix: String? = null): Conversation?
    fun observeMessages(conversationId: String): Flow<List<ChatMessage>>
    fun observeRecentMessages(conversationId: String, limit: Int): Flow<List<ChatMessage>>
    suspend fun getMessagesForSummary(conversationId: String, limit: Int): List<ChatMessage>
    suspend fun getMessageCount(conversationId: String): Int
    suspend fun loadOlderMessages(conversationId: String, offset: Int, limit: Int): List<ChatMessage>
    suspend fun saveConversation(conversation: Conversation)
    suspend fun saveMessage(message: ChatMessage)
    suspend fun setPinned(id: String, pinned: Boolean, pinnedAtMillis: Long?)
    suspend fun deleteConversation(id: String)
    suspend fun deleteAllConversations()
}
