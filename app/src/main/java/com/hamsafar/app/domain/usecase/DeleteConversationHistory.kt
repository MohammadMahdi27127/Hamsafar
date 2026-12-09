package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.repository.ConversationRepository

class DeleteConversationHistory(private val repository: ConversationRepository) {
    suspend operator fun invoke() = repository.deleteAllConversations()
}
