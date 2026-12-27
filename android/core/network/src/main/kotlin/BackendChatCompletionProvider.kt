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
 *
 * **Process-death recovery:** when [runStore] is supplied (non-null) every
 * accepted run is persisted as an [AgentRunRef] before polling begins. If
 * the process is killed mid-poll, [recoverPending] reads the stored ref and
 * reconciles with the backend. A restart never creates a duplicate run
 * because the same `clientMessageId` is used as the idempotency key.
 *
 * **Waiting-for-user states:** `awaiting_confirmation`, `awaiting_device`,
 * and `needs_user_input` are **not** terminal failures. The run is preserved
 * in [runStore] with the pending invocation id so the UI can render a
 * confirmation card and the user can approve or reject via
 * [confirmInvocation] / [rejectInvocation].
 */
class BackendChatCompletionProvider(
    private val transport: HamsafarApiTransport,
    private val runStore: AgentRunStore? = null,
    private val pollIntervalMs: Long = 250L,
    private val maxPolls: Int = 240,
    private val maxTransientFailures: Int = 3,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) : ResumableChatCompletionProvider {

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

        // Persist the run ref before polling so process death can't lose it.
        val ref = AgentRunRef(
            runId = runId,
            conversationId = conversationId,
            clientMessageId = clientMessageId,
            userMessageId = userMessageId,
            lastKnownStatus = accepted.optString("status").takeIf { it.isNotBlank() },
        )
        runStore?.save(ref)

        return pollUntilSettled(ref)
    }

    override fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent> = flow {
        when (val outcome = complete(request)) {
            is ChatCompletionOutcome.Success -> {
                emit(ChatStreamEvent.Delta(outcome.text))
                emit(ChatStreamEvent.Done)
            }
            is ChatCompletionOutcome.Failure -> emit(ChatStreamEvent.Failed(outcome.error))
            is ChatCompletionOutcome.WaitingForUser -> {
                // Surface waiting-for-user as a stream failure so the UI can
                // render a confirmation card; the run is NOT lost (ref is in store).
                emit(ChatStreamEvent.Failed(ChatProviderError.RunFailed(outcome.status)))
            }
        }
    }

    // ── ResumableChatCompletionProvider ──────────────────────────────────────

    override suspend fun pendingRun(conversationId: String): AgentRunRef? =
        runStore?.load(conversationId)

    override suspend fun recoverPending(conversationId: String): ChatRecoveryResult {
        val ref = runStore?.load(conversationId) ?: return ChatRecoveryResult.None
        val runResult = transport.execute(
            ApiRequest(method = "GET", path = "/api/v1/agent/runs/${ref.runId}"),
        )
        val response = when (runResult) {
            is AppResult.Failure -> {
                ChatDiagnostics.w("recoverPending transport failure: conversationId=$conversationId runId=${ref.runId}")
                return ChatRecoveryResult.Unreachable(mapTransportFailure(runResult.error))
            }
            is AppResult.Success -> runResult.value
        }
        if (response.statusCode == 404) {
            // Run no longer exists on the server; clear the stale ref.
            runStore?.clear(conversationId, ref.runId)
            return ChatRecoveryResult.None
        }
        if (response.statusCode !in 200..299) {
            return ChatRecoveryResult.Unreachable(mapHttpError(response.statusCode))
        }
        val body = parseObject(response.bodyJson)
            ?: return ChatRecoveryResult.Unreachable(ChatProviderError.MalformedResponse)
        val status = body.optString("status").takeIf { it.isNotBlank() }
        val phase = AgentRunLifecycle.phaseFor(status)

        return when (phase) {
            AgentRunPhase.COMPLETED -> {
                val updated = ref.copy(lastKnownStatus = status)
                runStore?.save(updated)
                when (val reply = fetchAssistantReply(ref.conversationId, ref.userMessageId)) {
                    is ChatCompletionOutcome.Success -> {
                        runStore?.clear(conversationId, ref.runId)
                        ChatRecoveryResult.Completed(reply.text)
                    }
                    is ChatCompletionOutcome.Failure ->
                        ChatRecoveryResult.Failed(reply.error)
                    is ChatCompletionOutcome.WaitingForUser ->
                        // Should not happen on a completed run; treat as error.
                        ChatRecoveryResult.Failed(ChatProviderError.MalformedResponse)
                }
            }
            AgentRunPhase.WAITING_USER_ACTION -> {
                val invocationId = body.optString("invocation_id").takeIf { it.isNotBlank() }
                val updated = ref.copy(
                    lastKnownStatus = status,
                    pendingInvocationId = invocationId,
                )
                runStore?.save(updated)
                ChatRecoveryResult.WaitingForUser(phase, status ?: "awaiting_confirmation")
            }
            AgentRunPhase.FAILED, AgentRunPhase.CANCELLED -> {
                runStore?.clear(conversationId, ref.runId)
                ChatRecoveryResult.Failed(ChatProviderError.RunFailed(status ?: "failed"))
            }
            AgentRunPhase.RETRYABLE -> {
                // Keep the ref so the caller can decide to retry with the same
                // clientMessageId (idempotent re-submit).
                val updated = ref.copy(lastKnownStatus = status)
                runStore?.save(updated)
                ChatRecoveryResult.Failed(ChatProviderError.RunFailed(status ?: "failed"))
            }
            AgentRunPhase.QUEUED, AgentRunPhase.RUNNING -> {
                val updated = ref.copy(lastKnownStatus = status)
                runStore?.save(updated)
                ChatRecoveryResult.InProgress(phase, status ?: "queued")
            }
        }
    }

    // ── Confirmation / rejection / device results ─────────────────────────────

    /**
     * Approve a pending tool invocation.
     *
     * - [invocationId]: from the backend run snapshot or the stored [AgentRunRef.pendingInvocationId].
     * - [confirmationId]: from the backend confirmation payload.
     * - [inputHash]: from the backend confirmation payload (binds approval to exact tool call content).
     * - [token]: from the backend confirmation payload (may be null for older backend versions).
     *
     * On success the run resumes on the backend; the caller should poll
     * [recoverPending] or restart polling the run.
     * Returns `true` on HTTP 200/202; `false` on failure (caller may retry).
     */
    suspend fun confirmInvocation(
        invocationId: String,
        confirmationId: String,
        inputHash: String,
        token: String? = null,
    ): Boolean {
        val body = JSONObject()
            .put("confirmation_id", confirmationId)
            .put("input_hash", inputHash)
        if (token != null) body.put("token", token)
        val headers = JSON_HEADERS +
            (if (token != null) mapOf("X-Confirmation-Token" to token) else emptyMap())
        val result = transport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/agent/invocations/$invocationId/confirm",
                headers = headers,
                bodyJson = body.toString(),
            ),
        )
        return when (result) {
            is AppResult.Success -> result.value.statusCode in 200..299
            is AppResult.Failure -> false
        }
    }

    /**
     * Reject a pending tool invocation.
     *
     * Parameters mirror [confirmInvocation]. The run will transition to a
     * failed or cancelled state on the backend.
     */
    suspend fun rejectInvocation(
        invocationId: String,
        confirmationId: String,
        inputHash: String,
        token: String? = null,
    ): Boolean {
        val body = JSONObject()
            .put("confirmation_id", confirmationId)
            .put("input_hash", inputHash)
        if (token != null) body.put("token", token)
        val headers = JSON_HEADERS +
            (if (token != null) mapOf("X-Confirmation-Token" to token) else emptyMap())
        val result = transport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/agent/invocations/$invocationId/reject",
                headers = headers,
                bodyJson = body.toString(),
            ),
        )
        return when (result) {
            is AppResult.Success -> result.value.statusCode in 200..299
            is AppResult.Failure -> false
        }
    }

    /**
     * Submit the result of a device-executed tool back to the backend so
     * the run can proceed.
     *
     * - [deviceId]: the server-registered device id of this device.
     * - [invocationId]: from the backend confirmation or device-action payload.
     * - [status]: `"success"` or `"error"`.
     * - [output]: tool-result payload (optional).
     * - [errorCode] / [errorMessage]: only when [status] is `"error"`.
     */
    suspend fun submitDeviceResult(
        deviceId: String,
        invocationId: String,
        status: String,
        output: Map<String, Any>? = null,
        errorCode: String? = null,
        errorMessage: String? = null,
    ): Boolean {
        val body = JSONObject()
            .put("invocation_id", invocationId)
            .put("status", status)
        if (output != null) {
            val outputJson = JSONObject()
            output.forEach { (k, v) -> outputJson.put(k, v) }
            body.put("output", outputJson)
        }
        if (errorCode != null) body.put("error_code", errorCode)
        if (errorMessage != null) body.put("error_message", errorMessage)
        val result = transport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/agent/devices/$deviceId/results",
                headers = JSON_HEADERS,
                bodyJson = body.toString(),
            ),
        )
        return when (result) {
            is AppResult.Success -> result.value.statusCode in 200..299
            is AppResult.Failure -> false
        }
    }

    // ── Internals ──────────────────────────────────────────────────────────────

    /**
     * Poll `GET /api/v1/agent/runs/{runId}` until the run reaches a terminal
     * or waiting-for-user state, or the poll budget is exhausted.
     *
     * Waiting-for-user states ([AgentRunPhase.WAITING_USER_ACTION]) are
     * returned as [ChatCompletionOutcome.WaitingForUser] — not failures — so
     * the UI can surface a confirmation card while the run stays alive.
     */
    private suspend fun pollUntilSettled(ref: AgentRunRef): ChatCompletionOutcome {
        var transientFailures = 0
        val mutableRef = ref.toMutable()

        repeat(maxPolls.coerceAtLeast(1)) {
            val runResult = transport.execute(
                ApiRequest(method = "GET", path = "/api/v1/agent/runs/${mutableRef.runId}"),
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
            val body = parseObject(response.bodyJson)
                ?: return failure(ChatProviderError.MalformedResponse)
            val status = body.optString("status").takeIf { it.isNotBlank() }
                ?: return failure(ChatProviderError.MalformedResponse)
            val phase = AgentRunLifecycle.phaseFor(status)

            // Update the persisted ref with latest status every poll tick so
            // recovery after process death has the freshest known state.
            mutableRef.lastKnownStatus = status
            runStore?.save(mutableRef.toRef())

            when (phase) {
                AgentRunPhase.COMPLETED -> {
                    runStore?.clear(mutableRef.conversationId, mutableRef.runId)
                    return fetchAssistantReply(mutableRef.conversationId, mutableRef.userMessageId)
                }
                AgentRunPhase.WAITING_USER_ACTION -> {
                    // Persist the invocation id if the backend supplied one so
                    // the confirmation UI can retrieve it after process death.
                    val invocationId = body.optString("invocation_id").takeIf { it.isNotBlank() }
                    mutableRef.pendingInvocationId = invocationId
                    runStore?.save(mutableRef.toRef())
                    return ChatCompletionOutcome.WaitingForUser(
                        status = status,
                        invocationId = invocationId,
                        runId = mutableRef.runId,
                        conversationId = mutableRef.conversationId,
                    )
                }
                AgentRunPhase.FAILED, AgentRunPhase.CANCELLED -> {
                    runStore?.clear(mutableRef.conversationId, mutableRef.runId)
                    return failure(ChatProviderError.RunFailed(status))
                }
                AgentRunPhase.RETRYABLE -> {
                    // Keep the ref so the caller can retry with the same
                    // idempotency key (the backend will accept it once).
                    return failure(ChatProviderError.RunFailed(status))
                }
                AgentRunPhase.QUEUED, AgentRunPhase.RUNNING -> Unit // keep polling
            }
            sleeper(pollIntervalMs)
        }
        return failure(ChatProviderError.RunFailed("timed_out"))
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

    // Mutable holder used only within pollUntilSettled to avoid copying the
    // data class on every status update (data class copy is correct but
    // verbose for a tight poll loop).
    private class MutableRunRef(
        val runId: String,
        val conversationId: String,
        val clientMessageId: String,
        val userMessageId: String?,
        var lastKnownStatus: String?,
        var pendingInvocationId: String?,
    ) {
        fun toRef() = AgentRunRef(
            runId = runId,
            conversationId = conversationId,
            clientMessageId = clientMessageId,
            userMessageId = userMessageId,
            lastKnownStatus = lastKnownStatus,
            pendingInvocationId = pendingInvocationId,
        )
    }

    private fun AgentRunRef.toMutable() = MutableRunRef(
        runId = runId,
        conversationId = conversationId,
        clientMessageId = clientMessageId,
        userMessageId = userMessageId,
        lastKnownStatus = lastKnownStatus,
        pendingInvocationId = pendingInvocationId,
    )

    private companion object {
        val JSON_HEADERS = mapOf("Content-Type" to "application/json")
    }
}
