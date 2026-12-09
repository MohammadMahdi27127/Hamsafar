package com.hamsafar.app.feature.planner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hamsafar.app.data.ai.AiProviderException
import com.hamsafar.app.domain.engine.GenerationEvent
import com.hamsafar.app.domain.engine.GenerationParams
import com.hamsafar.app.domain.engine.LlmEngine
import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.model.AssistantMode
import com.hamsafar.app.domain.model.AssistantResult
import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.ChatMessageStatus
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.domain.model.FeedbackRating
import com.hamsafar.app.domain.model.MessageFeedback
import com.hamsafar.app.domain.model.MessageRole
import com.hamsafar.app.domain.model.MessageVersion
import com.hamsafar.app.domain.model.PlannerProposal
import com.hamsafar.app.domain.plugins.BaleSyncCoordinator
import com.hamsafar.app.domain.plugins.BaleSyncCompletion
import com.hamsafar.app.domain.repository.ChatInteractionRepository
import com.hamsafar.app.domain.usecase.GetConversation
import com.hamsafar.app.domain.usecase.GetLatestConversation
import com.hamsafar.app.domain.usecase.LoadOlderConversationMessages
import com.hamsafar.app.domain.usecase.ObserveConversationMessages
import com.hamsafar.app.domain.usecase.ProcessAssistantMessage
import com.hamsafar.app.domain.usecase.SaveChatMessage
import com.hamsafar.app.domain.usecase.SaveConversation
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val processAssistantMessage: ProcessAssistantMessage,
    private val observeMessages: ObserveConversationMessages,
    private val getConversation: GetConversation,
    private val getLatestConversation: GetLatestConversation,
    private val loadOlderMessagesPage: LoadOlderConversationMessages,
    private val saveConversation: SaveConversation,
    private val saveChatMessage: SaveChatMessage,
    private val baleSyncCoordinator: BaleSyncCoordinator,
    private val chatInteractions: ChatInteractionRepository,
    private val llmEngine: LlmEngine,
    private val assistantMode: AssistantMode = AssistantMode.GENERAL,
    private val conversationIdPrefix: String? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(PlannerUiState(isLoadingHistory = true))
    val uiState: StateFlow<PlannerUiState> = _uiState.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()
    private val conversationMutex = Mutex()
    private var olderMessages: List<PlannerMessage> = emptyList()
    private var latestLoadAttempted = false
    private var newConversationPending = false
    private var conversationGeneration = 0L
    private var generationJob: Job? = null
    private var undoExpiryJob: Job? = null

    init {
        viewModelScope.launch {
            _activeConversationId
                .flatMapLatest { id ->
                    olderMessages = emptyList()
                    _uiState.update {
                        it.copy(
                            messages = emptyList(),
                            hasOlderMessages = false,
                            isLoadingHistory = id != null,
                            activeConversationId = id,
                            activeConversationTitle = if (id == null) NEW_CONVERSATION_TITLE else it.activeConversationTitle
                        )
                    }
                    if (id == null) flowOf(emptyList()) else observeMessages(id)
                }
                .collect { storedMessages ->
                    val visible = storedMessages.filterNot { it.isDeleted }
                    if (generationJob?.isActive != true) {
                        visible.filter { it.status == ChatMessageStatus.STREAMING }.forEach { stale ->
                            chatInteractions.updateMessage(stale.copy(status = ChatMessageStatus.STOPPED))
                        }
                    }
                    val assistants = visible.filter { it.role == MessageRole.ASSISTANT }
                    val versionMap = LinkedHashMap<String, List<MessageVersion>>()
                    val feedbackMap = LinkedHashMap<String, FeedbackRating?>()
                    assistants.forEach { assistant ->
                        var versions = chatInteractions.getVersions(assistant.id)
                        if (versions.isEmpty() && assistant.text.isNotBlank() && assistant.status != ChatMessageStatus.ERROR) {
                            val legacyVersion = MessageVersion(
                                id = UUID.randomUUID().toString(),
                                messageId = assistant.id,
                                content = assistant.text,
                                createdAtMillis = assistant.createdAtMillis,
                                versionIndex = 1
                            )
                            chatInteractions.saveVersion(legacyVersion, activate = true)
                            versions = listOf(legacyVersion)
                        }
                        versionMap[assistant.id] = versions.sortedBy { it.versionIndex }
                        val activeId = assistant.activeVersionId ?: versions.lastOrNull()?.id
                        feedbackMap[assistant.id] = if (activeId != null) {
                            chatInteractions.getFeedback(assistant.id, activeId)?.rating
                        } else null
                    }
                    val recent = visible.map { message ->
                        val versions = versionMap[message.id].orEmpty()
                        val activeVersion = versions.firstOrNull { it.id == message.activeVersionId }
                        PlannerMessage(
                            id = message.id,
                            text = message.text,
                            fromUser = message.role == MessageRole.USER,
                            createdAtMillis = message.createdAtMillis,
                            status = message.status,
                            editedAtMillis = message.editedAtMillis,
                            activeVersionId = message.activeVersionId,
                            versionIndex = activeVersion?.versionIndex ?: 1,
                            versionCount = versions.size.coerceAtLeast(1),
                            versionIds = versions.map { it.id },
                            feedbackRating = feedbackMap[message.id],
                            parentMessageId = message.parentMessageId,
                            isDeleted = message.isDeleted
                        )
                    }
                    _uiState.update { state ->
                        state.copy(
                            messages = (olderMessages + recent).distinctBy { it.id },
                            hasOlderMessages = recent.size >= RECENT_MESSAGES_LIMIT,
                            isLoadingHistory = false,
                            isProcessing = state.isProcessing || (generationJob?.isActive == true && visible.any { it.status == ChatMessageStatus.STREAMING })
                        )
                    }
                }
        }
        viewModelScope.launch {
            baleSyncCoordinator.completions.collect { completion -> appendBaleSyncResultToConversation(completion) }
        }
    }

    fun sendMessage(text: String) {
        val message = text.trim()
        if (message.isBlank() || _uiState.value.isProcessing) return
        val requestGeneration = conversationGeneration
        undoExpiryJob?.cancel()
        _uiState.update { it.copy(isProcessing = true, historyError = null, suggestions = emptyList(), undoMessageIds = emptyList(), undoLabel = null) }
        generationJob = viewModelScope.launch {
            var assistant: ChatMessage? = null
            var streamedText = ""
            try {
                val conversation = ensureConversation()
                val now = System.currentTimeMillis()
                saveConversation(conversation.copy(updatedAtMillis = now))

                val userMessage = ChatMessage(
                    id = UUID.randomUUID().toString(),
                    conversationId = conversation.id,
                    role = MessageRole.USER,
                    text = message,
                    createdAtMillis = now,
                    activeVersionId = UUID.randomUUID().toString(),
                    status = ChatMessageStatus.DONE
                )
                saveChatMessage(userMessage)

                assistant = ChatMessage(
                    id = UUID.randomUUID().toString(),
                    conversationId = conversation.id,
                    role = MessageRole.ASSISTANT,
                    text = "",
                    createdAtMillis = System.currentTimeMillis(),
                    activeVersionId = UUID.randomUUID().toString(),
                    status = ChatMessageStatus.STREAMING,
                    parentMessageId = userMessage.id
                )
                saveChatMessage(assistant!!)
                val result = collectGeneration(userMessage, assistant!!, appendExisting = false, requestGeneration = requestGeneration) { streamedText = it }
                finishGenerationResult(result, assistant!!, streamedText, requestGeneration)
                if (requestGeneration == conversationGeneration && _activeConversationId.value == conversation.id) {
                    _uiState.update { it.copy(isProcessing = false) }
                }
            } catch (cancelled: CancellationException) {
                assistant?.let { target ->
                    withContext(NonCancellable) { persistStoppedMessage(target, streamedText) }
                }
                if (requestGeneration == conversationGeneration) _uiState.update {
                    it.copy(isProcessing = false, streamingMessageId = null, streamingText = "")
                }
            } catch (error: Exception) {
                assistant?.let { target ->
                    withContext(NonCancellable) {
                        runCatching { chatInteractions.updateMessage(target.copy(text = streamedText, status = ChatMessageStatus.ERROR)) }
                    }
                }
                if (requestGeneration == conversationGeneration) {
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            streamingMessageId = null,
                            streamingText = "",
                            historyError = (error as? AiProviderException)?.message
                                ?: "تولید پاسخ انجام نشد؛ پیام تو ذخیره شده است و می‌توانی دوباره تلاش کنی."
                        )
                    }
                }
            }
        }
    }

    private suspend fun collectGeneration(
        userMessage: ChatMessage,
        assistantMessage: ChatMessage,
        appendExisting: Boolean,
        requestGeneration: Long = conversationGeneration,
        onTextChanged: (String) -> Unit
    ): AssistantResult {
        if (requestGeneration != conversationGeneration) throw CancellationException("گفتگوی فعال تغییر کرده است.")
        var content = if (appendExisting) assistantMessage.text else ""
        val input = AssistantInput(
            text = userMessage.text,
            conversationId = userMessage.conversationId,
            assistantMode = assistantMode
        )
        var result: AssistantResult? = null
        var lastPersistAt = 0L
        _uiState.update {
            it.copy(
                streamingMessageId = assistantMessage.id,
                streamingText = content,
                isProcessing = true
            )
        }
        if (!appendExisting) {
            chatInteractions.updateMessage(assistantMessage.copy(text = "", status = ChatMessageStatus.STREAMING))
        } else {
            chatInteractions.updateMessage(assistantMessage.copy(status = ChatMessageStatus.STREAMING))
        }
        try {
            llmEngine.generate(input, GenerationParams()).collect { event ->
                if (requestGeneration != conversationGeneration) throw CancellationException("گفتگوی فعال تغییر کرده است.")
                when (event) {
                    is GenerationEvent.Token -> {
                        content += event.value
                        onTextChanged(content)
                        _uiState.update { state ->
                            state.copy(streamingMessageId = assistantMessage.id, streamingText = content)
                        }
                        val now = System.currentTimeMillis()
                        // Keep the frame loop responsive: update Compose per token, encrypt/persist
                        // at a bounded cadence and once more when the stream completes.
                        if (now - lastPersistAt >= STREAM_PERSIST_INTERVAL_MS) {
                            chatInteractions.updateMessage(assistantMessage.copy(text = content, status = ChatMessageStatus.STREAMING))
                            lastPersistAt = now
                        }
                    }
                    is GenerationEvent.Done -> result = event.result
                    is GenerationEvent.Error -> throw event.cause
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Some providers can close a stream after delivering useful answer text. Preserve the
            // received text as a completed answer instead of replacing it with a false connection
            // failure banner. With no received text, keep the real provider error visible.
            if (content.isBlank()) throw error
            result = AssistantResult(responseText = content)
        }
        if (requestGeneration != conversationGeneration) throw CancellationException("گفتگوی فعال تغییر کرده است.")
        chatInteractions.updateMessage(assistantMessage.copy(text = content, status = ChatMessageStatus.STREAMING))
        val completed = result ?: AssistantResult(content)
        if (content.isBlank() && completed.responseText.isNotBlank()) {
            content = completed.responseText
            onTextChanged(content)
            _uiState.update { it.copy(streamingMessageId = assistantMessage.id, streamingText = content) }
        }
        if (content.isBlank()) throw IllegalStateException("مدل پاسخ متنی معتبری برنگرداند؛ پیام کاربر ذخیره شده است.")
        return completed
    }

    private suspend fun finishGenerationResult(
        result: AssistantResult,
        assistant: ChatMessage,
        streamedText: String,
        requestGeneration: Long = conversationGeneration
    ) {
        if (requestGeneration != conversationGeneration) throw CancellationException("گفتگوی فعال تغییر کرده است.")
        var finalText = streamedText.ifBlank { result.responseText }
        if (result.requestedBaleSync) {
            val accepted = baleSyncCoordinator.request(
                conversationId = assistant.conversationId,
                originalUserText = result.responseText,
                targetChatId = result.requestedBaleChatId,
                targetChatTitle = result.requestedBaleChatTitle
            ) != null
            if (!accepted) finalText = "یک بررسی بله در حال اجراست. پس از پایان آن نتیجه را همین‌جا می‌آورم."
        }
        if (requestGeneration != conversationGeneration) throw CancellationException("گفتگوی فعال تغییر کرده است.")
        if (finalText.isBlank()) throw IllegalStateException("پاسخ خالی بود و به‌عنوان پاسخ موفق ذخیره نشد.")
        val activeVersionId = assistant.activeVersionId
        val versions = chatInteractions.getVersions(assistant.id)
        if (activeVersionId != null && versions.none { it.id == activeVersionId }) {
            val version = MessageVersion(
                id = activeVersionId,
                messageId = assistant.id,
                content = finalText,
                createdAtMillis = System.currentTimeMillis(),
                versionIndex = (versions.maxOfOrNull { it.versionIndex } ?: 0) + 1,
                tokenCount = finalText.split(Regex("\\s+")).count()
            )
            chatInteractions.saveVersion(version, activate = true)
        }
        chatInteractions.updateMessage(assistant.copy(text = finalText, status = ChatMessageStatus.DONE))
        _uiState.update { it.copy(suggestions = result.proposals.take(10)) }
        val conversation = getConversation(assistant.conversationId)
        if (conversation?.title == NEW_CONVERSATION_TITLE) {
            val sourceText = assistant.parentMessageId?.let { chatInteractions.getMessage(it)?.text }.orEmpty()
            val generatedTitle = sourceText.lineSequence().firstOrNull().orEmpty()
                .trim().take(MAX_CONVERSATION_TITLE_LENGTH).ifBlank { NEW_CONVERSATION_TITLE }
            if (generatedTitle != NEW_CONVERSATION_TITLE) {
                saveConversation(conversation.copy(title = generatedTitle, updatedAtMillis = System.currentTimeMillis()))
                if (requestGeneration == conversationGeneration) _uiState.update { it.copy(activeConversationTitle = generatedTitle) }
            }
        }
        if (requestGeneration == conversationGeneration) _uiState.update {
            it.copy(
                streamingMessageId = null,
                streamingText = "",
                isProcessing = false
            )
        }
    }

    /** Commit user-stopped partial text as a real resumable version, never as an empty failed attempt. */
    private suspend fun persistStoppedMessage(message: ChatMessage, partialText: String) {
        val safeText = partialText.ifBlank { message.text }
        val versionId = message.activeVersionId
        if (safeText.isNotBlank() && versionId != null) {
            val versions = chatInteractions.getVersions(message.id)
            val existing = versions.firstOrNull { it.id == versionId }
            chatInteractions.saveVersion(
                MessageVersion(
                    id = versionId,
                    messageId = message.id,
                    content = safeText,
                    createdAtMillis = System.currentTimeMillis(),
                    versionIndex = existing?.versionIndex ?: ((versions.maxOfOrNull { it.versionIndex } ?: 0) + 1),
                    tokenCount = safeText.split(Regex("\\s+")).count()
                ),
                activate = true
            )
        }
        chatInteractions.updateMessage(message.copy(text = safeText, status = ChatMessageStatus.STOPPED))
    }

    fun stopGeneration() {
        generationJob?.takeIf { it.isActive }?.cancel(CancellationException("کاربر تولید پاسخ را متوقف کرد."))
    }

    fun resumeResponse(messageId: String) {
        if (_uiState.value.isProcessing) return
        val requestGeneration = conversationGeneration
        generationJob = viewModelScope.launch { generateForExistingAssistant(messageId, append = true, requestGeneration = requestGeneration) }
    }

    fun retryResponse(messageId: String) = regenerateResponse(messageId)

    fun regenerateResponse(messageId: String) {
        if (_uiState.value.isProcessing) return
        val requestGeneration = conversationGeneration
        generationJob = viewModelScope.launch {
            if (requestGeneration != conversationGeneration) return@launch
            val assistant = chatInteractions.getMessage(messageId) ?: return@launch
            val user = assistant.parentMessageId?.let { chatInteractions.getMessage(it) }
                ?: findParentUser(assistant)
                ?: return@launch
            val pendingVersionId = UUID.randomUUID().toString()
            val target = assistant.copy(
                text = "",
                activeVersionId = pendingVersionId,
                status = ChatMessageStatus.STREAMING
            )
            chatInteractions.updateMessage(target)
            _uiState.update { it.copy(isProcessing = true, historyError = null) }
            var text = ""
            try {
                val result = collectGeneration(user, target, appendExisting = false, requestGeneration = requestGeneration) { text = it }
                finishGenerationResult(result, target, text, requestGeneration)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    if (text.isNotBlank()) persistStoppedMessage(target, text)
                    else chatInteractions.updateMessage(assistant.copy(status = ChatMessageStatus.STOPPED))
                }
            } catch (error: Exception) {
                withContext(NonCancellable) {
                    val failed = if (assistant.text.isNotBlank()) assistant.copy(status = ChatMessageStatus.ERROR)
                    else target.copy(text = text, status = ChatMessageStatus.ERROR)
                    chatInteractions.updateMessage(failed)
                }
                if (requestGeneration == conversationGeneration) _uiState.update { it.copy(historyError = (error as? AiProviderException)?.message ?: error.message ?: "تولید دوباره پاسخ ناموفق بود.") }
            } finally {
                if (requestGeneration == conversationGeneration) _uiState.update { it.copy(isProcessing = false, streamingMessageId = null, streamingText = "") }
            }
        }
    }

    private suspend fun generateForExistingAssistant(messageId: String, append: Boolean, requestGeneration: Long) {
        if (requestGeneration != conversationGeneration) return
        val assistant = chatInteractions.getMessage(messageId) ?: return
        val user = assistant.parentMessageId?.let { chatInteractions.getMessage(it) }
            ?: findParentUser(assistant) ?: return
        _uiState.update { it.copy(isProcessing = true, historyError = null) }
        var text = assistant.text
        try {
            val result = collectGeneration(user, assistant, appendExisting = append, requestGeneration = requestGeneration) { text = it }
            finishGenerationResult(result, assistant, text, requestGeneration)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { persistStoppedMessage(assistant, text) }
        } catch (error: Exception) {
            withContext(NonCancellable) {
                chatInteractions.updateMessage(assistant.copy(text = text, status = ChatMessageStatus.ERROR))
            }
            if (requestGeneration == conversationGeneration) _uiState.update { it.copy(historyError = (error as? AiProviderException)?.message ?: "ادامه پاسخ انجام نشد.") }
        } finally {
            if (requestGeneration == conversationGeneration) _uiState.update { it.copy(isProcessing = false, streamingMessageId = null, streamingText = "") }
        }
    }

    private suspend fun findParentUser(assistant: ChatMessage): ChatMessage? =
        chatInteractions.getMessage(assistant.parentMessageId.orEmpty())
            ?: observeMessages(assistant.conversationId).first()
                .lastOrNull { it.role == MessageRole.USER && it.createdAtMillis <= assistant.createdAtMillis && !it.isDeleted }

    fun editMessage(messageId: String, newText: String) {
        val updatedText = newText.trim()
        if (updatedText.isBlank() || _uiState.value.isProcessing) return
        viewModelScope.launch {
            val message = chatInteractions.getMessage(messageId) ?: return@launch
            if (message.role != MessageRole.USER) return@launch
            val oldVersions = chatInteractions.getVersions(message.id)
            val version = MessageVersion(
                id = UUID.randomUUID().toString(),
                messageId = message.id,
                content = updatedText,
                createdAtMillis = System.currentTimeMillis(),
                versionIndex = (oldVersions.maxOfOrNull { it.versionIndex } ?: 0) + 1
            )
            chatInteractions.saveVersion(version, activate = false)
            chatInteractions.updateMessage(
                message.copy(
                    text = updatedText,
                    activeVersionId = version.id,
                    editedAtMillis = System.currentTimeMillis(),
                    status = ChatMessageStatus.DONE
                )
            )
            val removed = chatInteractions.softDeleteMessagesAfter(message.conversationId, message.createdAtMillis)
            _uiState.update {
                it.copy(
                    editingMessageId = null,
                    undoMessageIds = removed,
                    undoLabel = if (removed.isNotEmpty()) "پیام‌های بعدی حذف شدند" else null,
                    snackbarMessage = if (removed.isNotEmpty()) "پیام و پاسخ‌های بعدی بازتولید می‌شوند." else "پیام ویرایش شد."
                )
            }
            if (removed.isNotEmpty()) scheduleUndoExpiry(removed)
            sendEditedMessageAgain(message.copy(text = updatedText, activeVersionId = version.id))
        }
    }

    private fun sendEditedMessageAgain(userMessage: ChatMessage) {
        if (_uiState.value.isProcessing) return
        val requestGeneration = conversationGeneration
        _uiState.update { it.copy(isProcessing = true, historyError = null) }
        generationJob = viewModelScope.launch {
            if (requestGeneration != conversationGeneration) return@launch
            val assistant = ChatMessage(
                id = UUID.randomUUID().toString(),
                conversationId = userMessage.conversationId,
                role = MessageRole.ASSISTANT,
                text = "",
                createdAtMillis = System.currentTimeMillis(),
                activeVersionId = UUID.randomUUID().toString(),
                status = ChatMessageStatus.STREAMING,
                parentMessageId = userMessage.id
            )
            var text = ""
            try {
                saveChatMessage(assistant)
                val result = collectGeneration(userMessage, assistant, appendExisting = false, requestGeneration = requestGeneration) { text = it }
                finishGenerationResult(result, assistant, text, requestGeneration)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { persistStoppedMessage(assistant, text) }
            } catch (error: Exception) {
                withContext(NonCancellable) {
                    chatInteractions.updateMessage(assistant.copy(text = text, status = ChatMessageStatus.ERROR))
                }
                if (requestGeneration == conversationGeneration) _uiState.update { it.copy(historyError = (error as? AiProviderException)?.message ?: "ارسال دوباره پیام ویرایش‌شده ناموفق بود.") }
            } finally {
                if (requestGeneration == conversationGeneration) _uiState.update { it.copy(isProcessing = false, streamingMessageId = null, streamingText = "") }
            }
        }
    }

    fun openMessageActions(messageId: String) {
        _uiState.update { it.copy(contextMenuMessageId = messageId) }
    }

    fun closeMessageActions() {
        _uiState.update { it.copy(contextMenuMessageId = null) }
    }

    fun beginEdit(messageId: String) {
        _uiState.update { it.copy(editingMessageId = messageId, contextMenuMessageId = null) }
    }

    fun cancelEdit() {
        _uiState.update { it.copy(editingMessageId = null) }
    }

    fun openFeedbackSheet(messageId: String) {
        _uiState.update {
            it.copy(
                feedbackSheetMessageId = messageId,
                feedbackDraftReasons = emptySet(),
                feedbackDraftComment = "",
                contextMenuMessageId = null
            )
        }
    }

    fun closeFeedbackSheet() {
        _uiState.update {
            it.copy(feedbackSheetMessageId = null, feedbackDraftReasons = emptySet(), feedbackDraftComment = "")
        }
    }

    fun toggleFeedbackReason(reason: String) {
        _uiState.update { state ->
            val next = state.feedbackDraftReasons.toMutableSet().apply {
                if (!add(reason)) remove(reason)
            }
            state.copy(feedbackDraftReasons = next)
        }
    }

    fun updateFeedbackComment(comment: String) {
        _uiState.update { it.copy(feedbackDraftComment = comment.take(1_000)) }
    }

    fun submitFeedbackDraft() {
        val state = _uiState.value
        val messageId = state.feedbackSheetMessageId ?: return
        viewModelScope.launch {
            val message = chatInteractions.getMessage(messageId) ?: return@launch
            val versionId = message.activeVersionId ?: chatInteractions.getVersions(messageId).lastOrNull()?.id
                ?: return@launch
            val existing = chatInteractions.getFeedback(messageId, versionId)
            chatInteractions.saveFeedback(
                MessageFeedback(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    messageId = messageId,
                    versionId = versionId,
                    rating = FeedbackRating.DISLIKE,
                    reasons = state.feedbackDraftReasons.toList(),
                    comment = state.feedbackDraftComment.takeIf { it.isNotBlank() },
                    createdAtMillis = System.currentTimeMillis(),
                    synced = false
                )
            )
            closeFeedbackSheet()
            _uiState.update { stateNow ->
                stateNow.copy(
                    messages = stateNow.messages.map { if (it.id == messageId) it.copy(feedbackRating = FeedbackRating.DISLIKE) else it },
                    snackbarMessage = "بازخوردت روی همین گوشی ذخیره شد."
                )
            }
        }
    }

    fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun dismissSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch {
            val message = chatInteractions.getMessage(messageId) ?: return@launch
            val affected = if (message.role == MessageRole.USER) {
                val later = chatInteractions.softDeleteMessagesAfter(message.conversationId, message.createdAtMillis)
                chatInteractions.softDeleteMessage(message.id)
                listOf(message.id) + later
            } else {
                chatInteractions.softDeleteMessage(message.id)
                listOf(message.id)
            }
            _uiState.update {
                it.copy(
                    contextMenuMessageId = null,
                    editingMessageId = null,
                    undoMessageIds = affected,
                    undoLabel = "پیام حذف شد",
                    snackbarMessage = "پیام حذف شد؛ تا ۵ ثانیه می‌توانی بازگردانی کنی."
                )
            }
            scheduleUndoExpiry(affected)
        }
    }

    private fun scheduleUndoExpiry(ids: List<String>) {
        undoExpiryJob?.cancel()
        undoExpiryJob = viewModelScope.launch {
            delay(5_000L)
            _uiState.update { state ->
                if (state.undoMessageIds == ids) state.copy(undoMessageIds = emptyList(), undoLabel = null)
                else state
            }
        }
    }

    fun undoDelete() {
        val ids = _uiState.value.undoMessageIds
        if (ids.isEmpty()) return
        undoExpiryJob?.cancel()
        viewModelScope.launch {
            chatInteractions.restoreMessages(ids)
            _uiState.update { it.copy(undoMessageIds = emptyList(), undoLabel = null, snackbarMessage = "پیام‌ها بازگردانده شدند.") }
        }
    }

    fun submitFeedback(messageId: String, rating: FeedbackRating, reasons: List<String> = emptyList(), comment: String? = null) {
        viewModelScope.launch {
            val message = chatInteractions.getMessage(messageId) ?: return@launch
            val versionId = message.activeVersionId ?: chatInteractions.getVersions(messageId).lastOrNull()?.id ?: return@launch
            val existing = chatInteractions.getFeedback(messageId, versionId)
            val nextRating = if (rating == FeedbackRating.LIKE && existing?.rating == FeedbackRating.LIKE) {
                chatInteractions.removeFeedback(messageId, versionId, FeedbackRating.LIKE.name)
                null
            } else {
                chatInteractions.saveFeedback(
                    MessageFeedback(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        messageId = messageId,
                        versionId = versionId,
                        rating = rating,
                        reasons = reasons,
                        comment = comment?.takeIf { it.isNotBlank() },
                        createdAtMillis = System.currentTimeMillis(),
                        synced = false
                    )
                )
                rating
            }
            _uiState.update { stateNow ->
                stateNow.copy(messages = stateNow.messages.map { if (it.id == messageId) it.copy(feedbackRating = nextRating) else it })
            }
        }
    }

    fun selectVersion(messageId: String, versionId: String) {
        viewModelScope.launch {
            chatInteractions.activateVersion(messageId, versionId)
            _uiState.update { it.copy(snackbarMessage = "نسخه پاسخ تغییر کرد؛ ادامه گفتگو از همین نسخه انجام می‌شود.") }
        }
    }

    /** After foreground WebView sync + WorkManager analysis, append a normal local assistant message. */
    private suspend fun appendBaleSyncResultToConversation(completion: BaleSyncCompletion) {
        val conversationId = completion.conversationId ?: return
        val shouldShowProcessing = _activeConversationId.value == conversationId
        if (shouldShowProcessing) _uiState.update { it.copy(isProcessing = true, historyError = null) }
        try {
            val responseText = completion.directAnswer?.takeIf { it.isNotBlank() }?.let { answer ->
                if (completion.analysisSucceeded) answer
                else answer + "\n\n" + "پاسخ بر اساس پیام‌های موقت محلی تهیه شد، اما تکمیل تحلیل و تبدیل آن‌ها به بینش‌های پایدار هنوز تأیید نشده است؛ اگر تحلیل کامل نشده باشد، صف موقت برای تلاش مجدد نگه داشته می‌شود."
            } ?: withContext(Dispatchers.Default) {
                processAssistantMessage(
                    AssistantInput(
                        text = completion.originalUserText.ifBlank {
                            "پیام‌های مهم استخراج‌شده از بله را خلاصه کن و موارد نیازمند توجه را توضیح بده."
                        },
                        conversationId = conversationId,
                        baleSyncReport = completion.toAssistantReport(),
                        baleTargetChatId = completion.targetChatId
                    )
                ).responseText
            }
            saveChatMessage(
                ChatMessage(
                    id = UUID.randomUUID().toString(),
                    conversationId = conversationId,
                    role = MessageRole.ASSISTANT,
                    text = responseText,
                    createdAtMillis = System.currentTimeMillis(),
                    status = ChatMessageStatus.DONE
                )
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (shouldShowProcessing) {
                _uiState.update { it.copy(historyError = (error as? AiProviderException)?.message ?: "بررسی بله انجام شد، اما ساخت پاسخ نهایی ممکن نشد.") }
            }
        } finally {
            if (shouldShowProcessing) _uiState.update { it.copy(isProcessing = false) }
        }
    }

    fun markSaved(proposal: PlannerProposal) {
        _uiState.update { it.copy(suggestions = it.suggestions.filterNot { item -> item.id == proposal.id }) }
        viewModelScope.launch {
            runCatching {
                val conversation = ensureConversation()
                saveChatMessage(
                    ChatMessage(
                        id = UUID.randomUUID().toString(),
                        conversationId = conversation.id,
                        role = MessageRole.ASSISTANT,
                        text = "کار «${proposal.title}» به فهرست کارهای من اضافه شد.",
                        createdAtMillis = System.currentTimeMillis()
                    )
                )
            }.onFailure { _uiState.update { state -> state.copy(historyError = "کار ذخیره شد، اما ثبت پیام تأیید در تاریخچه انجام نشد.") } }
        }
    }

    fun loadOlderMessages() {
        val conversationId = _activeConversationId.value ?: return
        val current = _uiState.value
        if (!current.hasOlderMessages || current.isLoadingOlderMessages) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingOlderMessages = true, historyError = null) }
            try {
                val offset = RECENT_MESSAGES_LIMIT + olderMessages.size
                val page = loadOlderMessagesPage(conversationId, offset, OLDER_PAGE_SIZE)
                val versionMap = mutableMapOf<String, List<MessageVersion>>()
                val feedbackMap = mutableMapOf<String, FeedbackRating?>()
                page.filter { it.role == MessageRole.ASSISTANT && !it.isDeleted }.forEach { message ->
                    val versions = chatInteractions.getVersions(message.id)
                    versionMap[message.id] = versions
                    val activeVersionId = message.activeVersionId ?: versions.lastOrNull()?.id
                    if (activeVersionId != null) {
                        feedbackMap[message.id] = chatInteractions.getFeedback(message.id, activeVersionId)?.rating
                    }
                }
                val mapped = page.filterNot { it.isDeleted }.map { message ->
                    val versions = versionMap[message.id].orEmpty()
                    val activeIndex = versions.indexOfFirst { it.id == message.activeVersionId }.let { if (it >= 0) it + 1 else 1 }
                    PlannerMessage(
                        id = message.id,
                        text = message.text,
                        fromUser = message.role == MessageRole.USER,
                        createdAtMillis = message.createdAtMillis,
                        status = message.status,
                        editedAtMillis = message.editedAtMillis,
                        activeVersionId = message.activeVersionId,
                        parentMessageId = message.parentMessageId,
                        feedbackRating = feedbackMap[message.id],
                        versionCount = versions.size.coerceAtLeast(1),
                        versionIndex = activeIndex,
                        versionIds = versions.sortedBy { it.versionIndex }.map { it.id }
                    )
                }
                olderMessages = (mapped + olderMessages).distinctBy { it.id }
                _uiState.update { state ->
                    state.copy(
                        messages = (mapped + state.messages).distinctBy { it.id },
                        hasOlderMessages = page.size == OLDER_PAGE_SIZE,
                        isLoadingOlderMessages = false
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingOlderMessages = false, historyError = "پیام‌های قدیمی‌تر بارگذاری نشدند.") }
            }
        }
    }

    fun dismissSuggestion(proposalId: String) {
        _uiState.update { it.copy(suggestions = it.suggestions.filterNot { proposal -> proposal.id == proposalId }) }
    }

    suspend fun openLatestConversationIfNeeded() = conversationMutex.withLock {
        if (_activeConversationId.value != null || latestLoadAttempted) return@withLock
        conversationGeneration++
        latestLoadAttempted = true
        newConversationPending = false
        _uiState.update { it.copy(isLoadingHistory = true, historyError = null) }
        try {
            val latest = getLatestConversation(conversationIdPrefix)
            if (latest != null) activate(latest) else _uiState.update { it.copy(isLoadingHistory = false) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            latestLoadAttempted = false
            _uiState.update { it.copy(isLoadingHistory = false, historyError = "بازیابی تاریخچه گفتگو ممکن نشد.") }
        }
    }

    suspend fun prepareFreshHomeChat() = conversationMutex.withLock {
        generationJob?.cancel()
        conversationGeneration++
        latestLoadAttempted = true
        newConversationPending = true
        olderMessages = emptyList()
        _uiState.value = PlannerUiState(
            isLoadingHistory = false,
            activeConversationId = null,
            activeConversationTitle = NEW_CONVERSATION_TITLE,
            homeChatSessionKey = conversationGeneration
        )
        _activeConversationId.value = null
    }

    suspend fun startNewConversation(): String = conversationMutex.withLock {
        generationJob?.cancel()
        conversationGeneration++
        latestLoadAttempted = true
        newConversationPending = false
        val conversation = createConversation()
        activate(conversation)
        conversation.id
    }

    suspend fun openConversation(id: String) = conversationMutex.withLock {
        generationJob?.cancel()
        conversationGeneration++
        latestLoadAttempted = true
        newConversationPending = false
        val conversation = getConversation(id) ?: throw IllegalArgumentException("گفتگوی انتخاب‌شده دیگر وجود ندارد.")
        if (_activeConversationId.value != conversation.id) activate(conversation)
        else _uiState.update {
            it.copy(
                activeConversationTitle = conversation.title,
                isProcessing = false,
                streamingMessageId = null,
                streamingText = "",
                editingMessageId = null,
                contextMenuMessageId = null,
                feedbackSheetMessageId = null
            )
        }
    }

    private suspend fun ensureConversation(): Conversation = conversationMutex.withLock {
        val activeId = _activeConversationId.value
        if (activeId != null) getConversation(activeId)?.let { return@withLock it }
        val conversation = if (newConversationPending) createConversation() else getLatestConversation(conversationIdPrefix) ?: createConversation()
        activate(conversation, preserveProcessing = _uiState.value.isProcessing)
        conversation
    }

    private suspend fun createConversation(): Conversation {
        val now = System.currentTimeMillis()
        return Conversation(
            id = (conversationIdPrefix ?: "") + UUID.randomUUID().toString(),
            title = if (assistantMode == AssistantMode.PLANNER) "گفتگوی برنامه‌ریزی" else NEW_CONVERSATION_TITLE,
            createdAtMillis = now,
            updatedAtMillis = now
        ).also { saveConversation(it) }
    }

    private fun activate(conversation: Conversation, preserveProcessing: Boolean = false) {
        newConversationPending = false
        undoExpiryJob?.cancel()
        olderMessages = emptyList()
        _uiState.update {
            it.copy(
                messages = emptyList(),
                suggestions = emptyList(),
                historyError = null,
                isLoadingHistory = true,
                isProcessing = preserveProcessing,
                activeConversationId = conversation.id,
                activeConversationTitle = conversation.title,
                undoMessageIds = emptyList(),
                undoLabel = null,
                streamingMessageId = null,
                streamingText = "",
                editingMessageId = null,
                contextMenuMessageId = null,
                feedbackSheetMessageId = null,
                feedbackDraftReasons = emptySet(),
                feedbackDraftComment = ""
            )
        }
        _activeConversationId.value = conversation.id
    }

    private companion object {
        const val NEW_CONVERSATION_TITLE = "گفتگوی جدید"
        const val MAX_CONVERSATION_TITLE_LENGTH = 48
        const val RECENT_MESSAGES_LIMIT = 100
        const val OLDER_PAGE_SIZE = 100
        const val STREAM_PERSIST_INTERVAL_MS = 250L
    }
}

typealias PlannerViewModel = ChatViewModel
