package app.hamsafar.android.core.network

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * SharedPreferences-backed [AgentRunStore] that survives process death.
 *
 * Each outstanding run is stored as a JSON blob keyed by conversation id.
 * The file name is intentionally distinct from other SharedPreferences files
 * so it is easy to wipe independently (e.g. on sign-out).
 *
 * Thread safety: all mutations are serialized by [mutex]; reads are copy-on-
 * access through the shared-prefs snapshot so they never block writes.
 *
 * Production note: this store persists exactly ONE outstanding run per
 * conversation. A second accepted run for the same conversation replaces
 * the first, matching the backend's idempotency behavior (same client
 * message id → same run).
 */
class SharedPreferencesAgentRunStore(context: Context) : AgentRunStore {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val mutex = Mutex()

    override suspend fun save(ref: AgentRunRef): Unit = mutex.withLock {
        val json = JSONObject().apply {
            put(KEY_RUN_ID, ref.runId)
            put(KEY_CONVERSATION_ID, ref.conversationId)
            put(KEY_CLIENT_MESSAGE_ID, ref.clientMessageId)
            if (ref.userMessageId != null) put(KEY_USER_MESSAGE_ID, ref.userMessageId)
            if (ref.lastKnownStatus != null) put(KEY_LAST_KNOWN_STATUS, ref.lastKnownStatus)
            if (ref.pendingInvocationId != null) put(KEY_PENDING_INVOCATION_ID, ref.pendingInvocationId)
        }.toString()
        prefs.edit().putString(ref.conversationId, json).apply()
    }

    override suspend fun load(conversationId: String): AgentRunRef? {
        val raw = prefs.getString(conversationId, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            AgentRunRef(
                runId = json.getString(KEY_RUN_ID),
                conversationId = json.getString(KEY_CONVERSATION_ID),
                clientMessageId = json.getString(KEY_CLIENT_MESSAGE_ID),
                userMessageId = json.optString(KEY_USER_MESSAGE_ID).takeIf { it.isNotBlank() },
                lastKnownStatus = json.optString(KEY_LAST_KNOWN_STATUS).takeIf { it.isNotBlank() },
                pendingInvocationId = json.optString(KEY_PENDING_INVOCATION_ID).takeIf { it.isNotBlank() },
            )
        }.getOrNull()
    }

    override suspend fun clear(conversationId: String, runId: String): Unit = mutex.withLock {
        // Only remove when the stored run id matches — avoids a TOCTOU race where
        // a new run was stored between a poll deciding to clear and the write.
        val existing = load(conversationId) ?: return@withLock
        if (existing.runId == runId) {
            prefs.edit().remove(conversationId).apply()
        }
    }

    override suspend fun listConversationIds(): List<String> {
        return prefs.all.keys.toList()
    }

    companion object {
        const val PREFS_NAME = "hamsafar_agent_runs"

        private const val KEY_RUN_ID = "run_id"
        private const val KEY_CONVERSATION_ID = "conversation_id"
        private const val KEY_CLIENT_MESSAGE_ID = "client_message_id"
        private const val KEY_USER_MESSAGE_ID = "user_message_id"
        private const val KEY_LAST_KNOWN_STATUS = "last_known_status"
        private const val KEY_PENDING_INVOCATION_ID = "pending_invocation_id"
    }
}
