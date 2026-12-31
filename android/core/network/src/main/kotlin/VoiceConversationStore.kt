package app.hamsafar.android.core.network

import android.content.Context

/**
 * Durable identity of the conversation used by Voice Companion.
 *
 * This is deliberately separate from [AgentRunStore]: an active conversation
 * remains active after a run completes, while an AgentRunRef is removed once
 * its result is durably read. Implementations must scope the value to the
 * authenticated account so a process restart or account switch cannot expose
 * another account's voice context.
 */
interface VoiceConversationStore {
    fun load(): String?
    fun save(conversationId: String)
    fun clear()
}

/** In-memory implementation for JVM tests and non-persistent callers. */
class InMemoryVoiceConversationStore(initial: String? = null) : VoiceConversationStore {
    private var value: String? = initial

    override fun load(): String? = value

    override fun save(conversationId: String) {
        value = conversationId.takeIf { it.isNotBlank() }
    }

    override fun clear() {
        value = null
    }
}

/** SharedPreferences implementation with the same account namespace policy as AgentRunStore. */
class SharedPreferencesVoiceConversationStore(
    context: Context,
    private val ownerKeyProvider: () -> String? = { null },
) : VoiceConversationStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(): String = "${ownerKeyProvider() ?: PREAUTH_NAMESPACE}::$ACTIVE_KEY"

    override fun load(): String? = prefs.getString(key(), null)?.takeIf { it.isNotBlank() }

    override fun save(conversationId: String) {
        val clean = conversationId.trim()
        if (clean.isBlank()) return
        prefs.edit().putString(key(), clean).apply()
    }

    override fun clear() {
        prefs.edit().remove(key()).apply()
    }

    companion object {
        const val PREFS_NAME = "hamsafar_voice_conversation"
        private const val PREAUTH_NAMESPACE = "preauth"
        private const val ACTIVE_KEY = "active_conversation_id"
    }
}