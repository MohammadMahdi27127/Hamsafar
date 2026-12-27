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
    data class Completed(val text: String) : ChatRecoveryResult

    /** The run is still progressing on the server; keep polling. */
    data class InProgress(val phase: AgentRunPhase, val status: String) : ChatRecoveryResult

    /** The run is blocked on the user (confirmation/device/input). */
    data class WaitingForUser(val phase: AgentRunPhase, val status: String) : ChatRecoveryResult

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
}
