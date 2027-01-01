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
 * **Process-death recovery:** when [runStore] is supplied (non-null) the run
 * is persisted as an [AgentRunRef] *before* the create request is sent, and
 * updated once the backend accepts it. If the process is killed mid-poll,
 * [recoverPending] reads the stored ref and reconciles with the backend. A
 * restart never creates a duplicate run because the same `clientMessageId` is
 * used as the idempotency key — even when the crash happened before the create
 * response arrived (the ref's `runId` is null and the request is replayed).
 *
 * **Waiting-for-user states:** `awaiting_confirmation`, `awaiting_device`,
 * and needs_user_input` are **not** terminal failures. The run is preserved
 * in [runStore] with the pending invocation/confirmation data so the UI can
 * render a confirmation card and the user can approve or reject via
 * [confirmInvocation] / [rejectInvocation].
 *
 * **Durable results:** a completed run's ref is cleared only *after* the
 * assistant reply has been fetched successfully, so a transient failure while
 * reading the reply never discards the run reference.
 */
class BackendChatCompletionProvider(
    private val transport: HamsafarApiTransport,
    private val runStore: AgentRunStore? = null,
    private val pollIntervalMs: Long = 250L,
    private val maxPolls: Int = 240,
    private val maxTransientFailures: Int = 3,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) : ResumableChatCompletionProvider, ConfirmationHandler {

    @Volatile
    override var lastConversationId: String? = null

    /** Server run currently owned by this provider call, when known. */
    @Volatile
    private var activeRunId: String? = null

    @Volatile
    private var activeConversationId: String? = null

    @Volatile
    private var activeClientMessageId: String? = null

    private data class ClaimedRun(
        val runId: String,
        val conversationId: String?,
        val clientMessageId: String? = null,
    )

    override suspend fun complete(request: ChatCompletionRequest): ChatCompletionOutcome {
        val userText = request.messages
            .lastOrNull { it.role == ChatRole.USER }
            ?.content
            ?.takeIf { it.isNotBlank() }
            ?: return failure(ChatProviderError.InvalidRequest)

        val clientMessageId = request.clientMessageId ?: UUID.randomUUID().toString()
        val conversationId = request.conversationId?.takeIf { it.isNotBlank() }

        // Persist the idempotency key + message durably BEFORE the POST so a
        // crash before the response can be replayed idempotently (runId null).
        val durableConversationKey = conversationId ?: pendingConversationKey(clientMessageId)
        runStore?.save(
            AgentRunRef(
                runId = null,
                conversationId = durableConversationKey,
                clientMessageId = clientMessageId,
                messageText = userText,
                lastKnownStatus = "submitting",
            ),
        )

        val seeded = AgentRunRef(
            runId = null,
            conversationId = durableConversationKey,
            clientMessageId = clientMessageId,
            messageText = userText,
            lastKnownStatus = "submitting",
        )
        markOperation(seeded)
        return submitAndPoll(seeded, userText)
    }

    override fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent> = flow {
        when (val outcome = complete(request)) {
            is ChatCompletionOutcome.Success -> {
                emit(ChatStreamEvent.Delta(outcome.text))
                emit(ChatStreamEvent.Done)
            }
            is ChatCompletionOutcome.Failure -> emit(ChatStreamEvent.Failed(outcome.error))
            is ChatCompletionOutcome.WaitingForUser -> emit(outcome.toStreamEvent())
        }
    }

    // ── ResumableChatCompletionProvider ──────────────────────────────────────

    override suspend fun pendingRun(conversationId: String): AgentRunRef? =
        runStore?.load(conversationId)

    override suspend fun outstandingRunConversationIds(): List<String> =
        runStore?.listConversationIds().orEmpty()

    override suspend fun cancelActiveRun(): Boolean = cancelRunInternal(expectedConversationId = null)

    override suspend fun cancelRun(conversationId: String): Boolean =
        cancelRunInternal(conversationId.takeIf { it.isNotBlank() })

    /**
     * Claims one exact run before the network call. A failed request restores
     * the claim only when no newer run has taken the active slot. A caller
     * with a conversation id can also cancel a persisted run after process
     * recreation, without guessing another conversation's run.
     */
    private suspend fun cancelRunInternal(expectedConversationId: String?): Boolean {
        val claimed = claimActiveRun(expectedConversationId)
            ?: claimPersistedRun(expectedConversationId)
            ?: return false
        val result = transport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/agent/runs/${claimed.runId}/cancel",
                headers = JSON_HEADERS,
            ),
        )
        val accepted = when (result) {
            is AppResult.Success -> result.value.statusCode in 200..299
            is AppResult.Failure -> false
        }
        if (!accepted) {
            // Keep the durable ref and retryable in-memory claim. Never replace
            // a newer active run that started while cancellation was in flight.
            synchronized(this) {
                if (activeRunId == null) {
                    activeRunId = claimed.runId
                    activeConversationId = claimed.conversationId
                    activeClientMessageId = claimed.clientMessageId
                }
            }
        } else if (claimed.conversationId != null) {
            runStore?.clear(claimed.conversationId, claimed.runId)
        }
        return accepted
    }

    private fun claimActiveRun(expectedConversationId: String?): ClaimedRun? = synchronized(this) {
        val id = activeRunId ?: return@synchronized null
        val conversation = activeConversationId
        if (expectedConversationId != null && conversation != expectedConversationId) return@synchronized null
        activeRunId = null
        activeConversationId = null
        val client = activeClientMessageId
        activeClientMessageId = null
        ClaimedRun(id, conversation, client)
    }

    private suspend fun claimPersistedRun(expectedConversationId: String?): ClaimedRun? {
        val conversation = expectedConversationId ?: return null
        val ref = runStore?.load(conversation) ?: return null
        val runId = ref.runId ?: return null
        synchronized(this) {
            // If the active slot belongs to this conversation, the in-memory
            // claim path above was the only safe owner. A different active
            // conversation may coexist with this explicit persisted target.
            if (activeRunId != null && activeConversationId == conversation) return null
        }
        return ClaimedRun(runId, conversation, ref.clientMessageId)
    }

    override suspend fun recoverPending(conversationId: String): ChatRecoveryResult {
        val ref = runStore?.load(conversationId) ?: return ChatRecoveryResult.None

        // Crash in the window between POST submission and its response: the ref
        // has no run id yet but the request may already have been accepted.
        // Re-submit with the SAME idempotency key so the backend replays the
        // original run instead of creating a new operation.
        if (ref.runId == null) {
            markOperation(ref)
            val text = ref.messageText
            if (text.isNullOrBlank()) {
                ChatDiagnostics.w("recoverPending: pending ref without message text, cannot replay")
                return ChatRecoveryResult.Unreachable(ChatProviderError.MalformedResponse)
            }
            return when (val outcome = submitAndPoll(ref, text)) {
                // Keep the recovery contract compatible with an already-known
                // conversation ref. The accepted conversation id is exposed
                // through lastConversationId and is persisted by the caller;
                // never return the synthetic pre-POST key as a conversation id.
                is ChatCompletionOutcome.Success -> ChatRecoveryResult.Completed(outcome.text)
                is ChatCompletionOutcome.WaitingForUser -> outcome.toRecoveryResult()
                is ChatCompletionOutcome.Failure -> outcome.error.toRecoveryResult()
            }
        }

        val runId = ref.runId
            ?: return ChatRecoveryResult.Unreachable(ChatProviderError.MalformedResponse)
        registerRecoveredRun(ref, runId)
        val runResult = transport.execute(
            ApiRequest(method = "GET", path = "/api/v1/agent/runs/$runId"),
        )
        val response = when (runResult) {
            is AppResult.Failure -> {
                ChatDiagnostics.w("recoverPending transport failure: conversationId=$conversationId")
                return ChatRecoveryResult.Unreachable(mapTransportFailure(runResult.error))
            }
            is AppResult.Success -> runResult.value
        }
        if (response.statusCode == 404) {
            // Run no longer exists on the server; clear the stale ref.
            runStore?.clear(conversationId, runId)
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
                // Fetch the reply BEFORE clearing so a transient read failure
                // never discards the run reference.
                when (val reply = fetchAssistantReply(ref.conversationId, ref.userMessageId)) {
                    is ChatCompletionOutcome.Success -> {
                        runStore?.clear(conversationId, runId)
                        clearActiveRun(runId)
                        ChatRecoveryResult.Completed(reply.text, runId)
                    }
                    is ChatCompletionOutcome.Failure -> reply.error.toRecoveryResult()
                    is ChatCompletionOutcome.WaitingForUser -> reply.toRecoveryResult()
                }
            }
            AgentRunPhase.WAITING_USER_ACTION -> {
                val effectiveStatus = status ?: "awaiting_confirmation"
                val info = resolveWaitingInfo(body, runId, ref.conversationId, effectiveStatus)
                runStore?.save(ref.mergedWith(effectiveStatus, info))
                info.toRecoveryResult(phase)
            }
            AgentRunPhase.FAILED, AgentRunPhase.CANCELLED -> {
                runStore?.clear(conversationId, runId)
                clearActiveRun(runId)
                ChatRecoveryResult.Failed(ChatProviderError.RunFailed(status ?: "failed"))
            }
            AgentRunPhase.RETRYABLE -> {
                // Keep the ref so the caller can retry with the same
                // clientMessageId (idempotent re-submit).
                runStore?.save(ref.copy(lastKnownStatus = status))
                ChatRecoveryResult.Failed(ChatProviderError.RunFailed(status ?: "failed"))
            }
            AgentRunPhase.QUEUED, AgentRunPhase.RUNNING -> {
                runStore?.save(ref.copy(lastKnownStatus = status))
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
     * Returns `true` on HTTP 200/202; `false` on failure (caller may retry).
     */
    override suspend fun confirmInvocation(
        invocationId: String,
        confirmationId: String,
        inputHash: String,
        token: String?,
    ): Boolean = postConfirmationDecision(
        invocationId, confirmationId, inputHash, token, confirm = true,
    ) == ConfirmationDecisionResult.ACCEPTED

    /**
     * Reject a pending tool invocation.
     *
     * Parameters mirror [confirmInvocation]. The run will transition to a
     * failed or cancelled state on the backend.
     */
    override suspend fun rejectInvocation(
        invocationId: String,
        confirmationId: String,
        inputHash: String,
        token: String?,
    ): Boolean = postConfirmationDecision(
        invocationId, confirmationId, inputHash, token, confirm = false,
    ) == ConfirmationDecisionResult.ACCEPTED

    /**
     * Typed decision submission. 4xx (token mismatch, expired, already
     * resolved / invocation no longer awaiting) is [ConfirmationDecisionResult.CONFLICT]
     * so the caller reconciles with the authoritative recovery endpoint
     * instead of resubmitting a dead token; transport/5xx failures are
     * retryable [ConfirmationDecisionResult.NOT_DELIVERED].
     */
    override suspend fun submitDecision(
        approve: Boolean,
        invocationId: String,
        confirmationId: String,
        inputHash: String,
        token: String?,
    ): ConfirmationDecisionResult = postConfirmationDecision(
        invocationId, confirmationId, inputHash, token, confirm = approve,
    )

    private suspend fun postConfirmationDecision(
        invocationId: String,
        confirmationId: String,
        inputHash: String,
        token: String?,
        confirm: Boolean,
    ): ConfirmationDecisionResult {
        val body = JSONObject()
            .put("confirmation_id", confirmationId)
            .put("input_hash", inputHash)
        if (token != null) body.put("token", token)
        val headers = JSON_HEADERS +
            (if (token != null) mapOf("X-Confirmation-Token" to token) else emptyMap())
        val action = if (confirm) "confirm" else "reject"
        val result = transport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/agent/invocations/$invocationId/$action",
                headers = headers,
                bodyJson = body.toString(),
            ),
        )
        return when (result) {
            is AppResult.Success -> when (result.value.statusCode) {
                in 200..299 -> ConfirmationDecisionResult.ACCEPTED
                // Authoritative state disagrees with this decision: expired,
                // stale token, already resolved or not awaiting confirmation.
                403, 404, 409, 410, 412, 422 -> ConfirmationDecisionResult.CONFLICT
                else -> ConfirmationDecisionResult.NOT_DELIVERED
            }
            is AppResult.Failure -> ConfirmationDecisionResult.NOT_DELIVERED
        }
    }

    /**
     * Submit the result of a device-executed tool back to the backend so
     * the run can proceed.
     *
     * - [deviceId]: the server-registered device id of this device.
     * - [invocationId]: from the backend confirmation or device-action payload.
     * - [claimId]: the exact delivery claim returned by the action poll.
     * - [status]: backend wire status, `"succeeded"` or `"failed"`. Legacy
     *   aliases are normalized and never sent to the backend.
     * - [output]: tool-result payload (optional).
     * - [errorCode] / [errorMessage]: only when [status] is `"failed"`.
     */
    suspend fun submitDeviceResult(
        deviceId: String,
        invocationId: String,
        status: String,
        output: Map<String, Any>? = null,
        errorCode: String? = null,
        errorMessage: String? = null,
        claimId: String? = null,
    ): Boolean {
        val wireStatus = when (status.trim().lowercase()) {
            "success", "succeeded" -> "succeeded"
            "error", "failed" -> "failed"
            else -> return false
        }
        val body = JSONObject()
            .put("invocation_id", invocationId)
            .put("status", wireStatus)
        claimId?.takeIf { it.isNotBlank() }?.let { body.put("claim_id", it) }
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
     * Create (or idempotently replay) the run described by [ref], persist the
     * accepted run id, then poll until it settles.
     */
    private suspend fun submitAndPoll(ref: AgentRunRef, userText: String): ChatCompletionOutcome {
        val payload = JSONObject()
            .put("message", JSONObject().put("type", "text").put("text", userText))
            .put("client_message_id", ref.clientMessageId)
        ref.conversationId
            .takeIf { it.isNotBlank() && !it.startsWith(PENDING_CONVERSATION_PREFIX) }
            ?.let { payload.put("conversation_id", it) }
        ChatDiagnostics.d("complete start: POST /api/v1/agent/runs conversationId=${ref.conversationId.ifBlank { "new" }}")

        val created = when (val result = transport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/agent/runs",
                headers = JSON_HEADERS + ("Idempotency-Key" to ref.clientMessageId),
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
            if (created.statusCode == 404 && ref.conversationId.isNotBlank()) {
                return failure(ChatProviderError.ConversationUnavailable)
            }
            return failure(mapHttpError(created.statusCode))
        }
        val accepted = parseObject(created.bodyJson)
            ?: return failure(ChatProviderError.MalformedResponse)
        val runId = accepted.optString("run_id")
            .ifBlank { accepted.optString("id") }
            .takeIf { it.isNotBlank() }
            ?: return failure(ChatProviderError.MalformedResponse)
        val conversationId = accepted.optString("conversation_id")
            .ifBlank { ref.conversationId }
            .takeIf { it.isNotBlank() }
            ?: return failure(ChatProviderError.MalformedResponse)
        lastConversationId = conversationId
        registerAcceptedRun(ref, runId, conversationId)
        val userMessageId = accepted.optString("user_message_id").takeIf { it.isNotBlank() }

        // Persist the accepted run id before polling so process death can't lose it.
        // The user message text is no longer needed once the run is accepted
        // (replay only applies before the run id is known), so drop it now to
        // avoid keeping sensitive content in local storage any longer than needed.
        val accepted_ref = ref.copy(
            runId = runId,
            conversationId = conversationId,
            userMessageId = userMessageId ?: ref.userMessageId,
            messageText = null,
            lastKnownStatus = accepted.optString("status").takeIf { it.isNotBlank() } ?: ref.lastKnownStatus,
        )
        runStore?.save(accepted_ref)
        if (ref.conversationId.startsWith(PENDING_CONVERSATION_PREFIX)) {
            // Save the accepted real-conversation ref first; only then remove
            // the pre-POST key so a crash cannot lose the recoverable run.
            runStore?.clear(ref.conversationId, null)
        }

        return pollUntilSettled(accepted_ref)
    }

    /**
     * Poll `GET /api/v1/agent/runs/{runId}` until the run reaches a terminal
     * or waiting-for-user state, or the poll budget is exhausted.
     */
    private suspend fun pollUntilSettled(ref: AgentRunRef): ChatCompletionOutcome {
        var transientFailures = 0
        val runId = ref.runId ?: return failure(ChatProviderError.MalformedResponse)
        var latest = ref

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
            val body = parseObject(response.bodyJson)
                ?: return failure(ChatProviderError.MalformedResponse)
            val status = body.optString("status").takeIf { it.isNotBlank() }
                ?: return failure(ChatProviderError.MalformedResponse)
            val phase = AgentRunLifecycle.phaseFor(status)

            // Persist the latest status every tick so recovery always has the
            // freshest known state after process death.
            latest = latest.copy(lastKnownStatus = status)

            when (phase) {
                AgentRunPhase.COMPLETED -> {
                    // Fetch the reply BEFORE clearing: a transient failure here
                    // must not discard the run reference.
                    val reply = fetchAssistantReply(latest.conversationId, latest.userMessageId)
                    if (reply is ChatCompletionOutcome.Success) {
                        runStore?.clear(latest.conversationId, runId)
                        clearActiveRun(runId)
                    } else {
                        runStore?.save(latest)
                    }
                    return reply
                }
                AgentRunPhase.WAITING_USER_ACTION -> {
                    val info = resolveWaitingInfo(body, runId, latest.conversationId, status)
                    latest = latest.mergedWith(status, info)
                    runStore?.save(latest)
                    return info.toOutcome(status)
                }
                AgentRunPhase.FAILED, AgentRunPhase.CANCELLED -> {
                    runStore?.clear(latest.conversationId, runId)
                    clearActiveRun(runId)
                    return failure(ChatProviderError.RunFailed(status))
                }
                AgentRunPhase.RETRYABLE -> {
                    // Keep the ref so the caller can retry with the same
                    // idempotency key (the backend will accept it once).
                    runStore?.save(latest)
                    return failure(ChatProviderError.RunFailed(status))
                }
                AgentRunPhase.QUEUED, AgentRunPhase.RUNNING -> {
                    runStore?.save(latest)
                }
            }
            sleeper(pollIntervalMs)
        }
        return failure(ChatProviderError.RunFailed("timed_out"))
    }

    private fun pendingConversationKey(clientMessageId: String): String =
        PENDING_CONVERSATION_PREFIX + clientMessageId

    private fun clearActiveRun(runId: String) {
        synchronized(this) {
            if (activeRunId == runId) {
                activeRunId = null
                activeConversationId = null
                activeClientMessageId = null
            }
        }
    }

    private fun markOperation(ref: AgentRunRef) {
        synchronized(this) {
            activeClientMessageId = ref.clientMessageId
            activeRunId = null
            activeConversationId = ref.conversationId.takeIf { it.isNotBlank() }
        }
    }

    private fun registerAcceptedRun(ref: AgentRunRef, runId: String, conversationId: String) {
        synchronized(this) {
            if (activeClientMessageId == null || activeClientMessageId == ref.clientMessageId) {
                activeClientMessageId = ref.clientMessageId
                activeRunId = runId
                activeConversationId = conversationId
            }
        }
    }

    private fun registerRecoveredRun(ref: AgentRunRef, runId: String) {
        synchronized(this) {
            if (activeClientMessageId == null || activeClientMessageId == ref.clientMessageId) {
                activeClientMessageId = ref.clientMessageId
                activeRunId = runId
                activeConversationId = ref.conversationId
            }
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

    /**
     * Fetch pending-confirmation details from the dedicated backend endpoint:
     * `GET /api/v1/agent/runs/{runId}/pending-confirmation`
     *
     * This endpoint rotates the one-time token on every call (the previous
     * token is invalidated), so it is the only sanctioned way to obtain a
     * usable confirmation token after process death. It also returns
     * `confirmation_id`, `bound_input_hash`, and `requested_action_summary`
     * — none of which appear in the run snapshot.
     *
     * Returns null when:
     * - the run has no pending confirmation (404 → non-awaiting state),
     * - the caller is not the owner (403),
     * - the network is unavailable (transport failure).
     * In all those cases the caller continues with whatever partial data it
     * already has from the run snapshot; the confirmation card stays visible
     * but [PendingConfirmation.canResolve] will be false.
     */
    private suspend fun fetchPendingConfirmation(runId: String): JSONObject? {
        val result = transport.execute(
            ApiRequest(method = "GET", path = "/api/v1/agent/runs/$runId/pending-confirmation"),
        )
        return when (result) {
            is AppResult.Failure -> null
            is AppResult.Success -> if (result.value.statusCode in 200..299)
                parseObject(result.value.bodyJson)
            else null
        }
    }

    /**
     * Extract the pending-action data for a waiting-for-user status.
     *
     * For `awaiting_confirmation` this calls the dedicated
     * `/pending-confirmation` endpoint (which rotates the token) so the
     * client can confirm/reject after process death.  For other wait states
     * (`awaiting_device`, `needs_user_input`) only the run snapshot is used
eeds_user_input`) only the run snapshot is used
     * since there is no confirmation token to rotate.
     *
     * Fields actually returned by the backend: `invocation_id`,
     * `confirmation_id`, `bound_input_hash`, `requested_action_summary`,
     * `token` (pending only), `status`, `expires_at`.
     * Any field absent in the response stays null — nothing is invented.
     */
    private suspend fun resolveWaitingInfo(
        runSnapshot: JSONObject,
        runId: String,
        conversationId: String,
        status: String,
    ): WaitingInfo {
        // For non-confirmation waits the run snapshot is sufficient.
        if (AgentRunLifecycle.phaseFor(status) != AgentRunPhase.WAITING_USER_ACTION ||
            status != "awaiting_confirmation"
        ) {
            return waitingInfoFromSnapshot(runSnapshot, runId, conversationId, status)
        }

        // For awaiting_confirmation fetch the token-bearing endpoint.
        val confirmationBody = fetchPendingConfirmation(runId)
        return if (confirmationBody != null) {
            fun pick(key: String): String? =
                confirmationBody.optString(key).takeIf { it.isNotBlank() }
            WaitingInfo(
                runId = runId,
                conversationId = conversationId,
                status = status,
                confirmationStatus = confirmationBody.optString("status").takeIf { it.isNotBlank() },
                invocationId = pick("invocation_id"),
                confirmationId = pick("confirmation_id"),
                boundInputHash = pick("bound_input_hash"),
                token = pick("token"),
                summary = pick("requested_action_summary"),
            )
        } else {
            // Endpoint unavailable; use whatever partial data the run snapshot has.
            waitingInfoFromSnapshot(runSnapshot, runId, conversationId, status)
        }
    }

    /**
     * Extract waiting-info from the run snapshot only (no extra round-trip).
     * Used for non-confirmation wait states and as a fallback.
     */
    private fun waitingInfoFromSnapshot(
        body: JSONObject,
        runId: String,
        conversationId: String,
        status: String,
    ): WaitingInfo {
        val nested = body.optJSONObject("pending_confirmation")
        fun pick(key: String): String? =
            nested?.optString(key)?.takeIf { it.isNotBlank() }
                ?: body.optString(key).takeIf { it.isNotBlank() }
        return WaitingInfo(
            runId = runId,
            conversationId = conversationId,
            status = status,
            confirmationStatus = nested?.optString("confirmation_status")?.takeIf { it.isNotBlank() }
                ?: nested?.optString("status")?.takeIf { it.isNotBlank() && it != status }
                ?: body.optString("confirmation_status").takeIf { it.isNotBlank() },
            invocationId = pick("invocation_id"),
            confirmationId = pick("confirmation_id"),
            boundInputHash = pick("bound_input_hash"),
            token = pick("token"),
            summary = pick("requested_action_summary")
                ?: pick("summary")
                ?: pick("display_summary"),
        )
    }

    private fun AgentRunRef.mergedWith(status: String, info: WaitingInfo): AgentRunRef = copy(
        lastKnownStatus = status,
        pendingInvocationId = info.invocationId ?: pendingInvocationId,
        confirmationId = info.confirmationId ?: confirmationId,
        boundInputHash = info.boundInputHash ?: boundInputHash,
        confirmationSummary = info.summary ?: confirmationSummary,
    )

    private data class WaitingInfo(
        val runId: String,
        val conversationId: String,
        val status: String,
        val confirmationStatus: String? = null,
        val invocationId: String?,
        val confirmationId: String?,
        val boundInputHash: String?,
        val token: String?,
        val summary: String?,
    ) {
        fun toOutcome(status: String): ChatCompletionOutcome.WaitingForUser =
            ChatCompletionOutcome.WaitingForUser(
                status = status,
                invocationId = invocationId,
                runId = runId,
                conversationId = conversationId,
                confirmationId = confirmationId,
                boundInputHash = boundInputHash,
                confirmationStatus = confirmationStatus,
                token = token,
                summary = summary,
            )

        fun toRecoveryResult(phase: AgentRunPhase): ChatRecoveryResult.WaitingForUser =
            ChatRecoveryResult.WaitingForUser(
                phase = phase,
                status = status,
                runId = runId,
                conversationId = conversationId,
                invocationId = invocationId,
                confirmationId = confirmationId,
                boundInputHash = boundInputHash,
                token = token,
                summary = summary,
                confirmationStatus = confirmationStatus,
            )
    }

    private fun ChatCompletionOutcome.WaitingForUser.toStreamEvent(): ChatStreamEvent.WaitingForUser =
        ChatStreamEvent.WaitingForUser(
            status = status,
            invocationId = invocationId,
            runId = runId,
            conversationId = conversationId,
            confirmationId = confirmationId,
            boundInputHash = boundInputHash,
            token = token,
            summary = summary,
            confirmationStatus = confirmationStatus,
        )

    private fun ChatCompletionOutcome.WaitingForUser.toRecoveryResult(): ChatRecoveryResult.WaitingForUser =
        ChatRecoveryResult.WaitingForUser(
            phase = AgentRunPhase.WAITING_USER_ACTION,
            status = status,
            runId = runId,
            conversationId = conversationId,
            invocationId = invocationId,
            confirmationId = confirmationId,
            boundInputHash = boundInputHash,
            token = token,
            summary = summary,
            confirmationStatus = confirmationStatus,
        )

    private fun ChatProviderError.toRecoveryResult(): ChatRecoveryResult = when (this) {
        ChatProviderError.NetworkError,
        is ChatProviderError.ServerError,
        is ChatProviderError.RateLimited,
        -> ChatRecoveryResult.Unreachable(this)
        else -> ChatRecoveryResult.Failed(this)
    }

    private companion object {
        val JSON_HEADERS = mapOf("Content-Type" to "application/json")
    }
}

private const val PENDING_CONVERSATION_PREFIX = "__pending_agent_run__:"
