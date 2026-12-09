package com.hamsafar.app.feature.planner

import com.hamsafar.app.domain.model.ChatMessageStatus
import com.hamsafar.app.domain.model.FeedbackRating
import com.hamsafar.app.domain.model.PlannerProposal

/** UI projection of the encrypted Room message row and its active version. */
data class PlannerMessage(
    val id: String,
    val text: String,
    val fromUser: Boolean,
    val createdAtMillis: Long = 0L,
    val status: ChatMessageStatus = ChatMessageStatus.DONE,
    val editedAtMillis: Long? = null,
    val activeVersionId: String? = null,
    val versionIndex: Int = 1,
    val versionCount: Int = 1,
    val versionIds: List<String> = emptyList(),
    val feedbackRating: FeedbackRating? = null,
    val parentMessageId: String? = null,
    val isDeleted: Boolean = false
)

data class PlannerUiState(
    val messages: List<PlannerMessage> = emptyList(),
    val suggestions: List<PlannerProposal> = emptyList(),
    val isProcessing: Boolean = false,
    val isLoadingHistory: Boolean = false,
    val historyError: String? = null,
    val activeConversationId: String? = null,
    val activeConversationTitle: String = "گفتگوی جدید",
    /** Changes whenever Home explicitly starts a new unsaved chat, clearing the composer draft. */
    val homeChatSessionKey: Long = 0L,
    val hasOlderMessages: Boolean = false,
    val isLoadingOlderMessages: Boolean = false,
    val undoMessageIds: List<String> = emptyList(),
    val undoLabel: String? = null,
    val streamingMessageId: String? = null,
    val streamingText: String = "",
    val editingMessageId: String? = null,
    val contextMenuMessageId: String? = null,
    val feedbackSheetMessageId: String? = null,
    val feedbackDraftReasons: Set<String> = emptySet(),
    val feedbackDraftComment: String = "",
    val snackbarMessage: String? = null
)
