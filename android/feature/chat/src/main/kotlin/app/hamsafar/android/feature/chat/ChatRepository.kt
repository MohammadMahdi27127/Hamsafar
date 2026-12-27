package app.hamsafar.android.feature.chat

import app.hamsafar.android.core.network.ChatCompletionOutcome
import app.hamsafar.android.core.network.ChatCompletionProvider
import app.hamsafar.android.core.network.ChatCompletionRequest
import app.hamsafar.android.core.network.ChatDiagnostics
import app.hamsafar.android.core.network.ChatProviderError
import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRole
import app.hamsafar.android.core.network.ChatStreamEvent
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow

/**
 * Chat-feature repository over the provider-neutral
 * [ChatCompletionProvider]. Maps UI messages to provider inputs and
 * applies the chat streaming policy: prefer streaming, and fall
 * back to one non-streaming completion only when streaming failed
 * before any delta was received (never after auth/config rejections
 * such as 401/403/not-configured). Once partial text exists, a stream
 * failure is surfaced instead of silently restarting (no duplicates,
 * no fabricated success).
 */
class ChatRepository(
    private val provider: ChatCompletionProvider,
) {

    sealed interface Event {
        data class Delta(val text: String) : Event
        data object Done : Event
        data class Failed(val safeMessage: String, val retryable: Boolean) : Event
    }

    fun streamConversation(
        messages: List<ChatProviderMessage>,
        conversationId: String? = null,
        clientMessageId: String? = null,
    ): Flow<Event> = flow {
        if (messages.none { it.role == ChatRole.USER }) {
            ChatDiagnostics.w("streamConversation rejected: no user message in history")
            emit(Event.Failed("No user message to send.", retryable = false))
            return@flow
        }
        val request = ChatCompletionRequest(
            messages = messages,
            conversationId = conversationId,
            clientMessageId = clientMessageId ?: UUID.randomUUID().toString(),
        )
        ChatDiagnostics.d(
            "streamConversation start: provider=${provider::class.simpleName} " +
                "messages=${messages.size} conversationId=${conversationId ?: "new"}"
        )
        var sawDelta = false
        provider.stream(request).collect { event ->
            when (event) {
                is ChatStreamEvent.Delta -> {
                    sawDelta = true
                    emit(Event.Delta(event.text))
                }
                ChatStreamEvent.Done -> {
                    ChatDiagnostics.d("streamConversation done")
                    emit(Event.Done)
                }
                is ChatStreamEvent.Failed -> {
                    val error = event.error
                    ChatDiagnostics.w(
                        "streamConversation failed event: code=${error.code} " +
                            "retryable=${error.retryable} sawDelta=$sawDelta"
                    )
                    // Fall back to one non-streaming call only when nothing
                    // streamed yet. Never re-issue a request after an
                    // auth/config rejection (401/403/not-configured): those
                    // are not retryable and must not be replayed.
                    val canFallback = !sawDelta &&
                        error != ChatProviderError.NotConfigured &&
                        error != ChatProviderError.Unauthorized &&
                        error != ChatProviderError.Forbidden
                    if (canFallback) {
                        when (val result = provider.complete(request)) {
                            is ChatCompletionOutcome.Success -> {
                                emit(Event.Delta(result.text))
                                emit(Event.Done)
                            }
                            is ChatCompletionOutcome.Failure -> {
                                emit(Event.Failed(result.error.safeMessage, result.error.retryable))
                            }
                        }
                    } else {
                        emit(Event.Failed(error.safeMessage, error.retryable))
                    }
                }
            }
        }
    }

    companion object {
        /** Chronological provider inputs; blank assistant placeholders excluded. */
        fun toProviderMessages(messages: List<ChatMessage>): List<ChatProviderMessage> =
            messages.mapNotNull { message ->
                when (message) {
                    is ChatMessage.User -> ChatProviderMessage(ChatRole.USER, message.text)
                    is ChatMessage.Assistant -> {
                        if (message.text.isBlank()) {
                            null
                        } else {
                            ChatProviderMessage(ChatRole.ASSISTANT, message.text)
                        }
                    }
                    is ChatMessage.System -> ChatProviderMessage(ChatRole.SYSTEM, message.text)
                }
            }
    }
}
