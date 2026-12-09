package com.hamsafar.app.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.domain.model.ConversationSummary
import com.hamsafar.app.domain.usecase.AttachConversationSummary
import com.hamsafar.app.domain.usecase.DeleteConversation
import com.hamsafar.app.domain.usecase.GenerateConversationSummary
import com.hamsafar.app.domain.usecase.LoadConversationPage
import com.hamsafar.app.domain.usecase.ObserveConversations
import com.hamsafar.app.domain.usecase.RenameConversation
import com.hamsafar.app.domain.usecase.SetConversationPinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConversationHistoryUiState(
    val isExpanded: Boolean = false,
    val searchQuery: String = "",
    val conversations: List<Conversation> = emptyList(),
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = true,
    val error: String? = null,
    val notice: String? = null,
    val renameTargetId: String? = null,
    val renameTitle: String = "",
    val deleteTargetId: String? = null,
    val summaryPreview: ConversationSummary? = null,
    val summaryTargetConversationId: String? = null,
    val isPreparingSummary: Boolean = false
)

class ConversationHistoryViewModel(
    private val observeConversations: ObserveConversations,
    private val loadPage: LoadConversationPage,
    private val setPinned: SetConversationPinned,
    private val renameConversation: RenameConversation,
    private val deleteConversation: DeleteConversation,
    private val generateSummary: GenerateConversationSummary,
    private val attachSummary: AttachConversationSummary
) : ViewModel() {
    private val _uiState = MutableStateFlow(ConversationHistoryUiState())
    val uiState: StateFlow<ConversationHistoryUiState> = _uiState.asStateFlow()

    private var observationStarted = false

    private fun startObservingIfNeeded() {
        if (observationStarted) return
        observationStarted = true
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                observeConversations(INITIAL_PAGE_SIZE).collect { firstPage ->
                    _uiState.update { state ->
                        val older = state.conversations.drop(INITIAL_PAGE_SIZE)
                        state.copy(
                            conversations = (firstPage + older).distinctBy { it.id },
                            isLoading = false,
                            hasMore = firstPage.size == INITIAL_PAGE_SIZE,
                            error = null
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                observationStarted = false
                _uiState.update {
                    it.copy(isLoading = false, error = "بارگذاری تاریخچه گفتگوها انجام نشد.")
                }
            }
        }
    }

    fun setExpanded(expanded: Boolean) {
        _uiState.update { it.copy(isExpanded = expanded) }
        if (expanded) startObservingIfNeeded()
    }

    fun setSearchQuery(value: String) {
        _uiState.update { it.copy(searchQuery = value.take(MAX_SEARCH_LENGTH)) }
    }

    fun loadMore() {
        val current = _uiState.value
        if (current.isLoadingMore || !current.hasMore) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true, error = null) }
            try {
                val offset = _uiState.value.conversations.size
                val page = loadPage(offset, PAGE_SIZE)
                _uiState.update { state ->
                    state.copy(
                        conversations = (state.conversations + page).distinctBy { it.id },
                        isLoadingMore = false,
                        hasMore = page.size == PAGE_SIZE
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(isLoadingMore = false, error = "دریافت گفتگوهای قدیمی‌تر ممکن نشد.")
                }
            }
        }
    }

    fun togglePinned(conversation: Conversation) {
        viewModelScope.launch {
            runOperation(
                if (conversation.isPinned) "گفتگو از سنجاق‌شده‌ها برداشته شد."
                else "گفتگو سنجاق شد."
            ) {
                _uiState.update {
                    it.copy(
                        conversations = it.conversations.take(INITIAL_PAGE_SIZE),
                        isLoading = true,
                        hasMore = true
                    )
                }
                setPinned(conversation.id, !conversation.isPinned)
            }
        }
    }

    fun requestRename(conversation: Conversation) {
        _uiState.update {
            it.copy(renameTargetId = conversation.id, renameTitle = conversation.title)
        }
    }

    fun updateRenameTitle(value: String) {
        _uiState.update { it.copy(renameTitle = value.take(MAX_TITLE_LENGTH)) }
    }

    fun saveRename() {
        val state = _uiState.value
        val id = state.renameTargetId ?: return
        viewModelScope.launch {
            runOperation("عنوان گفتگو تغییر کرد.") {
                _uiState.update {
                    it.copy(
                        conversations = it.conversations.take(INITIAL_PAGE_SIZE),
                        isLoading = true,
                        hasMore = true
                    )
                }
                renameConversation(id, state.renameTitle)
                _uiState.update { it.copy(renameTargetId = null, renameTitle = "") }
            }
        }
    }

    fun cancelRename() {
        _uiState.update { it.copy(renameTargetId = null, renameTitle = "") }
    }

    fun requestDelete(conversationId: String) {
        _uiState.update { it.copy(deleteTargetId = conversationId) }
    }

    fun cancelDelete() {
        _uiState.update { it.copy(deleteTargetId = null) }
    }

    suspend fun confirmDelete(conversationId: String) {
        try {
            _uiState.update {
                it.copy(
                    conversations = it.conversations.take(INITIAL_PAGE_SIZE),
                    isLoading = true,
                    hasMore = true
                )
            }
            deleteConversation(conversationId)
            _uiState.update {
                it.copy(
                    deleteTargetId = null,
                    error = null,
                    notice = "گفتگو و اطلاعات وابسته آن حذف شدند.",
                    summaryPreview = if (
                        it.summaryPreview?.sourceConversationId == conversationId ||
                        it.summaryTargetConversationId == conversationId
                    ) null else it.summaryPreview,
                    summaryTargetConversationId = if (
                        it.summaryPreview?.sourceConversationId == conversationId ||
                        it.summaryTargetConversationId == conversationId
                    ) null else it.summaryTargetConversationId
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _uiState.update {
                it.copy(
                    deleteTargetId = null,
                    isLoading = false,
                    error = "حذف گفتگو انجام نشد. دوباره تلاش کن."
                )
            }
        }
    }

    fun prepareSummary(sourceConversationId: String, targetConversationId: String) {
        if (sourceConversationId == targetConversationId) return
        viewModelScope.launch {
            _uiState.update { it.copy(isPreparingSummary = true, error = null, notice = null) }
            try {
                val summary = generateSummary(sourceConversationId)
                _uiState.update {
                    it.copy(
                        isPreparingSummary = false,
                        summaryPreview = summary,
                        summaryTargetConversationId = targetConversationId
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        isPreparingSummary = false,
                        error = error.message?.take(160) ?: "خلاصه‌سازی گفتگو انجام نشد."
                    )
                }
            }
        }
    }

    fun confirmAttachSummary() {
        val state = _uiState.value
        val summary = state.summaryPreview ?: return
        val targetId = state.summaryTargetConversationId ?: return
        viewModelScope.launch {
            runOperation("خلاصه گفتگو به مکالمه جدید متصل شد.") {
                attachSummary(targetId, summary.id)
                _uiState.update {
                    it.copy(
                        summaryPreview = null,
                        summaryTargetConversationId = null
                    )
                }
            }
        }
    }

    fun dismissSummaryPreview() {
        _uiState.update {
            it.copy(summaryPreview = null, summaryTargetConversationId = null)
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(error = null, notice = null) }
    }

    private suspend fun runOperation(message: String, block: suspend () -> Unit) {
        try {
            block()
            _uiState.update { it.copy(error = null, notice = message) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isLoadingMore = false,
                    error = "عملیات انجام نشد. اطلاعات محلی را بررسی کن."
                )
            }
        }
    }

    private companion object {
        const val INITIAL_PAGE_SIZE = 20
        const val PAGE_SIZE = 20
        const val MAX_TITLE_LENGTH = 80
        const val MAX_SEARCH_LENGTH = 80
    }
}
