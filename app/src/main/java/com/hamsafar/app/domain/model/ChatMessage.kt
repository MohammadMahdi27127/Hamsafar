package com.hamsafar.app.domain.model

enum class MessageRole { USER, ASSISTANT, SYSTEM }
enum class MessageProcessingState { PENDING, PROCESSED, FAILED }
enum class ChatMessageStatus { SENDING, STREAMING, DONE, STOPPED, ERROR }
enum class FeedbackRating { LIKE, DISLIKE }

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val role: MessageRole,
    val text: String,
    val createdAtMillis: Long,
    val processingState: MessageProcessingState = MessageProcessingState.PROCESSED,
    val activeVersionId: String? = null,
    val status: ChatMessageStatus = ChatMessageStatus.DONE,
    val editedAtMillis: Long? = null,
    val isDeleted: Boolean = false,
    val parentMessageId: String? = null
)

data class MessageVersion(
    val id: String,
    val messageId: String,
    val content: String,
    val createdAtMillis: Long,
    val versionIndex: Int,
    val tokenCount: Int? = null,
    val modelId: String? = null
)

data class MessageFeedback(
    val id: String,
    val messageId: String,
    val versionId: String,
    val rating: FeedbackRating,
    val reasons: List<String> = emptyList(),
    val comment: String? = null,
    val createdAtMillis: Long,
    val synced: Boolean = false
)
