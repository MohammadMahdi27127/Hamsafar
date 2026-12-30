package app.hamsafar.android.feature.chat

/**
 * The kind of user action a blocked backend run is waiting for. Derived from
 * the backend run status only — never guessed.
 */
enum class PendingActionKind {
    /** A tool invocation needs explicit approve/reject (`awaiting_confirmation`). */
    CONFIRMATION,

    /** A device-executed tool must run on the device (`awaiting_device`). */
    DEVICE_ACTION,

    /** The agent needs more information (`needs_user_input`). */
    USER_INPUT,
}

/**
 * Describes a backend run that is blocked on user action.
 *
 * Present in [ChatScreenState.pendingConfirmation] when the Central Agent
 * issued a tool call that requires explicit user approval before it can
 * execute. The UI renders this as a confirmation card; the user may approve
 * or reject.
 *
 * All fields are sourced directly from the backend — nothing is invented on
 * the client side; any field the backend does not supply stays null and the
 * corresponding action is not offered.
 *
 * **Process-death recovery:** this state is rebuilt from the persisted run
 * reference by [ChatRepository.recoverOutstandingRun] on restart; a lost
 * [PendingConfirmation] in memory is never the final word.
 */
data class PendingConfirmation(
    /** Backend run id of the blocked run. */
    val runId: String,

    /** Conversation this run belongs to. */
    val conversationId: String,

    /**
     * Backend invocation id required by
     * `POST /api/v1/agent/invocations/{id}/confirm|reject`.
     * Null when the backend did not supply it; approve/reject are then not
     * offered.
     */
    val invocationId: String?,

    /** Backend status string that caused the wait. */
    val status: String,

    /** Confirmation id bound to the pending invocation, when supplied. */
    val confirmationId: String? = null,

    /** Input hash the client must echo back, when supplied. */
    val boundInputHash: String? = null,

    /** One-time confirmation token, when supplied. */
    val token: String? = null,

    /** Human-readable summary of the pending action, when supplied. */
    val summary: String? = null,

    /** Backend confirmation lifecycle; non-pending values are never actionable. */
    val confirmationStatus: String? = null,
) {
    val kind: PendingActionKind
        get() = when (status) {
            "awaiting_device" -> PendingActionKind.DEVICE_ACTION
            "needs_user_input" -> PendingActionKind.USER_INPUT
            else -> PendingActionKind.CONFIRMATION
        }

    /**
     * True only when every field the backend's confirm/reject endpoint needs
     * is present. Until then the card shows a truthful waiting state instead
     * of buttons that could not succeed.
     */
    val canResolve: Boolean
        get() = kind == PendingActionKind.CONFIRMATION &&
            // The decision is bound to the run and conversation as well as to
            // the invocation payload. A UI-only summary is never sufficient.
            runId.isNotBlank() &&
            conversationId.isNotBlank() &&
            !invocationId.isNullOrBlank() &&
            !confirmationId.isNullOrBlank() &&
            !boundInputHash.isNullOrBlank() &&
            (confirmationStatus.isNullOrBlank() || confirmationStatus == "pending")
}
