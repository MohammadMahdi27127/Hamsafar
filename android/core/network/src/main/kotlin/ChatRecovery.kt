package app.hamsafar.android.core.network

/**
 * Outcome of reconciling a durable Agent run reference with the backend.
 *
 * Recovery NEVER creates a run: it only reads the server snapshot for the
 * persisted run id (and, when complete, the conversation history). A missing
 * run reference yields [None]; a transport/offline failure yields
 * [Unreachable] so the caller can keep the reference and retry later
 * (no duplicate request, no fabricated result).
 */
sealed interface ChatRecoveryResult {
    /** No outstanding run is recorded for the conversation. */
    data object None : ChatRecoveryResult

    /** The run finished successfully; [text] is the assistant reply. */
    data class Completed(
        val text: String,
        val runId: String? = null,
        val conversationId: String? = null,
    ) : ChatRecoveryResult

    /** The run is still progressing on the server; keep polling. */
    data class InProgress(val phase: AgentRunPhase, val status: String) : ChatRecoveryResult

    /** The run is blocked on the user (confirmation/device/input). */
    data class WaitingForUser(
        val phase: AgentRunPhase,
        val status: String,
        val runId: String,
        val conversationId: String,
        val invocationId: String? = null,
        val confirmationId: String? = null,
        val boundInputHash: String? = null,
        val token: String? = null,
        val summary: String? = null,
        val confirmationStatus: String? = null,
    ) : ChatRecoveryResult

    /** The run reached a terminal failure state. */
    data class Failed(val error: ChatProviderError) : ChatRecoveryResult

    /** The backend could not be reached; retain the reference and retry. */
    data class Unreachable(val error: ChatProviderError) : ChatRecoveryResult
}

/**
 * Implemented by chat providers that can recover outstanding backend runs
 * after process death or reconnection. Kept separate from
 * [ChatCompletionProvider] so the base contract stays minimal.
 */
interface ResumableChatCompletionProvider : ChatCompletionProvider {
    /** The persisted outstanding run for [conversationId], if any. */
    suspend fun pendingRun(conversationId: String): AgentRunRef?

    /** Reconcile the outstanding run for [conversationId] with the backend. */
    suspend fun recoverPending(conversationId: String): ChatRecoveryResult

    /** Conversation keys with durable outstanding runs, including pre-POST refs. */
    suspend fun outstandingRunConversationIds(): List<String> = emptyList()

    /**
     * Cancel the currently active backend run, if this provider accepted one.
     * The operation is idempotent at the provider boundary: a second caller
     * does not issue another POST while the first cancellation is in flight.
     */
    suspend fun cancelActiveRun(): Boolean = false

    /** Cancel the exact run stored for [conversationId], when known. */
    suspend fun cancelRun(conversationId: String): Boolean = cancelActiveRun()
}

/**
 * Implemented by providers backed by the Central Agent confirmation contract.
 * The chat feature depends on this narrow boundary instead of the concrete
 * [BackendChatCompletionProvider] so it can submit approve/reject decisions.
 */
interface ConfirmationHandler {
    suspend fun confirmInvocation(
        invocationId: String,
        confirmationId: String,
        inputHash: String,
        token: String? = null,
    ): Boolean

    suspend fun rejectInvocation(
        invocationId: String,
        confirmationId: String,
        inputHash: String,
        token: String? = null,
    ): Boolean

    /**
     * Rich submission outcome used to differentiate recovery paths.
     *
     * The default preserves legacy Boolean semantics (accepted or not
     * delivered). The real backend provider overrides it with the HTTP-status
     * mapping so an expired/stale decision is never blindly retried.
     */
    suspend fun submitDecision(
        approve: Boolean,
        invocationId: String,
        confirmationId: String,
        inputHash: String,
        token: String? = null,
    ): ConfirmationDecisionResult {
        val accepted = if (approve) {
            confirmInvocation(invocationId, confirmationId, inputHash, token)
        } else {
            rejectInvocation(invocationId, confirmationId, inputHash, token)
        }
        return if (accepted) ConfirmationDecisionResult.ACCEPTED
        else ConfirmationDecisionResult.NOT_DELIVERED
    }
}

/** Outcome of submitting an approve/reject decision to the authoritative backend. */
enum class ConfirmationDecisionResult {
    /** The backend accepted the decision (HTTP 2xx). */
    ACCEPTED,

    /**
     * The backend refused because the confirmation is expired, stale or no
     * longer awaiting a decision. The caller must reconcile with the existing
     * recovery endpoint instead of resubmitting the same token.
     */
    CONFLICT,

    /** The decision never reached the backend (network/server failure). Retryable. */
    NOT_DELIVERED,
}
