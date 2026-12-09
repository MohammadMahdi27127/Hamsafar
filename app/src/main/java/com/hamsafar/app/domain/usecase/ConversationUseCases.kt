package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.domain.repository.ConversationRepository
import kotlinx.coroutines.flow.Flow

class ObserveConversations(private val repository: ConversationRepository) {
    operator fun invoke(): Flow<List<Conversation>> = repository.observeConversations()
    operator fun invoke(limit: Int): Flow<List<Conversation>> = repository.observeConversations(limit)
}

class LoadConversationPage(private val repository: ConversationRepository) {
    suspend operator fun invoke(offset: Int, limit: Int = 20): List<Conversation> =
        repository.loadConversationPage(offset, limit)
}

class GetConversation(private val repository: ConversationRepository) {
    suspend operator fun invoke(id: String): Conversation? = repository.getConversation(id)
}

class GetLatestConversation(private val repository: ConversationRepository) {
    suspend operator fun invoke(idPrefix: String? = null): Conversation? = repository.getLatestConversation(idPrefix)
}

class LoadOlderConversationMessages(private val repository: ConversationRepository) {
    suspend operator fun invoke(conversationId: String, offset: Int, limit: Int = 100) =
        repository.loadOlderMessages(conversationId, offset, limit)
}

class SetConversationPinned(private val repository: ConversationRepository) {
    suspend operator fun invoke(id: String, pinned: Boolean) {
        repository.setPinned(id, pinned, if (pinned) System.currentTimeMillis() else null)
    }
}

class RenameConversation(private val repository: ConversationRepository) {
    suspend operator fun invoke(id: String, title: String) {
        val safeTitle = title.trim()
        require(safeTitle.isNotBlank()) { "عنوان گفتگو نمی‌تواند خالی باشد." }
        require(safeTitle.length <= 80) { "عنوان گفتگو بیش از حد طولانی است." }
        val current = repository.getConversation(id)
            ?: throw IllegalArgumentException("گفتگو پیدا نشد.")
        repository.saveConversation(current.copy(title = safeTitle, updatedAtMillis = maxOf(System.currentTimeMillis(), current.updatedAtMillis + 1L)))
    }
}

class DeleteConversation(private val repository: ConversationRepository) {
    suspend operator fun invoke(id: String) = repository.deleteConversation(id)
}

class ObserveConversationMessages(private val repository: ConversationRepository) {
    operator fun invoke(conversationId: String) = repository.observeRecentMessages(conversationId, 100)
}

class SaveConversation(private val repository: ConversationRepository) {
    suspend operator fun invoke(conversation: Conversation) {
        require(conversation.id.isNotBlank())
        require(conversation.title.length <= MAX_TITLE_LENGTH)
        repository.saveConversation(conversation)
    }

    private companion object {
        const val MAX_TITLE_LENGTH = 120
    }
}

class SaveChatMessage(private val repository: ConversationRepository) {
    suspend operator fun invoke(message: ChatMessage) {
        require(message.id.isNotBlank() && message.conversationId.isNotBlank())
        require(message.text.isNotBlank() || message.status == com.hamsafar.app.domain.model.ChatMessageStatus.STREAMING) {
            "متن پیام نمی‌تواند خالی باشد مگر اینکه پاسخ در حال تولید باشد."
        }
        require(message.text.length <= MAX_MESSAGE_LENGTH) { "پیام بیش از حد طولانی است." }
        repository.saveMessage(message)
    }

    private companion object {
        const val MAX_MESSAGE_LENGTH = 12_000
    }
}
