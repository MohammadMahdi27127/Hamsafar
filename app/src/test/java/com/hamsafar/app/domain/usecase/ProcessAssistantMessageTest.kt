package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.engine.AssistantEngine
import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.model.AssistantResult
import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.domain.model.ConversationSummary
import com.hamsafar.app.domain.model.MemoryFact
import com.hamsafar.app.domain.model.MessageRole
import com.hamsafar.app.domain.model.UserPreference
import com.hamsafar.app.domain.repository.ConversationRepository
import com.hamsafar.app.domain.repository.ConversationSummaryRepository
import com.hamsafar.app.domain.repository.UserMemoryRepository
import com.hamsafar.app.domain.plugins.BaleAnalysisBatch
import com.hamsafar.app.domain.plugins.BaleChatCandidate
import com.hamsafar.app.domain.plugins.BaleChatSummary
import com.hamsafar.app.domain.plugins.BaleInsightType
import com.hamsafar.app.domain.plugins.BaleStoredInsight
import com.hamsafar.app.domain.plugins.BaleStoredMessage
import com.hamsafar.app.domain.plugins.BaleSyncRepository
import com.hamsafar.app.domain.plugins.BaleSyncResult
import com.hamsafar.app.domain.plugins.BaleVisibleMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class ProcessAssistantMessageTest {

    @Test
    fun explicitBaleRefreshRequestReturnsForegroundActionWithoutCallingModel() = runBlocking {
        val baleRepository = object : BaleSyncRepository {
            override fun observeChats(): Flow<List<BaleChatSummary>> = flowOf(emptyList())
            override fun observeSelectedChatCount(): Flow<Int> = flowOf(2)
            override suspend fun saveDiscoveredChats(candidates: List<BaleChatCandidate>) = Unit
            override suspend fun toggleChatSelection(candidate: BaleChatCandidate): Boolean = false
            override suspend fun setChatSelected(chatId: String, selected: Boolean) = Unit
            override suspend fun syncVisibleMessages(chatId: String, messages: List<BaleVisibleMessage>) = BaleSyncResult(0, 0, 0)
            override suspend fun loadStoredMessages(chatId: String, limit: Int): List<BaleStoredMessage> = emptyList()
            override suspend fun loadUnanalyzedMessages(chatId: String, limit: Int): List<BaleStoredMessage> = emptyList()
            override suspend fun loadInsights(chatId: String, limit: Int): List<BaleStoredInsight> = emptyList()
            override suspend fun purgeExpiredInsights(nowMillis: Long): Int = 0
            override suspend fun applyAnalysisBatch(batch: BaleAnalysisBatch): Int = 0
            override suspend fun deleteChat(chatId: String) = Unit
            override suspend fun deleteAllChats() = Unit
        }
        var engineCalled = false
        val engine = object : AssistantEngine {
            override suspend fun process(input: AssistantInput): AssistantResult {
                engineCalled = true
                return AssistantResult("این نباید اجرا شود")
            }
        }

        val result = ProcessAssistantMessage(
            engine,
            FakeConversationRepository(emptyList()),
            FakeUserMemoryRepository(emptyList(), emptyList()),
            baleSyncRepository = baleRepository
        )(AssistantInput(text = "برو تو بله و پیام‌های مهم من رو چک کن"))

        assertTrue(result.requestedBaleSync)
        assertFalse(engineCalled)
        assertTrue(result.responseText.contains("WebView رسمی بله"))
    }

    @Test
    fun namedSelectedBaleChannelCreatesTargetedForegroundRefresh() = runBlocking {
        val selected = BaleChatSummary(
            id = "a".repeat(64),
            title = "کانال صفا ۲۷",
            isSelected = true,
            lastMessageTimestampMillis = 0L,
            lastSuccessfulSyncAtMillis = null,
            hasStoredRoute = true
        )
        val baleRepository = object : BaleSyncRepository {
            override fun observeChats(): Flow<List<BaleChatSummary>> = flowOf(listOf(selected))
            override suspend fun saveDiscoveredChats(candidates: List<BaleChatCandidate>) = Unit
            override suspend fun toggleChatSelection(candidate: BaleChatCandidate): Boolean = false
            override suspend fun setChatSelected(chatId: String, selected: Boolean) = Unit
            override suspend fun syncVisibleMessages(chatId: String, messages: List<BaleVisibleMessage>) = BaleSyncResult(0, 0, 0)
            override suspend fun loadStoredMessages(chatId: String, limit: Int): List<BaleStoredMessage> = emptyList()
            override suspend fun loadUnanalyzedMessages(chatId: String, limit: Int): List<BaleStoredMessage> = emptyList()
            override suspend fun loadInsights(chatId: String, limit: Int): List<BaleStoredInsight> = emptyList()
            override suspend fun purgeExpiredInsights(nowMillis: Long): Int = 0
            override suspend fun applyAnalysisBatch(batch: BaleAnalysisBatch): Int = 0
            override suspend fun deleteChat(chatId: String) = Unit
            override suspend fun deleteAllChats() = Unit
        }
        var engineCalled = false
        val engine = object : AssistantEngine {
            override suspend fun process(input: AssistantInput): AssistantResult {
                engineCalled = true
                return AssistantResult("این نباید اجرا شود")
            }
        }

        val result = ProcessAssistantMessage(
            engine,
            FakeConversationRepository(emptyList()),
            FakeUserMemoryRepository(emptyList(), emptyList()),
            baleSyncRepository = baleRepository
        )(AssistantInput(text = "در کانال صفا ۲۷ چه پیامی آمده؟"))

        assertTrue(result.requestedBaleSync)
        assertEquals(selected.id, result.requestedBaleChatId)
        assertEquals(selected.title, result.requestedBaleChatTitle)
        assertFalse(engineCalled)
    }

    @Test
    fun onlyEnabledUserMemoryAndRecentConversationArePassedToEngine() = runBlocking {
        val messages = (1..15).map { index ->
            ChatMessage(
                id = "m$index",
                conversationId = "conversation-1",
                role = if (index % 2 == 0) MessageRole.ASSISTANT else MessageRole.USER,
                text = "message-$index",
                createdAtMillis = index.toLong()
            )
        }
        val preferences = listOf(
            UserPreference("work-start", "08:00", 1L, true),
            UserPreference("disabled", "private", 2L, false)
        )
        val facts = listOf(
            MemoryFact("fact-1", "ترجیح می‌دهم کارهای مهم صبح باشند", "user", 1L, isEnabled = true),
            MemoryFact("fact-2", "این مورد غیرفعال است", "user", 2L, isEnabled = false)
        )
        val conversations = FakeConversationRepository(messages)
        val memory = FakeUserMemoryRepository(preferences, facts)
        var captured: AssistantInput? = null
        val engine = object : AssistantEngine {
            override suspend fun process(input: AssistantInput): AssistantResult {
                captured = input
                return AssistantResult("ok")
            }
        }

        ProcessAssistantMessage(engine, conversations, memory)(
            AssistantInput(text = "message-15", conversationId = "conversation-1")
        )

        val result = requireNotNull(captured)
        assertEquals(12, result.context.size)
        assertEquals("message-3", result.context.first().text)
        assertEquals("message-14", result.context.last().text)
        assertEquals(listOf("work-start"), result.userPreferences.map { it.key })
        assertEquals(listOf("fact-1"), result.userMemoryFacts.map { it.id })
        assertTrue(result.context.none { it.text == "message-15" })
    }

    @Test
    fun onlyExplicitlyAttachedConversationSummariesArePassedToEngine() = runBlocking {
        val attached = ConversationSummary(
            id = "summary-1",
            sourceConversationId = "source-1",
            sourceTitle = "پروژه قبلی",
            summaryText = "تصمیم قطعی: استفاده از Kotlin",
            generatedAtMillis = 10L,
            sourceUpdatedAtMillis = 9L,
            sourceMessageCount = 8,
            summarizerVersion = "extractive-v1"
        )
        val summaryRepository = object : ConversationSummaryRepository {
            override suspend fun getLatestSummary(sourceConversationId: String): ConversationSummary? = null
            override suspend fun getSummary(summaryId: String): ConversationSummary? = null
            override suspend fun saveSummary(summary: ConversationSummary) = Unit
            override suspend fun attachSummary(targetConversationId: String, summaryId: String) = Unit
            override suspend fun getAttachedSummaries(targetConversationId: String) = listOf(attached)
        }
        var captured: AssistantInput? = null
        val engine = object : AssistantEngine {
            override suspend fun process(input: AssistantInput): AssistantResult {
                captured = input
                return AssistantResult("ok")
            }
        }

        ProcessAssistantMessage(
            engine,
            FakeConversationRepository(emptyList()),
            FakeUserMemoryRepository(emptyList(), emptyList()),
            summaryRepository
        )(AssistantInput(text = "ادامه بده", conversationId = "target-1"))

        assertEquals(
            listOf("summary-1"),
            requireNotNull(captured).attachedConversationSummaries.map { it.id }
        )
    }

    @Test
    fun baleRequestReceivesOnlyInsightsFromSelectedChats() = runBlocking {
        val selected = BaleChatSummary(
            id = "selected-chat",
            title = "گفتگوی کاری",
            isSelected = true,
            lastMessageTimestampMillis = 100L,
            lastSuccessfulSyncAtMillis = 100L
        )
        val unselected = BaleChatSummary(
            id = "unselected-chat",
            title = "گفتگوی خصوصی",
            isSelected = false,
            lastMessageTimestampMillis = 100L,
            lastSuccessfulSyncAtMillis = 100L
        )
        val baleRepository = object : BaleSyncRepository {
            override fun observeChats(): Flow<List<BaleChatSummary>> = flowOf(listOf(selected, unselected))
            override suspend fun saveDiscoveredChats(candidates: List<BaleChatCandidate>) = Unit
            override suspend fun toggleChatSelection(candidate: BaleChatCandidate): Boolean = false
            override suspend fun setChatSelected(chatId: String, selected: Boolean) = Unit
            override suspend fun syncVisibleMessages(chatId: String, messages: List<BaleVisibleMessage>) = BaleSyncResult(0, 0, 0)
            override suspend fun loadStoredMessages(chatId: String, limit: Int): List<BaleStoredMessage> = emptyList()
            override suspend fun loadUnanalyzedMessages(chatId: String, limit: Int): List<BaleStoredMessage> = emptyList()
            override suspend fun loadInsights(chatId: String, limit: Int): List<BaleStoredInsight> {
                assertEquals("selected-chat", chatId)
                return listOf(
                    BaleStoredInsight(
                        id = "insight-1",
                        chatId = chatId,
                        type = BaleInsightType.COMMITMENT,
                        payloadJson = "{\"title\":\"ارسال فایل فردا\"}",
                        createdAtMillis = 200L,
                        expiresAtMillis = null
                    )
                )
            }
            override suspend fun purgeExpiredInsights(nowMillis: Long): Int = 0
            override suspend fun applyAnalysisBatch(batch: BaleAnalysisBatch): Int = 0
            override suspend fun deleteChat(chatId: String) = Unit
            override suspend fun deleteAllChats() = Unit
        }
        var captured: AssistantInput? = null
        val engine = object : AssistantEngine {
            override suspend fun process(input: AssistantInput): AssistantResult {
                captured = input
                return AssistantResult("ok")
            }
        }

        ProcessAssistantMessage(
            engine,
            FakeConversationRepository(emptyList()),
            FakeUserMemoryRepository(emptyList(), emptyList()),
            baleSyncRepository = baleRepository
        )(AssistantInput(text = "پیام‌های بله رو خلاصه کن"))

        val result = requireNotNull(captured)
        assertTrue(result.baleContextRequested)
        assertEquals(1, result.selectedBaleChatCount)
        assertEquals(listOf("گفتگوی کاری"), result.baleInsights.map { it.chatTitle })
        assertEquals("COMMITMENT", result.baleInsights.single().type)
        assertTrue(result.baleInsights.single().payloadJson.contains("ارسال فایل فردا"))
    }

    private class FakeConversationRepository(
        private val messages: List<ChatMessage>
    ) : ConversationRepository {
        override fun observeConversations(): Flow<List<Conversation>> = flowOf(emptyList())
        override fun observeConversations(limit: Int): Flow<List<Conversation>> = flowOf(emptyList())
        override suspend fun loadConversationPage(offset: Int, limit: Int): List<Conversation> = emptyList()
        override suspend fun getConversation(id: String): Conversation? = null
        override suspend fun getLatestConversation(idPrefix: String?): Conversation? = null
        override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> = flowOf(messages)
        override fun observeRecentMessages(conversationId: String, limit: Int): Flow<List<ChatMessage>> = flowOf(messages.takeLast(limit))
        override suspend fun getMessagesForSummary(conversationId: String, limit: Int): List<ChatMessage> = messages.takeLast(limit)
        override suspend fun getMessageCount(conversationId: String): Int = messages.size
        override suspend fun loadOlderMessages(conversationId: String, offset: Int, limit: Int): List<ChatMessage> =
            messages.dropLast(offset).takeLast(limit)
        override suspend fun saveConversation(conversation: Conversation) = Unit
        override suspend fun saveMessage(message: ChatMessage) = Unit
        override suspend fun setPinned(id: String, pinned: Boolean, pinnedAtMillis: Long?) = Unit
        override suspend fun deleteConversation(id: String) = Unit
        override suspend fun deleteAllConversations() = Unit
    }

    private class FakeUserMemoryRepository(
        private val preferences: List<UserPreference>,
        private val facts: List<MemoryFact>
    ) : UserMemoryRepository {
        override fun observePreferences(): Flow<List<UserPreference>> = flowOf(preferences)
        override fun observeFacts(): Flow<List<MemoryFact>> = flowOf(facts)
        override suspend fun savePreference(preference: UserPreference) = Unit
        override suspend fun saveFact(fact: MemoryFact) = Unit
        override suspend fun setFactEnabled(id: String, enabled: Boolean) = Unit
        override suspend fun setPreferenceEnabled(key: String, enabled: Boolean) = Unit
        override suspend fun deleteFact(id: String) = Unit
        override suspend fun deletePreference(key: String) = Unit
        override suspend fun clearAll() = Unit
    }
}
