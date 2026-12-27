package app.hamsafar.android.feature.chat

import app.hamsafar.android.core.network.ChatCompletionOutcome
import app.hamsafar.android.core.network.ChatCompletionProvider
import app.hamsafar.android.core.network.ChatCompletionRequest
import app.hamsafar.android.core.network.ChatDiagnostics
import app.hamsafar.android.core.network.ChatProviderError
import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRecoveryResult
import app.hamsafar.android.core.network.ChatRole
import app.hamsafar.android.core.network.ChatStreamEvent
import app.hamsafar.android.core.network.ResumableChatCompletionProvider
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
 *
 * When the provider implements [ResumableChatCompletionProvider], this
 * repository also exposes recovery helpers for process-death restart and
 * confirmation lifecycle.
 */
class ChatRepository(
    private val provider: ChatCompletionProvider,
) {

    sealed interface Event {
        data class Delta(val text: String) : Event
        data object Done : Event
        data class Failed(val safeMessage: String, val retryable: Boolean) : Event

        /**
         * The backend run is blocked on user confirmation or a device action.
         * The UI should render a [PendingConfirmation] card; the run is still
         * alive and will not be automatically failed.
         */
        data class WaitingForUser(val confirmation: PendingConfirmation) : Event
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
                            is ChatCompletionOutcome.WaitingForUser -> {
                                emit(Event.WaitingForUser(result.toPendingConfirmation()))
                            }
                        }
                    } else {
                        // Check whether this RunFailed maps to a waiting-for-user
                        // state from the stream wrapper in BackendChatCompletionProvider.
                        // The stream() impl emits Failed for WaitingForUser; check if
                        // the provider has a pending run we can surface instead.
                        val pending = recoverPendingConfirmation(conversationId)
                        if (pending != null) {
                            emit(Event.WaitingForUser(pending))
                        } else {
                            emit(Event.Failed(error.safeMessage, error.retryable))
                        }
                    }
                }
            }
        }
    }

    /**
     * Attempt to recover an outstanding run after process death or reconnect.
     *
     * Returns the recovery result if the provider supports recovery and an
     * outstanding run exists for [conversationId]. Returns null otherwise.
     * The caller should use this during screen entry/resume to restore
     * in-progress and confirmation states.
     */
    suspend fun recoverOutstandingRun(conversationId: String): ChatRecoveryResult? {
        val resumable = provider as? ResumableChatCompletionProvider ?: return null
        if (resumable.pendingRun(conversationId) == null) return null
        return resumable.recoverPending(conversationId)
    }

    /**
     * Returns a [PendingConfirmation] if the provider has a run for
     * [conversationId] that is currently blocked on user action. Returns
     * null otherwise (run complete, running, or no store support).
     */
    suspend fun recoverPendingConfirmation(conversationId: String?): PendingConfirmation? {
        conversationId ?: return null
        val resumable = provider as? ResumableChatCompletionProvider ?: return null
        val ref = resumable.pendingRun(conversationId) ?: return null
        // Only surface as a pending confirmation when the last known status
        // indicates waiting. If the status is unknown, do a live check.
        return if (ref.lastKnownStatus != null &&
            app.hamsafar.android.core.network.AgentRunLifecycle.isWaitingForUser(ref.lastKnownStatus!!)
        ) {
            PendingConfirmation(
                runId = ref.runId,
                conversationId = ref.conversationId,
                invocationId = ref.pendingInvocationId,
                status = ref.lastKnownStatus!!,
            )
        } else {
            null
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

private fun ChatCompletionOutcome.WaitingForUser.toPendingConfirmation() = PendingConfirmation(
    runId = runId,
    conversationId = conversationId,
    invocationId = invocationId,
    status = status,
)
