package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONObject

/**
 * Provider-neutral chat implementation backed by the Hamsafar Central Agent
 * API. The Android app never calls an AI provider directly: it starts an
 * authenticated agent run, polls its snapshot until the run settles, and
 * reads the completed assistant message from the conversation history.
 */
class BackendChatCompletionProvider(
    private val transport: HamsafarApiTransport,
    private val pollIntervalMs: Long = 250L,
    private val maxPolls: Int = 240,
    private val maxTransientFailures: Int = 3,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) : ChatCompletionProvider {

    override suspend fun complete(request: ChatCompletionRequest): ChatCompletionOutcome {
        val userText = request.messages
            .lastOrNull { it.role == ChatRole.USER }
            ?.content
            ?.takeIf { it.isNotBlank() }
            ?: return ChatCompletionOutcome.Failure(ChatProviderError.InvalidRequest)

        val clientMessageId = request.clientMessageId ?: UUID.randomUUID().toString()
        val payload = JSONObject()
            .put("message", JSONObject().put("type", "text").put("text", userText))
            .put("client_message_id", clientMessageId)
        request.conversationId?.takeIf { it.isNotBlank() }?.let {
            payload.put("conversation_id", it)
        }
        ChatDiagnostics.d(
            "complete start: POST /api/v1/agent/runs conversationId=${request.conversationId ?: "new"}"
        )

        val created = when (val result = transport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/agent/runs",
                headers = JSON_HEADERS + ("Idempotency-Key" to clientMessageId),
                bodyJson = payload.toString(),
            ),
        )) {
            is AppResult.Failure -> {
                ChatDiagnostics.w(
                    "run create transport failure: code=${result.error.code} retryable=${result.error.retryable}"
                )
                return failure(mapTransportFailure(result.error))
            }
            is AppResult.Success -> result.value
        }
        ChatDiagnostics.d("run create response: status=${created.statusCode}")
        if (created.statusCode !in 200..299) {
            ChatDiagnostics.w("run create rejected: status=${created.statusCode}")
            return failure(mapHttpError(created.statusCode))
        }
        val accepted = parseObject(created.bodyJson)
            ?: return failure(ChatProviderError.MalformedResponse)
        val runId = accepted.optString("run_id")
            .ifBlank { accepted.optString("id") }
            .takeIf { it.isNotBlank() }
            ?: return failure(ChatProviderError.MalformedResponse)
        val conversationId = accepted.optString("conversation_id")
            .ifBlank { request.conversationId.orEmpty() }
            .takeIf { it.isNotBlank() }
            ?: return failure(ChatProviderError.MalformedResponse)
        val userMessageId = accepted.optString("user_message_id").takeIf { it.isNotBlank() }

        var transientFailures = 0
        repeat(maxPolls.coerceAtLeast(1)) {
            val runResult = transport.execute(
                ApiRequest(method = "GET", path = "/api/v1/agent/runs/$runId"),
            )
            val response = when (runResult) {
                is AppResult.Failure -> {
                    if (!runResult.error.retryable) {
                        return failure(mapTransportFailure(runResult.error))
                    }
                    transientFailures += 1
                    if (transientFailures >= maxTransientFailures) {
                        return failure(mapTransportFailure(runResult.error))
                    }
                    sleeper(pollIntervalMs)
                    return@repeat
                }
                is AppResult.Success -> runResult.value
            }
            if (response.statusCode !in 200..299) {
                val error = mapHttpError(response.statusCode)
                if (error.retryable) {
                    transientFailures += 1
                    if (transientFailures >= maxTransientFailures) return failure(error)
                    sleeper(pollIntervalMs)
                    return@repeat
                }
                return failure(error)
            }
            transientFailures = 0
            val status = parseObject(response.bodyJson)
                ?.optString("status")
                ?.takeIf { it.isNotBlank() }
                ?: return failure(ChatProviderError.MalformedResponse)
            when (status) {
                "completed" -> return fetchAssistantReply(conversationId, userMessageId)
                "failed", "cancelled", "timed_out", "rejected", "blocked",
                "needs_user_input", "awaiting_confirmation", "awaiting_device" ->
                    return failure(ChatProviderError.RunFailed(status))
            }
            sleeper(pollIntervalMs)
        }
        return failure(ChatProviderError.RunFailed("timed_out"))
    }

    override fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent> = flow {
        when (val outcome = complete(request)) {
            is ChatCompletionOutcome.Success -> {
                emit(ChatStreamEvent.Delta(outcome.text))
                emit(ChatStreamEvent.Done)
            }
            is ChatCompletionOutcome.Failure -> emit(ChatStreamEvent.Failed(outcome.error))
        }
    }

    private suspend fun fetchAssistantReply(
        conversationId: String,
        userMessageId: String?,
    ): ChatCompletionOutcome {
        val result = transport.execute(
            ApiRequest(
                method = "GET",
                path = "/api/v1/conversations/$conversationId/messages?limit=100",
            ),
        )
        val response = when (result) {
            is AppResult.Failure -> return failure(mapTransportFailure(result.error))
            is AppResult.Success -> result.value
        }
        if (response.statusCode !in 200..299) {
            return failure(mapHttpError(response.statusCode))
        }
        val root = parseObject(response.bodyJson)
            ?: return failure(ChatProviderError.MalformedResponse)
        val items = root.optJSONArray("items")
            ?: return failure(ChatProviderError.MalformedResponse)
        val triggerIndex = if (userMessageId == null) {
            -1
        } else {
            (0 until items.length()).firstOrNull { index ->
                items.optJSONObject(index)?.optString("id") == userMessageId
            } ?: -1
        }
        if (triggerIndex >= 0) {
            for (index in triggerIndex + 1 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                if (item.optString("role") != "assistant") continue
                val content = item.optString("content")
                if (content.isNotBlank()) {
                    return ChatCompletionOutcome.Success(content)
                }
            }
            return failure(ChatProviderError.EmptyResponse)
        }
        for (index in items.length() - 1 downTo 0) {
            val item = items.optJSONObject(index) ?: continue
            if (item.optString("role") != "assistant") continue
            val content = item.optString("content")
            if (content.isNotBlank()) {
                return ChatCompletionOutcome.Success(content)
            }
        }
        return failure(ChatProviderError.EmptyResponse)
    }

    private fun parseObject(raw: String?): JSONObject? = try {
        if (raw.isNullOrBlank()) null else JSONObject(raw)
    } catch (e: Exception) {
        null
    }

    private fun failure(error: ChatProviderError): ChatCompletionOutcome =
        ChatCompletionOutcome.Failure(error)

    private fun mapTransportFailure(error: AppError): ChatProviderError = when (error.code) {
        "UNAUTHENTICATED" -> ChatProviderError.Unauthorized
        "FORBIDDEN" -> ChatProviderError.Forbidden
        else -> ChatProviderError.NetworkError
    }

    private fun mapHttpError(statusCode: Int): ChatProviderError = when (statusCode) {
        401 -> ChatProviderError.Unauthorized
        403 -> ChatProviderError.Forbidden
        429 -> ChatProviderError.RateLimited(null)
        in 500..599 -> ChatProviderError.ServerError(statusCode)
        else -> ChatProviderError.ClientError(statusCode)
    }

    private companion object {
        val JSON_HEADERS = mapOf("Content-Type" to "application/json")
    }
}
