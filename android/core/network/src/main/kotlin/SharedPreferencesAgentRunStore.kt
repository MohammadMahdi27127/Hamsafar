package app.hamsafar.android.core.network

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * SharedPreferences-backed [AgentRunStore] that survives process death.
 *
 * Each outstanding run is stored as a JSON blob keyed by the authenticated
 * account plus conversation id, so a pending run belonging to one account can
 * never be loaded by another (e.g. after sign-out or account switching). The
 * file name is intentionally distinct from other SharedPreferences files so it
 * is easy to wipe independently on sign-out.
 *
 * Thread safety: all mutations are serialized by [mutex]; reads are copy-on-
 * access through the shared-prefs snapshot so they never block writes.
 *
 * Production note: this store persists exactly ONE outstanding run per
 * conversation. A second accepted run for the same conversation replaces the
 * first, matching the backend's idempotency behavior (same client message id
 * → same run).
 */
class SharedPreferencesAgentRunStore(
    context: Context,
    private val ownerKeyProvider: () -> String? = { null },
) : AgentRunStore {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val mutex = Mutex()

    private fun namespace(): String = ownerKeyProvider() ?: PREAUTH_NAMESPACE

    private fun storageKey(conversationId: String): String =
        "${namespace()}::$conversationId"

    override suspend fun save(ref: AgentRunRef): Unit = mutex.withLock {
        val json = JSONObject().apply {
            put(KEY_RUN_ID, ref.runId ?: JSONObject.NULL)
            put(KEY_CONVERSATION_ID, ref.conversationId)
            put(KEY_CLIENT_MESSAGE_ID, ref.clientMessageId)
            if (ref.userMessageId != null) put(KEY_USER_MESSAGE_ID, ref.userMessageId)
            if (ref.messageText != null) put(KEY_MESSAGE_TEXT, ref.messageText)
            if (ref.lastKnownStatus != null) put(KEY_LAST_KNOWN_STATUS, ref.lastKnownStatus)
            if (ref.pendingInvocationId != null) put(KEY_PENDING_INVOCATION_ID, ref.pendingInvocationId)
            if (ref.confirmationId != null) put(KEY_CONFIRMATION_ID, ref.confirmationId)
            if (ref.boundInputHash != null) put(KEY_BOUND_INPUT_HASH, ref.boundInputHash)
            if (ref.confirmationSummary != null) put(KEY_CONFIRMATION_SUMMARY, ref.confirmationSummary)
        }.toString()
        prefs.edit().putString(storageKey(ref.conversationId), json).apply()
    }

    override suspend fun load(conversationId: String): AgentRunRef? {
        val raw = prefs.getString(storageKey(conversationId), null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            AgentRunRef(
                runId = if (json.isNull(KEY_RUN_ID)) null else json.optString(KEY_RUN_ID).takeIf { it.isNotBlank() },
                conversationId = json.getString(KEY_CONVERSATION_ID),
                clientMessageId = json.getString(KEY_CLIENT_MESSAGE_ID),
                userMessageId = json.optString(KEY_USER_MESSAGE_ID).takeIf { it.isNotBlank() },
                messageText = json.optString(KEY_MESSAGE_TEXT).takeIf { it.isNotBlank() },
                lastKnownStatus = json.optString(KEY_LAST_KNOWN_STATUS).takeIf { it.isNotBlank() },
                pendingInvocationId = json.optString(KEY_PENDING_INVOCATION_ID).takeIf { it.isNotBlank() },
                confirmationId = json.optString(KEY_CONFIRMATION_ID).takeIf { it.isNotBlank() },
                boundInputHash = json.optString(KEY_BOUND_INPUT_HASH).takeIf { it.isNotBlank() },
                confirmationSummary = json.optString(KEY_CONFIRMATION_SUMMARY).takeIf { it.isNotBlank() },
            )
        }.getOrNull()
    }

    override suspend fun clear(conversationId: String, runId: String?): Unit = mutex.withLock {
        // Only remove when the stored run id matches — avoids a TOCTOU race where
        // a new run was stored between a poll deciding to clear and the write.
        val existing = load(conversationId) ?: return@withLock
        if (existing.runId == runId) {
            prefs.edit().remove(storageKey(conversationId)).apply()
        }
    }

    override suspend fun listConversationIds(): List<String> {
        val prefix = "${namespace()}::"
        return prefs.all.keys
            .filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix) }
    }

    override suspend fun listRefs(): List<AgentRunRef> =
        listConversationIds().mapNotNull { load(it) }

    /** Clears only the currently selected account namespace. */
    override suspend fun clearAll(): Unit = clearForOwner(ownerKeyProvider())

    /** Clears a specific account namespace after an account switch/sign-out. */
    suspend fun clearForOwner(ownerKey: String?) = mutex.withLock {
        val prefix = "${ownerKey ?: PREAUTH_NAMESPACE}::"
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        editor.apply()
    }

    companion object {
        const val PREFS_NAME = "hamsafar_agent_runs"

        private const val PREAUTH_NAMESPACE = "preauth"

        private const val KEY_RUN_ID = "run_id"
        private const val KEY_CONVERSATION_ID = "conversation_id"
        private const val KEY_CLIENT_MESSAGE_ID = "client_message_id"
        private const val KEY_USER_MESSAGE_ID = "user_message_id"
        private const val KEY_MESSAGE_TEXT = "message_text"
        private const val KEY_LAST_KNOWN_STATUS = "last_known_status"
        private const val KEY_PENDING_INVOCATION_ID = "pending_invocation_id"
        private const val KEY_CONFIRMATION_ID = "confirmation_id"
        private const val KEY_BOUND_INPUT_HASH = "bound_input_hash"
        private const val KEY_CONFIRMATION_SUMMARY = "confirmation_summary"
    }
}
