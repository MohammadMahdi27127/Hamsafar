package app.hamsafar.android.core.network

/**
 * Android-facing lifecycle phase for a backend Agent run.
 *
 * Derived strictly from the backend run-state machine
 * (`backend/app/agent/run_state.py`); no states are invented here. The
 * backend remains the single source of truth for durable run state — this
 * type only classifies the status string returned by
 * `GET /api/v1/agent/runs/{run_id}` so the UI can render it truthfully.
 */
enum class AgentRunPhase {
    /** Accepted but not yet processing (`queued`). */
    QUEUED,

    /** Actively progressing through the model/tool pipeline. */
    RUNNING,

    /**
     * Non-terminal run that cannot proceed without the user: a tool
     * confirmation, a device action, or a clarification
     * (`awaiting_confirmation`, `awaiting_device`, `needs_user_input`).
     */
    WAITING_USER_ACTION,

    /** Terminal success (`completed`). */
    COMPLETED,

    /** Terminal, non-retryable failure (`rejected`, `blocked`, unknown). */
    FAILED,

    /** Terminal retryable failure (`failed`, `timed_out`). */
    RETRYABLE,

    /** Terminal cancellation (`cancelled`). */
    CANCELLED,
    ;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == RETRYABLE || this == CANCELLED
}

object AgentRunLifecycle {

    private val QUEUED = setOf("queued")

    private val RUNNING = setOf(
        "loading_context",
        "calling_model",
        "parsing_model_output",
        "validating_tool_call",
        "policy_evaluation",
        "executing_backend_tool",
        "processing_tool_result",
    )

    private val WAITING_USER_ACTION = setOf(
        "awaiting_confirmation",
        "awaiting_device",
        "needs_user_input",
    )

    private val RETRYABLE = setOf("failed", "timed_out")

    private val NON_RETRYABLE_FAILURE = setOf("rejected", "blocked")

    /** Classify a backend status string. Unknown/blank fails closed. */
    fun phaseFor(status: String?): AgentRunPhase {
        val normalized = status?.trim()?.lowercase().orEmpty()
        return when (normalized) {
            in QUEUED -> AgentRunPhase.QUEUED
            in RUNNING -> AgentRunPhase.RUNNING
            in WAITING_USER_ACTION -> AgentRunPhase.WAITING_USER_ACTION
            "completed" -> AgentRunPhase.COMPLETED
            "cancelled" -> AgentRunPhase.CANCELLED
            in RETRYABLE -> AgentRunPhase.RETRYABLE
            in NON_RETRYABLE_FAILURE -> AgentRunPhase.FAILED
            // Unknown or missing status: treat as a terminal, non-retryable
            // failure so the client never falsely reports success or keeps
            // polling forever (mirrors the backend's fail-closed rule).
            else -> AgentRunPhase.FAILED
        }
    }

    fun isTerminal(status: String?): Boolean = phaseFor(status).isTerminal

    fun isRetryable(status: String?): Boolean = phaseFor(status) == AgentRunPhase.RETRYABLE

    /** True when the run is blocked on the user (confirmation/device/input). */
    fun isWaitingForUser(status: String?): Boolean =
        phaseFor(status) == AgentRunPhase.WAITING_USER_ACTION
}
