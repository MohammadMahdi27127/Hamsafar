package app.hamsafar.android.core.network

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Durable reference to a backend-created Agent run.
 *
 * Identifiers are the server's own (`run_id`, `conversation_id`,
 * `user_message_id`); `clientMessageId` is the idempotency key sent on
 * `POST /api/v1/agent/runs`, preserved across retries and restarts so a
 * restart never creates a duplicate run.
 *
 * When the run reaches `awaiting_confirmation` or `awaiting_device`, the
 * backend also returns an `invocation_id` that is required to confirm or
 * reject the pending tool invocation. This is stored here so confirmation
 * survives process death.
 */
data class AgentRunRef(
    val runId: String,
    val conversationId: String,
    val clientMessageId: String,
    val userMessageId: String? = null,
    /** Last status observed by the client (server remains authoritative). */
    val lastKnownStatus: String? = null,
    /**
     * Invocation id for a pending confirmation or device action. Present only
     * when [lastKnownStatus] is `awaiting_confirmation` or `awaiting_device`.
     */
    val pendingInvocationId: String? = null,
)

/**
 * Persistence boundary for outstanding Agent runs, keyed by conversation.
 *
 * Implementations must survive process death. The production implementation
 * is the SharedPreferences-backed store; tests use [InMemoryAgentRunStore].
 */
interface AgentRunStore {
    suspend fun save(ref: AgentRunRef)

    /** Returns the outstanding run for [conversationId], or null. */
    suspend fun load(conversationId: String): AgentRunRef?

    /** Removes the record only when it still refers to [runId]. */
    suspend fun clear(conversationId: String, runId: String)

    suspend fun listConversationIds(): List<String>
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

    override suspend fun clear(conversationId: String, runId: String) {
        mutex.withLock {
            if (runs[conversationId]?.runId == runId) runs.remove(conversationId)
        }
    }

    override suspend fun listConversationIds(): List<String> =
        mutex.withLock { runs.keys.toList() }
}
