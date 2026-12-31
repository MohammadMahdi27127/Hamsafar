package app.hamsafar.android.core.network

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Provider-neutral chat completion boundary.
 *
 * Features depend only on this interface. The production implementation is
 * [BackendChatCompletionProvider], which routes through the authenticated
 * Hamsafar Central Agent API; Android never holds an AI provider key.
 */
interface ChatCompletionProvider {
    /** Latest server conversation id observed by this provider, when available. */
    val lastConversationId: String? get() = null

    suspend fun complete(request: ChatCompletionRequest): ChatCompletionOutcome

    fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent>
}

enum class ChatRole {
    SYSTEM,
    USER,
    ASSISTANT,
}

data class ChatProviderMessage(
    val role: ChatRole,
    val content: String,
)

data class ChatCompletionRequest(
    val messages: List<ChatProviderMessage>,
    val conversationId: String? = null,
    val clientMessageId: String? = null,
)

sealed interface ChatCompletionOutcome {
    data class Success(val text: String) : ChatCompletionOutcome
    data class Failure(val error: ChatProviderError) : ChatCompletionOutcome

    /**
     * The run is blocked on user action (confirmation/device/input). This
     * is **not** a failure: the run is still alive on the backend. The UI
     * should display a confirmation card; the user can approve or reject via
     * [BackendChatCompletionProvider.confirmInvocation] /
     * [BackendChatCompletionProvider.rejectInvocation].
     */
    data class WaitingForUser(
        val status: String,
        /** Backend invocation id required to confirm or reject. */
        val invocationId: String?,
        val runId: String,
        val conversationId: String,
        /** Confirmation id bound to the pending invocation, when supplied. */
        val confirmationId: String? = null,
        /** Input hash the client must echo to confirm/reject, when supplied. */
        val boundInputHash: String? = null,
        /** One-time confirmation token, when supplied. */
        val token: String? = null,
        /** Human-readable summary of the pending action, when supplied. */
        val summary: String? = null,
        /**
         * Lifecycle status of the confirmation itself
         * (`pending`/`expired`/`approved`/`rejected`/`cancelled`), when the
         * backend reports it. Null means the run is blocked but the
         * confirmation state is unknown.
         */
        val confirmationStatus: String? = null,
    ) : ChatCompletionOutcome
}

sealed interface ChatStreamEvent {
    data class Delta(val text: String) : ChatStreamEvent
    data object Done : ChatStreamEvent
    data class Failed(val error: ChatProviderError) : ChatStreamEvent

    /**
     * The run is blocked on user action. Distinct from [Failed] so callers
     * never fall back to a second request or treat it as a retryable error.
     */
    data class WaitingForUser(
        val status: String,
        val invocationId: String?,
        val runId: String,
        val conversationId: String,
        val confirmationId: String? = null,
        val boundInputHash: String? = null,
        val token: String? = null,
        val summary: String? = null,
        val confirmationStatus: String? = null,
    ) : ChatStreamEvent
}

/**
 * Safe provider errors. Messages/codes must never contain credentials,
 * headers, or raw provider payloads.
 */
sealed interface ChatProviderError {
    val code: String
    val safeMessage: String
    val retryable: Boolean

    data object NotConfigured : ChatProviderError {
        override val code: String = "ai_not_configured"
        override val safeMessage: String = "Chat is unavailable until sign-in and backend configuration are complete."
        override val retryable: Boolean = false
    }

    data object Unauthorized : ChatProviderError {
        override val code: String = "ai_unauthorized"
        override val safeMessage: String = "Your session is not authorized. Please sign in again."
        override val retryable: Boolean = false
    }

    data object Forbidden : ChatProviderError {
        override val code: String = "ai_forbidden"
        override val safeMessage: String = "You do not have access to this chat request."
        override val retryable: Boolean = false
    }

    data class RateLimited(val retryAfterMs: Long?) : ChatProviderError {
        override val code: String = "ai_rate_limited"
        override val safeMessage: String = "Hamsafar is rate limiting requests. Please retry later."
        override val retryable: Boolean = true
    }

    data class ServerError(val statusCode: Int) : ChatProviderError {
        override val code: String = "ai_server_error"
        override val safeMessage: String = "Hamsafar is temporarily unavailable (HTTP $statusCode)."
        override val retryable: Boolean = true
    }

    data class ClientError(val statusCode: Int) : ChatProviderError {
        override val code: String = "ai_client_error"
        override val safeMessage: String = "Hamsafar rejected the chat request (HTTP $statusCode)."
        override val retryable: Boolean = false
    }

    data object ConversationUnavailable : ChatProviderError {
        override val code: String = "ai_conversation_unavailable"
        override val safeMessage: String = "The previous conversation is no longer available. Start a new conversation."
        override val retryable: Boolean = false
    }

    data object EmptyResponse : ChatProviderError {
        override val code: String = "ai_empty_response"
        override val safeMessage: String = "The assistant returned an empty response."
        override val retryable: Boolean = false
    }

    data object MalformedResponse : ChatProviderError {
        override val code: String = "ai_malformed_response"
        override val safeMessage: String = "The assistant response could not be read."
        override val retryable: Boolean = false
    }

    data object ProviderStreamError : ChatProviderError {
        override val code: String = "ai_stream_error"
        override val safeMessage: String = "Hamsafar reported an error while streaming."
        override val retryable: Boolean = true
    }

    data object NetworkError : ChatProviderError {
        override val code: String = "ai_network_error"
        override val safeMessage: String = "Network request to Hamsafar failed."
        override val retryable: Boolean = true
    }

    data object InvalidRequest : ChatProviderError {
        override val code: String = "ai_invalid_request"
        override val safeMessage: String = "No user message to send."
        override val retryable: Boolean = false
    }

    data class RunFailed(val status: String) : ChatProviderError {
        override val code: String = "agent_run_failed"
        override val safeMessage: String = when (status) {
            "timed_out" -> "AI request took too long. Please retry."
            "cancelled" -> "AI request was cancelled."
            "needs_user_input" -> "AI needs more information before continuing."
            "awaiting_confirmation", "awaiting_device" ->
                "AI request needs additional confirmation or device action."
            "rejected" -> "AI request was rejected."
            "blocked" -> "AI request was blocked by policy."
            else -> "AI request could not be completed. Please retry."
        }
        override val retryable: Boolean = status == "failed" || status == "timed_out"
    }
}

/** Returned when no authenticated backend transport is configured. */
object UnavailableChatCompletionProvider : ChatCompletionProvider {
    override suspend fun complete(request: ChatCompletionRequest): ChatCompletionOutcome =
        ChatCompletionOutcome.Failure(ChatProviderError.NotConfigured)

    override fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent> =
        flowOf(ChatStreamEvent.Failed(ChatProviderError.NotConfigured))
}
