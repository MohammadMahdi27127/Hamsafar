package com.hamsafar.app.engine.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import com.hamsafar.app.domain.engine.ChatCompletionGateway
import com.hamsafar.app.domain.engine.ChatCompletionMessage
import com.hamsafar.app.domain.engine.GenerationEvent
import com.hamsafar.app.domain.model.AssistantInput
import com.hamsafar.app.domain.model.AssistantMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Test

class ArvanAssistantEngineTest {
    @Test
    fun directChatIgnoresTaskFieldsEvenIfModelReturnsThem() {
        val result = ArvanAssistantEngine.parseAssistantResult(
            """{"response_text":"سلام!","needs_clarification":false,"tasks":[{"title":"این نباید پیشنهاد شود","due_at":null}]}"""
        )

        assertTrue(result.proposals.isEmpty())
    }


    @Test
    fun plannerModeParsesOnlyValidatedTaskProposals() {
        val due = System.currentTimeMillis() + 60 * 60 * 1000L
        val result = ArvanAssistantEngine.parseAssistantResult(
            """{"response_text":"این برنامه پیشنهادی است.","needs_clarification":false,"proposals":[{"title":"جلسه تیم","due_at_millis":$due,"reminder_at_millis":${due - 600000L},"confidence":0.9}]}""",
            AssistantInput(text = "فردا جلسه دارم", assistantMode = AssistantMode.PLANNER)
        )
        assertEquals(1, result.proposals.size)
        assertEquals("جلسه تیم", result.proposals.single().title)
        assertEquals(due, requireNotNull(result.proposals.single().dueAtMillis))
    }

    @Test
    fun appKnowledgePromptIncludesTheActualProductModulesAndAccessLimits() {
        val prompt = ArvanAssistantEngine.ASSISTANT_SYSTEM_PROMPT
        assertTrue(prompt.contains("افزونه‌ها"))
        assertTrue(prompt.contains("bale_insights"))
        assertTrue(prompt.contains("اسکن"))
        assertTrue(prompt.contains("فقط اتصال بله"))
    }
    @Test
    fun streamTransportFailureAfterTextCompletesTheReceivedAnswer() = runBlocking {
        val gateway = StreamingFailureGateway()
        val events = ArvanAssistantEngine(gateway).stream(AssistantInput(text = "سلام")).toList()

        assertEquals(1, gateway.streamCalls)
        assertEquals(0, gateway.completeCalls)
        assertTrue(events.filterIsInstance<GenerationEvent.Token>().joinToString("") { it.value }.contains("پاسخ دریافت‌شده"))
        assertTrue(events.last() is GenerationEvent.Done)
    }

    @Test
    fun streamTransportFailureBeforeAnyTextRemainsAnError() = runBlocking {
        val gateway = EmptyStreamingFailureGateway()
        val events = ArvanAssistantEngine(gateway).stream(AssistantInput(text = "سلام")).toList()

        assertTrue(events.last() is GenerationEvent.Error)
    }

    @Test
    fun emptySseStreamFallsBackToJsonCompletion() = runBlocking {
        val gateway = JsonFallbackGateway()
        val events = ArvanAssistantEngine(gateway).stream(AssistantInput(text = "سلام")).toList()
        assertEquals(1, gateway.completeCalls)
        assertEquals("پاسخ جایگزین", events.filterIsInstance<GenerationEvent.Token>().joinToString("") { it.value })
        assertTrue(events.last() is GenerationEvent.Done)
    }

    private class JsonFallbackGateway : ChatCompletionGateway {
        var completeCalls = 0
        override suspend fun complete(messages: List<ChatCompletionMessage>, temperature: Double, maxTokens: Int): String {
            completeCalls++
            return "{\"response_text\":\"پاسخ جایگزین\",\"needs_clarification\":false}"
        }
        override fun stream(messages: List<ChatCompletionMessage>, temperature: Double, maxTokens: Int): Flow<String> = flow { }
    }

    private class StreamingFailureGateway : ChatCompletionGateway {
        var completeCalls = 0
        var streamCalls = 0

        override suspend fun complete(
            messages: List<ChatCompletionMessage>,
            temperature: Double,
            maxTokens: Int
        ): String {
            completeCalls++
            throw AssertionError("Non-streaming request is not expected")
        }

        override fun stream(
            messages: List<ChatCompletionMessage>,
            temperature: Double,
            maxTokens: Int
        ): Flow<String> = flow {
            streamCalls++
            emit("پاسخ دریافت‌شده")
            throw java.io.IOException("test stream closed after content")
        }
    }

    private class EmptyStreamingFailureGateway : ChatCompletionGateway {
        override suspend fun complete(
            messages: List<ChatCompletionMessage>,
            temperature: Double,
            maxTokens: Int
        ): String = throw java.io.IOException("JSON fallback also failed")

        override fun stream(
            messages: List<ChatCompletionMessage>,
            temperature: Double,
            maxTokens: Int
        ): Flow<String> = flow { throw java.io.IOException("test stream failed before content") }
    }

}
