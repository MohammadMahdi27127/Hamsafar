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
import app.hamsafar.android.core.network.ConfirmationDecisionResult
import app.hamsafar.android.core.network.ConfirmationHandler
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
 * such as 401/403/not-configured, and never for a waiting-for-user run).
 * Once partial text exists, a stream failure is surfaced instead of
 * silently restarting (no duplicates, no fabricated success).
 *
 * When the provider implements [ResumableChatCompletionProvider] this
 * repository also exposes recovery helpers for process-death restart, and
 * when it implements [ConfirmationHandler] it exposes approve/reject for a
 * pending confirmation.
 */
class ChatRepository(
    private val provider: ChatCompletionProvider,
) {
    @Volatile
    var lastConversationId: String? = null
        private set

    sealed interface Event {
        data class Delta(val text: String) : Event
        data object Done : Event
        data class Failed(val safeMessage: String, val retryable: Boolean, val code: String? = null) : Event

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
            emit(Event.Failed("No user message to send.", retryable = false, code = ChatProviderError.InvalidRequest.code))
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
                is ChatStreamEvent.WaitingForUser -> {
                    // The run is alive and blocked on the user. Surface the
                    // confirmation card directly — never fall back to a second
                    // request and never surface it as a retryable failure.
                    emit(Event.WaitingForUser(event.toPendingConfirmation()))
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
                    // are not retryable and must not be replayed. The retry
                    // reuses the same clientMessageId, so the backend cannot
                    // create a second run.
                    val canFallback = !sawDelta &&
                        error != ChatProviderError.NotConfigured &&
                        error != ChatProviderError.Unauthorized &&
                        error != ChatProviderError.Forbidden &&
                        error != ChatProviderError.ConversationUnavailable
                    if (canFallback) {
                        when (val result = provider.complete(request)) {
                            is ChatCompletionOutcome.Success -> {
                                emit(Event.Delta(result.text))
                                emit(Event.Done)
                            }
                            is ChatCompletionOutcome.Failure -> {
                                emit(Event.Failed(result.error.safeMessage, result.error.retryable, result.error.code))
                            }
                            is ChatCompletionOutcome.WaitingForUser -> {
                                emit(Event.WaitingForUser(result.toPendingConfirmation()))
                            }
                        }
                    } else {
                        emit(Event.Failed(error.safeMessage, error.retryable, error.code))
                    }
                }
            }
        }
        provider.lastConversationId?.let { lastConversationId = it }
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
        val result = resumable.recoverPending(conversationId)
        // A pre-POST recovery starts with a synthetic durable key, then the
        // backend returns the real conversation id. Keep it available to the
        // voice gateway without changing the existing recovery result shape.
        provider.lastConversationId?.let { lastConversationId = it }
        return result
    }

    /** Durable run keys available after process recreation, including pre-POST refs. */
    suspend fun outstandingRunConversationIds(): List<String> =
        (provider as? ResumableChatCompletionProvider)?.outstandingRunConversationIds().orEmpty()

    /** Request cancellation of the active Central Agent run without replaying it. */
    suspend fun cancelActiveRun(conversationId: String? = null): Boolean {
        val resumable = provider as? ResumableChatCompletionProvider ?: return false
        return if (conversationId.isNullOrBlank()) {
            resumable.cancelActiveRun()
        } else {
            resumable.cancelRun(conversationId)
        }
    }

    /**
     * Submit an approve/reject decision for [confirmation] against the correct
     * backend invocation. Returns false (without sending) when the provider
     * does not support confirmations or the required fields are absent.
     */
    /**
     * Submit an approve/reject decision with a typed outcome so callers can
     * differentiate an expired/stale confirmation (reconcile) from a
     * network/server failure (retry). The local [PendingConfirmation] must
     * stay bound to the exact backend invocation/hash; nothing is approved
     * client-side.
     */
    suspend fun submitConfirmation(
        confirmation: PendingConfirmation,
        approve: Boolean,
    ): ConfirmationDecisionResult {
        val handler = provider as? ConfirmationHandler ?: return ConfirmationDecisionResult.NOT_DELIVERED
        // Locally known-unusable confirmation (expired/non-pending): do not
        // submit a dead token; reconcile with the authoritative backend.
        if (!confirmation.canResolve) return ConfirmationDecisionResult.CONFLICT
        val invocationId = confirmation.invocationId ?: return ConfirmationDecisionResult.NOT_DELIVERED
        val confirmationId = confirmation.confirmationId ?: return ConfirmationDecisionResult.NOT_DELIVERED
        val inputHash = confirmation.boundInputHash ?: return ConfirmationDecisionResult.NOT_DELIVERED
        return handler.submitDecision(
            approve, invocationId, confirmationId, inputHash, confirmation.token,
        )
    }

    /** Legacy boolean view retained for existing chat UI callers. */
    suspend fun resolveConfirmation(confirmation: PendingConfirmation, approve: Boolean): Boolean =
        submitConfirmation(confirmation, approve) == ConfirmationDecisionResult.ACCEPTED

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
    confirmationId = confirmationId,
    boundInputHash = boundInputHash,
    token = token,
    summary = summary,
    confirmationStatus = confirmationStatus,
)

private fun ChatStreamEvent.WaitingForUser.toPendingConfirmation() = PendingConfirmation(
    runId = runId,
    conversationId = conversationId,
    invocationId = invocationId,
    status = status,
    confirmationId = confirmationId,
    boundInputHash = boundInputHash,
    token = token,
    summary = summary,
    confirmationStatus = confirmationStatus,
)
