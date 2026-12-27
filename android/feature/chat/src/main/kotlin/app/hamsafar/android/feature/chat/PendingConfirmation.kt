package app.hamsafar.android.feature.chat

/**
 * Describes a backend run that is blocked on user action.
 *
 * Present in [ChatScreenState.pendingConfirmation] when the Central Agent
 * issued a tool call that requires explicit user approval before it can
 * execute. The UI renders this as a confirmation card; the user may approve
 * or reject.
 *
 * All fields are sourced directly from the backend run snapshot — nothing
 * is invented on the client side.
 *
 * **Process-death recovery:** this state is rebuilt from [AgentRunRef] by
 * [ChatRepository.recoverPendingConfirmation] on restart; a lost
 * [PendingConfirmation] in memory is never the final word.
 */
data class PendingConfirmation(
    /** Backend run id of the blocked run. */
    val runId: String,

    /** Conversation this run belongs to. */
    val conversationId: String,

    /**
     * Backend invocation id required by
     * `POST /api/v1/agent/invocations/{id}/confirm` and
     * `POST /api/v1/agent/invocations/{id}/reject`.
     * May be null for older backend responses; in that case the UI should
     * show a generic "waiting" message rather than approve/reject buttons.
     */
    val invocationId: String?,

    /** Backend status string that caused the wait (for display). */
    val status: String,
)
