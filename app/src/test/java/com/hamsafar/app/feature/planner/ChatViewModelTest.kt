package com.hamsafar.app.feature.planner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.hamsafar.app.domain.engine.AssistantEngine
import com.hamsafar.app.domain.engine.GenerationEvent
import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.model.AssistantMode
import com.hamsafar.app.domain.model.AssistantResult
import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.ChatMessageStatus
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.domain.model.FeedbackRating
import com.hamsafar.app.domain.model.MemoryFact
import com.hamsafar.app.domain.model.MessageFeedback
import com.hamsafar.app.domain.model.MessageRole
import com.hamsafar.app.domain.model.MessageVersion
import com.hamsafar.app.domain.model.UserPreference
import com.hamsafar.app.domain.plugins.BaleSyncCoordinator
import com.hamsafar.app.domain.repository.ChatInteractionRepository
import com.hamsafar.app.domain.repository.ConversationRepository
import com.hamsafar.app.domain.repository.UserMemoryRepository
import com.hamsafar.app.domain.usecase.GetConversation
import com.hamsafar.app.domain.usecase.GetLatestConversation
import com.hamsafar.app.domain.usecase.LoadOlderConversationMessages
import com.hamsafar.app.domain.usecase.ObserveConversationMessages
import com.hamsafar.app.domain.usecase.ProcessAssistantMessage
import com.hamsafar.app.domain.usecase.SaveChatMessage
import com.hamsafar.app.domain.usecase.SaveConversation
import com.hamsafar.app.engine.ai.FakeLlmEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher()
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private lateinit var repository: InMemoryConversationRepository
    private lateinit var viewModel: ChatViewModel
    private var viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        repository = InMemoryConversationRepository()
        viewModel = newViewModel(FakeLlmEngine(response = { "پاسخ به ${it.text}" }, delayMillis = 0L))
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
    }

    @Test
    fun plannerModeUsesItsOwnConversationNamespace() = runTest(mainDispatcherRule.dispatcher) {
        viewModel = newViewModel(
            FakeLlmEngine(response = { "برنامه پیشنهادی" }, delayMillis = 0L),
            assistantMode = AssistantMode.PLANNER,
            conversationIdPrefix = "planner_"
        )
        viewModel.openLatestConversationIfNeeded()
        viewModel.sendMessage("فردا جلسه دارم")
        advanceUntilIdle()
        assertTrue(requireNotNull(viewModel.activeConversationId.value).startsWith("planner_"))
    }

    @Test
    fun sendMessage_savesUserAndStreamsAssistantReply() = runTest(mainDispatcherRule.dispatcher) {
        viewModel.sendMessage("سلام هم‌سفر")
        advanceUntilIdle()

        val messages = viewModel.uiState.value.messages
        assertEquals(2, messages.size)
        assertTrue(messages.first().fromUser)
        assertEquals("سلام هم‌سفر", messages.first().text)
        assertFalse(messages.last().fromUser)
        assertEquals("پاسخ به سلام هم‌سفر", messages.last().text)
        assertEquals(ChatMessageStatus.DONE, messages.last().status)
    }

    @Test
    fun streamFailureAfterAnswerTextPreservesReceivedAnswerWithoutConnectionError() = runTest(mainDispatcherRule.dispatcher) {
        viewModel = newViewModel(FailingAfterTokenLlmEngine())
        viewModel.sendMessage("این پاسخ را دریافت کن")
        advanceUntilIdle()

        val assistant = viewModel.uiState.value.messages.last()
        assertEquals("پاسخ دریافت‌شده", assistant.text)
        assertEquals(ChatMessageStatus.DONE, assistant.status)
        assertEquals(null, viewModel.uiState.value.historyError)
        assertFalse(viewModel.uiState.value.isProcessing)
    }

    @Test
    fun failedRegenerationDoesNotCreateAnEmptySelectableVersion() = runTest(mainDispatcherRule.dispatcher) {
        viewModel = newViewModel(FailingBeforeTokenLlmEngine())
        viewModel.sendMessage("پاسخ بده")
        advanceUntilIdle()
        val assistant = viewModel.uiState.value.messages.last()
        assertEquals(ChatMessageStatus.ERROR, assistant.status)
        assertEquals(0, repository.getVersions(assistant.id).size)

        viewModel.retryResponse(assistant.id)
        advanceUntilIdle()
        assertEquals(0, repository.getVersions(assistant.id).size)
        assertEquals(ChatMessageStatus.ERROR, repository.getMessage(assistant.id)?.status)
    }

    @Test
    fun stopGeneration_preservesPartialTextAndMarksStopped() = runTest(mainDispatcherRule.dispatcher) {
        viewModel = newViewModel(PausingLlmEngine())
        viewModel.sendMessage("یک پاسخ طولانی بده")
        runCurrent()
        assertTrue(viewModel.uiState.value.isProcessing)
        assertTrue(viewModel.uiState.value.streamingText.isNotBlank())

        viewModel.stopGeneration()
        advanceUntilIdle()

        val assistant = viewModel.uiState.value.messages.last()
        assertEquals(ChatMessageStatus.STOPPED, assistant.status)
        assertEquals("بخش اول", assistant.text)
        assertFalse(viewModel.uiState.value.isProcessing)
    }

    @Test
    fun editMessage_keepsOldVersionAndRegeneratesFollowingAnswer() = runTest(mainDispatcherRule.dispatcher) {
        viewModel.sendMessage("متن اولیه")
        advanceUntilIdle()
        val user = viewModel.uiState.value.messages.first()

        viewModel.editMessage(user.id, "متن اصلاح‌شده")
        advanceUntilIdle()

        val messages = viewModel.uiState.value.messages
        assertEquals("متن اصلاح‌شده", messages.first().text)
        assertNotNull(messages.first().editedAtMillis)
        assertEquals("پاسخ به متن اصلاح‌شده", messages.last().text)
        assertTrue(repository.getVersions(user.id).size >= 2)
    }

    @Test
    fun resumeResponse_appendsToStoppedVersion() = runTest(mainDispatcherRule.dispatcher) {
        viewModel.sendMessage("ادامه بده")
        advanceUntilIdle()
        val user = repository.observeMessages(viewModel.activeConversationId.value!!).first().first()
        val assistant = ChatMessage(
            id = UUID.randomUUID().toString(),
            conversationId = user.conversationId,
            role = MessageRole.ASSISTANT,
            text = "بخش قبلی",
            createdAtMillis = System.currentTimeMillis(),
            status = ChatMessageStatus.STOPPED,
            parentMessageId = user.id
        )
        repository.saveMessage(assistant)
        viewModel.resumeResponse(assistant.id)
        advanceUntilIdle()

        val resumed = viewModel.uiState.value.messages.last()
        assertTrue(resumed.text.startsWith("بخش قبلی"))
        assertTrue(resumed.text.contains("پاسخ به ادامه بده"))
        assertEquals(ChatMessageStatus.DONE, resumed.status)
    }

    @Test
    fun feedbackDraft_isPersistedLocallyForActiveVersion() = runTest(mainDispatcherRule.dispatcher) {
        viewModel.sendMessage("این پاسخ را ارزیابی کن")
        advanceUntilIdle()
        val assistant = viewModel.uiState.value.messages.last()

        viewModel.openFeedbackSheet(assistant.id)
        viewModel.toggleFeedbackReason("ناقص بود")
        viewModel.toggleFeedbackReason("طولانی بود")
        viewModel.updateFeedbackComment("مثال بیشتری لازم بود")
        viewModel.submitFeedbackDraft()
        advanceUntilIdle()

        val versionId = repository.getVersions(assistant.id).last().id
        val feedback = repository.getFeedback(assistant.id, versionId)
        assertNotNull(feedback)
        assertEquals(FeedbackRating.DISLIKE, feedback?.rating)
        assertEquals(setOf("ناقص بود", "طولانی بود"), feedback?.reasons?.toSet())
        assertEquals("مثال بیشتری لازم بود", feedback?.comment)
        assertFalse(feedback?.synced ?: true)
    }

    private fun newViewModel(
        engine: com.hamsafar.app.domain.engine.LlmEngine,
        assistantMode: AssistantMode = AssistantMode.GENERAL,
        conversationIdPrefix: String? = null
    ): ChatViewModel {
        viewModelStore.clear()
        viewModelStore = ViewModelStore()
        val process = ProcessAssistantMessage(StubAssistantEngine(), repository, EmptyUserMemoryRepository())
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = ChatViewModel(
                process, ObserveConversationMessages(repository), GetConversation(repository),
                GetLatestConversation(repository), LoadOlderConversationMessages(repository),
                SaveConversation(repository), SaveChatMessage(repository), BaleSyncCoordinator(), repository, engine,
                assistantMode, conversationIdPrefix
            ) as T
        }
        return ViewModelProvider(viewModelStore, factory)[ChatViewModel::class.java]
    }

    private class FailingAfterTokenLlmEngine : com.hamsafar.app.domain.engine.LlmEngine {
        override fun generate(input: AssistantInput, params: com.hamsafar.app.domain.engine.GenerationParams) = flow {
            emit(GenerationEvent.Token("پاسخ دریافت‌شده"))
            throw java.io.IOException("test stream closed after content")
        }
    }

    private class FailingBeforeTokenLlmEngine : com.hamsafar.app.domain.engine.LlmEngine {
        override fun generate(input: AssistantInput, params: com.hamsafar.app.domain.engine.GenerationParams) = flow {
            throw java.io.IOException("provider unavailable")
        }
    }

    private class PausingLlmEngine : com.hamsafar.app.domain.engine.LlmEngine {
        override fun generate(input: AssistantInput, params: com.hamsafar.app.domain.engine.GenerationParams) = flow {
            emit(GenerationEvent.Token("بخش اول"))
            awaitCancellation()
        }
    }

    private class StubAssistantEngine : AssistantEngine {
        override suspend fun process(input: AssistantInput) = AssistantResult("پاسخ آزمایشی")
    }
}

private class EmptyUserMemoryRepository : UserMemoryRepository {
    override fun observePreferences(): Flow<List<UserPreference>> = MutableStateFlow(emptyList())
    override fun observeFacts(): Flow<List<MemoryFact>> = MutableStateFlow(emptyList())
    override suspend fun savePreference(preference: UserPreference) = Unit
    override suspend fun saveFact(fact: MemoryFact) = Unit
    override suspend fun setFactEnabled(id: String, enabled: Boolean) = Unit
    override suspend fun setPreferenceEnabled(key: String, enabled: Boolean) = Unit
    override suspend fun deleteFact(id: String) = Unit
    override suspend fun deletePreference(key: String) = Unit
    override suspend fun clearAll() = Unit
}

private class InMemoryConversationRepository : ConversationRepository, ChatInteractionRepository {
    private val conversations = MutableStateFlow<List<Conversation>>(emptyList())
    private val messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val versions = mutableMapOf<String, MutableList<MessageVersion>>()
    private val feedback = mutableMapOf<Pair<String, String>, MessageFeedback>()

    override fun observeConversations(): Flow<List<Conversation>> = conversations
    override fun observeConversations(limit: Int): Flow<List<Conversation>> = conversations.map { it.sortedByDescending(Conversation::updatedAtMillis).take(limit) }
    override suspend fun loadConversationPage(offset: Int, limit: Int): List<Conversation> = conversations.value.sortedByDescending(Conversation::updatedAtMillis).drop(offset).take(limit)
    override suspend fun getConversation(id: String): Conversation? = conversations.value.firstOrNull { it.id == id }
    override suspend fun getLatestConversation(idPrefix: String?): Conversation? = conversations.value
        .filter { idPrefix == null && !it.id.startsWith("planner_") || idPrefix != null && it.id.startsWith(idPrefix) }
        .maxByOrNull(Conversation::updatedAtMillis)
    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> = messages.map { rows -> rows.filter { it.conversationId == conversationId }.sortedBy(ChatMessage::createdAtMillis) }
    override fun observeRecentMessages(conversationId: String, limit: Int): Flow<List<ChatMessage>> = observeMessages(conversationId).map { it.takeLast(limit) }
    override suspend fun getMessagesForSummary(conversationId: String, limit: Int): List<ChatMessage> = messages.value.filter { it.conversationId == conversationId && !it.isDeleted }.takeLast(limit)
    override suspend fun getMessageCount(conversationId: String): Int = messages.value.count { it.conversationId == conversationId }
    override suspend fun loadOlderMessages(conversationId: String, offset: Int, limit: Int): List<ChatMessage> = messages.value.filter { it.conversationId == conversationId }.sortedByDescending(ChatMessage::createdAtMillis).drop(offset).take(limit).reversed()
    override suspend fun saveConversation(conversation: Conversation) { conversations.value = (conversations.value.filterNot { it.id == conversation.id } + conversation) }
    override suspend fun saveMessage(message: ChatMessage) {
        messages.value = (messages.value.filterNot { it.id == message.id } + message).sortedBy(ChatMessage::createdAtMillis)
        if (versions[message.id].isNullOrEmpty() &&
            (message.text.isNotBlank() || message.status != ChatMessageStatus.STREAMING)) {
            val id = message.activeVersionId ?: UUID.randomUUID().toString()
            versions[message.id] = mutableListOf(MessageVersion(id, message.id, message.text, message.createdAtMillis, 1))
            if (message.activeVersionId == null) {
                messages.value = messages.value.map { if (it.id == message.id) it.copy(activeVersionId = id) else it }
            }
        }
    }
    override suspend fun setPinned(id: String, pinned: Boolean, pinnedAtMillis: Long?) {
        conversations.value = conversations.value.map { if (it.id == id) it.copy(isPinned = pinned, pinnedAtMillis = pinnedAtMillis) else it }
    }
    override suspend fun deleteConversation(id: String) {
        conversations.value = conversations.value.filterNot { it.id == id }
        messages.value = messages.value.filterNot { it.conversationId == id }
    }
    override suspend fun deleteAllConversations() { conversations.value = emptyList(); messages.value = emptyList(); versions.clear(); feedback.clear() }

    override suspend fun getMessage(id: String): ChatMessage? = messages.value.firstOrNull { it.id == id }
    override suspend fun updateMessage(message: ChatMessage) {
        messages.value = messages.value.map { if (it.id == message.id) message else it }
        val active = message.activeVersionId
        if (active != null) {
            val list = versions.getOrPut(message.id) { mutableListOf() }
            val index = list.indexOfFirst { it.id == active }
            if (index >= 0) list[index] = list[index].copy(content = message.text)
            // RoomConversationRepository does not materialize an absent version until a
            // successful generation is committed by saveVersion().
        }
    }
    override suspend fun softDeleteMessage(id: String) { messages.value = messages.value.map { if (it.id == id) it.copy(isDeleted = true) else it } }
    override suspend fun softDeleteMessagesAfter(conversationId: String, createdAtMillis: Long): List<String> {
        val affected = messages.value.filter { it.conversationId == conversationId && it.createdAtMillis > createdAtMillis && !it.isDeleted }.map { it.id }
        messages.value = messages.value.map { if (it.id in affected) it.copy(isDeleted = true) else it }
        return affected
    }
    override suspend fun restoreMessages(ids: List<String>) { messages.value = messages.value.map { if (it.id in ids) it.copy(isDeleted = false) else it } }
    override suspend fun saveVersion(version: MessageVersion, activate: Boolean) {
        val list = versions.getOrPut(version.messageId) { mutableListOf() }
        list.removeAll { it.id == version.id }
        list += version
        if (activate) {
            messages.value = messages.value.map { if (it.id == version.messageId) it.copy(activeVersionId = version.id, text = version.content) else it }
        }
    }
    override suspend fun getVersions(messageId: String): List<MessageVersion> = versions[messageId].orEmpty().sortedBy(MessageVersion::versionIndex)
    override suspend fun activateVersion(messageId: String, versionId: String) {
        val version = versions[messageId]?.firstOrNull { it.id == versionId } ?: return
        messages.value = messages.value.map { if (it.id == messageId) it.copy(activeVersionId = version.id, text = version.content) else it }
    }
    override suspend fun saveFeedback(feedback: MessageFeedback) { this.feedback[feedback.messageId to feedback.versionId] = feedback }
    override suspend fun getFeedback(messageId: String, versionId: String): MessageFeedback? = feedback[messageId to versionId]
    override suspend fun removeFeedback(messageId: String, versionId: String, rating: String) {
        val key = messageId to versionId
        if (feedback[key]?.rating?.name == rating) feedback.remove(key)
    }
}
