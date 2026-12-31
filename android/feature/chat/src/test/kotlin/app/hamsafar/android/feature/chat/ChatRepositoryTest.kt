package app.hamsafar.android.feature.chat

import app.hamsafar.android.core.network.ChatCompletionOutcome
import app.hamsafar.android.core.network.ChatCompletionProvider
import app.hamsafar.android.core.network.ChatCompletionRequest
import app.hamsafar.android.core.network.ChatProviderError
import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRole
import app.hamsafar.android.core.network.ChatStreamEvent
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRepositoryTest {

    private class FakeProvider(
        private val streamFactory: (ChatCompletionRequest) -> Flow<ChatStreamEvent>,
        private val completeFactory: (ChatCompletionRequest) -> ChatCompletionOutcome =
            { ChatCompletionOutcome.Failure(ChatProviderError.NotConfigured) },
    ) : ChatCompletionProvider {
        var completeCalls = 0
            private set

        override suspend fun complete(request: ChatCompletionRequest): ChatCompletionOutcome {
            completeCalls += 1
            return completeFactory(request)
        }

        override fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent> =
            streamFactory(request)
    }

    private val userMessages = listOf(ChatProviderMessage(ChatRole.USER, "hi"))

    @Test
    fun `stream success emits deltas then done`() = runBlocking {
        val provider = FakeProvider(
            streamFactory = {
                flowOf(ChatStreamEvent.Delta("سلام"), ChatStreamEvent.Done)
            },
        )
        val events = ChatRepository(provider).streamConversation(userMessages).toList()
        assertEquals(
            listOf(ChatRepository.Event.Delta("سلام"), ChatRepository.Event.Done),
            events,
        )
        assertEquals(0, provider.completeCalls)
    }

    @Test
    fun `falls back to non-streaming when stream fails before any delta`() = runBlocking {
        val provider = FakeProvider(
            streamFactory = { flowOf(ChatStreamEvent.Failed(ChatProviderError.NetworkError)) },
            completeFactory = { ChatCompletionOutcome.Success("fallback") },
        )
        val events = ChatRepository(provider).streamConversation(userMessages).toList()
        assertEquals(
            listOf(ChatRepository.Event.Delta("fallback"), ChatRepository.Event.Done),
            events,
        )
        assertEquals(1, provider.completeCalls)
    }

    @Test
    fun `not-configured failure is surfaced without fallback`() = runBlocking {
        val provider = FakeProvider(
            streamFactory = { flowOf(ChatStreamEvent.Failed(ChatProviderError.NotConfigured)) },
            completeFactory = { ChatCompletionOutcome.Success("should not be used") },
        )
        val events = ChatRepository(provider).streamConversation(userMessages).toList()
        assertEquals(
            listOf(
                ChatRepository.Event.Failed(
                    ChatProviderError.NotConfigured.safeMessage,
                    retryable = false,
                    code = ChatProviderError.NotConfigured.code,
                ),
            ),
            events,
        )
        assertEquals(0, provider.completeCalls)
    }

    @Test
    fun `unauthorized stream failure is not retried via fallback`() = runBlocking {
        val provider = FakeProvider(
            streamFactory = { flowOf(ChatStreamEvent.Failed(ChatProviderError.Unauthorized)) },
            completeFactory = { ChatCompletionOutcome.Success("should not be used") },
        )
        val events = ChatRepository(provider).streamConversation(userMessages).toList()
        assertEquals(
            listOf(
                ChatRepository.Event.Failed(
                    ChatProviderError.Unauthorized.safeMessage,
                    retryable = false,
                    code = ChatProviderError.Unauthorized.code,
                ),
            ),
            events,
        )
        assertEquals(0, provider.completeCalls)
    }

    @Test
    fun `malformed stream (non-sse endpoint) falls back to non-streaming`() = runBlocking {
        val provider = FakeProvider(
            streamFactory = { flowOf(ChatStreamEvent.Failed(ChatProviderError.MalformedResponse)) },
            completeFactory = { ChatCompletionOutcome.Success("fallback") },
        )
        val events = ChatRepository(provider).streamConversation(userMessages).toList()
        assertEquals(
            listOf(ChatRepository.Event.Delta("fallback"), ChatRepository.Event.Done),
            events,
        )
        assertEquals(1, provider.completeCalls)
    }

    @Test
    fun `no fallback after partial streamed text`() = runBlocking {
        val provider = FakeProvider(
            streamFactory = {
                flow {
                    emit(ChatStreamEvent.Delta("partial"))
                    emit(ChatStreamEvent.Failed(ChatProviderError.NetworkError))
                }
            },
            completeFactory = { ChatCompletionOutcome.Success("should not be used") },
        )
        val events = ChatRepository(provider).streamConversation(userMessages).toList()
        assertEquals(
            listOf(
                ChatRepository.Event.Delta("partial"),
                ChatRepository.Event.Failed(
                    ChatProviderError.NetworkError.safeMessage,
                    retryable = true,
                    code = ChatProviderError.NetworkError.code,
                ),
            ),
            events,
        )
        assertEquals(0, provider.completeCalls)
    }

    @Test
    fun `request without a user message is rejected`() = runBlocking {
        val provider = FakeProvider(streamFactory = { flowOf(ChatStreamEvent.Done) })
        val events = ChatRepository(provider)
            .streamConversation(listOf(ChatProviderMessage(ChatRole.SYSTEM, "sys")))
            .toList()
        assertEquals(1, events.size)
        val failed = events.single() as ChatRepository.Event.Failed
        assertTrue(!failed.retryable)
    }

    @Test
    fun `cancelling collection stops further streamed deltas`() = runBlocking {
        val provider = FakeProvider(
            streamFactory = {
                flow {
                    emit(ChatStreamEvent.Delta("a"))
                    delay(10_000)
                    emit(ChatStreamEvent.Delta("b"))
                }
            },
        )
        val repository = ChatRepository(provider)
        val collected = mutableListOf<ChatRepository.Event>()
        val job = launch { repository.streamConversation(userMessages).collect { collected += it } }
        withTimeout(2_000) {
            while (collected.isEmpty()) delay(10)
        }
        job.cancelAndJoin()
        assertEquals(listOf(ChatRepository.Event.Delta("a")), collected)
    }

    @Test
    fun `streamConversation forwards a stable client message id`() = runBlocking {
        val seen = mutableListOf<String?>()
        val provider = FakeProvider(
            streamFactory = { request ->
                seen += request.clientMessageId
                flowOf(ChatStreamEvent.Done)
            },
        )
        val repository = ChatRepository(provider)
        repository.streamConversation(userMessages, "conv-1", "message-1").toList()
        repository.streamConversation(userMessages, "conv-1", "message-1").toList()
        assertEquals(listOf("message-1", "message-1"), seen)
    }

    @Test
    fun `streamConversation generates a client message id when none is supplied`() = runBlocking {
        val seen = mutableListOf<String?>()
        val provider = FakeProvider(
            streamFactory = { request ->
                seen += request.clientMessageId
                flowOf(ChatStreamEvent.Done)
            },
        )
        ChatRepository(provider).streamConversation(userMessages).toList()
        assertEquals(1, seen.size)
        assertTrue(!seen.single().isNullOrBlank())
    }

    @Test
    fun `toProviderMessages maps roles and drops blank assistant placeholders`() {
        val messages = listOf(
            ChatMessage.System("sys", 1L),
            ChatMessage.User("u1", "hello", 2L),
            ChatMessage.Assistant("a1", "", 3L, isStreaming = true),
            ChatMessage.Assistant("a2", "hi there", 4L),
            ChatMessage.User("u2", "bye", 5L),
        )
        val mapped = ChatRepository.toProviderMessages(messages)
        assertEquals(
            listOf(
                ChatProviderMessage(ChatRole.SYSTEM, "sys"),
                ChatProviderMessage(ChatRole.USER, "hello"),
                ChatProviderMessage(ChatRole.ASSISTANT, "hi there"),
                ChatProviderMessage(ChatRole.USER, "bye"),
            ),
            mapped,
        )
    }
}
