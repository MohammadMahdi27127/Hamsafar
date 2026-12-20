package app.hamsafar.android.core.network

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Provider-neutral chat completion boundary.
 *
 * Temporary-development note (ADR: TEMPORARY_DIRECT_ARVAN_DECISION): apps
 * must depend on this interface, never on a concrete provider. The future
 * migration replaces the implementation with a Backend-hosted Central
 * Agent client without touching feature/UI code.
 */
interface ChatCompletionProvider {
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
}

sealed interface ChatStreamEvent {
    data class Delta(val text: String) : ChatStreamEvent
    data object Done : ChatStreamEvent
    data class Failed(val error: ChatProviderError) : ChatStreamEvent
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
        override val safeMessage: String = "AI chat is not configured in this build."
        override val retryable: Boolean = false
    }

    data object Unauthorized : ChatProviderError {
        override val code: String = "ai_unauthorized"
        override val safeMessage: String = "AI provider rejected the configured credentials."
        override val retryable: Boolean = false
    }

    data object Forbidden : ChatProviderError {
        override val code: String = "ai_forbidden"
        override val safeMessage: String = "AI provider denied access for this configuration."
        override val retryable: Boolean = false
    }

    data class RateLimited(val retryAfterMs: Long?) : ChatProviderError {
        override val code: String = "ai_rate_limited"
        override val safeMessage: String = "AI provider is rate limiting requests. Please retry later."
        override val retryable: Boolean = true
    }

    data class ServerError(val statusCode: Int) : ChatProviderError {
        override val code: String = "ai_server_error"
        override val safeMessage: String = "AI service is temporarily unavailable (HTTP $statusCode)."
        override val retryable: Boolean = true
    }

    data class ClientError(val statusCode: Int) : ChatProviderError {
        override val code: String = "ai_client_error"
        override val safeMessage: String = "AI request was rejected (HTTP $statusCode)."
        override val retryable: Boolean = false
    }

    data object EmptyResponse : ChatProviderError {
        override val code: String = "ai_empty_response"
        override val safeMessage: String = "AI provider returned an empty response."
        override val retryable: Boolean = false
    }

    data object MalformedResponse : ChatProviderError {
        override val code: String = "ai_malformed_response"
        override val safeMessage: String = "AI provider returned a response that could not be read."
        override val retryable: Boolean = false
    }

    data object ProviderStreamError : ChatProviderError {
        override val code: String = "ai_stream_error"
        override val safeMessage: String = "AI provider reported an error while streaming."
        override val retryable: Boolean = true
    }

    data object NetworkError : ChatProviderError {
        override val code: String = "ai_network_error"
        override val safeMessage: String = "Network request to the AI provider failed."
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

/** Returned when no direct provider is configured (release/unconfigured builds). */
object UnavailableChatCompletionProvider : ChatCompletionProvider {
    override suspend fun complete(request: ChatCompletionRequest): ChatCompletionOutcome =
        ChatCompletionOutcome.Failure(ChatProviderError.NotConfigured)

    override fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent> =
        flowOf(ChatStreamEvent.Failed(ChatProviderError.NotConfigured))
}
