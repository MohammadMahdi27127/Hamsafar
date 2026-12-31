package app.hamsafar.android.core.network

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Durable reference to a backend Agent run.
 *
 * Identifiers are the server's own (`run_id`, `conversation_id`,
 * `user_message_id`); `clientMessageId` is the idempotency key sent on
 * `POST /api/v1/agent/runs`, preserved across retries and restarts so a
 * restart never creates a duplicate run.
 *
 * **Pre-POST durability:** the record is written *before* the create request
 * is sent, with [runId] still null. If the process dies in the window between
 * the POST and its response, the record proves the request may already have
 * been accepted, so recovery re-submits with the same [clientMessageId]
 * (which the backend replays) instead of generating a new operation.
 *
 * When the run reaches `awaiting_confirmation`, `awaiting_device`, or
 * `needs_user_input`, the backend may also return an `invocation_id` and the
 * confirmation data required to resolve it. These are stored here so the
 * confirmation survives process death.
 */
data class AgentRunRef(
    /** Server run id; null while the create request may still be in flight. */
    val runId: String?,
    val conversationId: String,
    val clientMessageId: String,
    val userMessageId: String? = null,
    /**
     * The user message text for this run. Retained so a crash in the window
     * between POST submission and response can be replayed idempotently
     * without asking the UI for the text again. Local-only; never transmitted
     * in the clear beyond the original run request.
     */
    val messageText: String? = null,
    /** Last status observed by the client (server remains authoritative). */
    val lastKnownStatus: String? = null,
    /**
     * Invocation id for a pending confirmation or device action. Present only
     * when [lastKnownStatus] is `awaiting_confirmation` or `awaiting_device`.
     */
    val pendingInvocationId: String? = null,
    /** Confirmation id bound to [pendingInvocationId] when awaiting confirmation. */
    val confirmationId: String? = null,
    /** Input hash the client must echo back to confirm/reject the invocation. */
    val boundInputHash: String? = null,
    /** Human-readable summary of the pending action, when the backend supplies one. */
    val confirmationSummary: String? = null,
)

/**
 * Persistence boundary for outstanding Agent runs, keyed by conversation.
 *
 * Implementations must survive process death. The production implementation
 * is the SharedPreferences-backed store; tests use [InMemoryAgentRunStore].
 *
 * Records are scoped to the authenticated local account by the production
 * store so one account's pending run is never surfaced to another.
 */
interface AgentRunStore {
    suspend fun save(ref: AgentRunRef)

    /** Returns the outstanding run for [conversationId], or null. */
    suspend fun load(conversationId: String): AgentRunRef?

    /**
     * Removes the record only when it still refers to [runId]. [runId] may be
     * null (an unsent/pre-response submission); it only matches a record whose
     * run id is also null, so a completed run can never be evicted by a stale
     * caller holding the pre-POST reference.
     */
    suspend fun clear(conversationId: String, runId: String?)

    suspend fun listConversationIds(): List<String>

    /** Snapshot all refs for recovery scans, including pre-POST submissions. */
    suspend fun listRefs(): List<AgentRunRef> = listConversationIds().mapNotNull { load(it) }

    /** Removes every outstanding run in the current account scope. */
    suspend fun clearAll()
}

/** Process-lifetime store used in tests and when no Context is available. */
class InMemoryAgentRunStore : AgentRunStore {
    private val mutex = Mutex()
    private val runs = LinkedHashMap<String, AgentRunRef>()

    override suspend fun save(ref: AgentRunRef) {
        mutex.withLock { runs[ref.conversationId] = ref }
    }

    override suspend fun load(conversationId: String): AgentRunRef? =
        mutex.withLock { runs[conversationId] }

    override suspend fun clear(conversationId: String, runId: String?) {
        mutex.withLock {
            if (runs[conversationId]?.runId == runId) runs.remove(conversationId)
        }
    }

    override suspend fun listConversationIds(): List<String> =
        mutex.withLock { runs.keys.toList() }

    override suspend fun clearAll() {
        mutex.withLock { runs.clear() }
    }
}
