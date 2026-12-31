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
        if (conversationId != null) {
            runStore?.save(
                AgentRunRef(
                    runId = null,
                    conversationId = conversationId,
                    clientMessageId = clientMessageId,
                    messageText = userText,
                    lastKnownStatus = "submitting",
                ),
            )
        }

        val seeded = AgentRunRef(
            runId = null,
            conversationId = conversationId ?: "",
            clientMessageId = clientMessageId,
            messageText = userText,
            lastKnownStatus = "submitting",
        )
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

    override suspend fun cancelActiveRun(): Boolean {
        // Claim the id before the network call. A second stop/cancel tap sees
        // no active id and cannot issue a duplicate cancellation request.
        val cancelled = synchronized(this) {
            val id = activeRunId ?: return@synchronized null
            activeRunId = null
            id to activeConversationId
        } ?: return false
        val runId = cancelled.first
        val conversationId = cancelled.second
        val result = transport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/agent/runs/$runId/cancel",
                headers = JSON_HEADERS,
            ),
        )
        val accepted = when (result) {
            is AppResult.Success -> result.value.statusCode in 200..299
            is AppResult.Failure -> false
        }
        if (!accepted) {
            // Keep cancellation retryable after a transport/HTTP failure. The
            // run itself was not re-executed and the caller may retry safely.
            synchronized(this) {
                if (activeRunId == null) {
                    activeRunId = runId
                    activeConversationId = conversationId
                }
            }
        } else if (conversationId != null) {
            runStore?.clear(conversationId, runId)
        }
        return accepted
    }

    override suspend fun recoverPending(conversationId: String): ChatRecoveryResult {
        val ref = runStore?.load(conversationId) ?: return ChatRecoveryResult.None

        // Crash in the window between POST submission and its response: the ref
        // has no run id yet but the request may already have been accepted.
        // Re-submit with the SAME idempotency key so the backend replays the
        // original run instead of creating a new operation.
        if (ref.runId == null) {
            val text = ref.messageText
            if (text.isNullOrBlank()) {
                ChatDiagnostics.w("recoverPending: pending ref without message text, cannot replay")
                return ChatRecoveryResult.Unreachable(ChatProviderError.MalformedResponse)
            }
            return when (val outcome = submitAndPoll(ref, text)) {
                is ChatCompletionOutcome.Success -> ChatRecoveryResult.Completed(outcome.text)
                is ChatCompletionOutcome.WaitingForUser -> outcome.toRecoveryResult()
                is ChatCompletionOutcome.Failure -> outcome.error.toRecoveryResult()
            }
        }

        val runId = ref.runId
            ?: return ChatRecoveryResult.Unreachable(ChatProviderError.MalformedResponse)
        activeRunId = runId
        activeConversationId = ref.conversationId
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
    ): Boolean = postConfirmationDecision(invocationId, confirmationId, inputHash, token, confirm = true)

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
    ): Boolean = postConfirmationDecision(invocationId, confirmationId, inputHash, token, confirm = false)
    private suspend fun postConfirmationDecision(
        invocationId: String,
        confirmationId: String,
        inputHash: String,
        token: String?,
        confirm: Boolean,
    ): Boolean {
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
     * Create (or idempotently replay) the run described by [ref], persist the
     * accepted run id, then poll until it settles.
     */
    private suspend fun submitAndPoll(ref: AgentRunRef, userText: String): ChatCompletionOutcome {
        val payload = JSONObject()
            .put("message", JSONObject().put("type", "text").put("text", userText))
            .put("client_message_id", ref.clientMessageId)
        ref.conversationId.takeIf { it.isNotBlank() }?.let { payload.put("conversation_id", it) }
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
        activeRunId = runId
        activeConversationId = conversationId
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

    private fun clearActiveRun(runId: String) {
        synchronized(this) {
            if (activeRunId == runId) {
                activeRunId = null
                activeConversationId = null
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
