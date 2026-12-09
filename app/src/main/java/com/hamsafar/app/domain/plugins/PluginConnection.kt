package com.hamsafar.app.domain.plugins

/** State stored by Hamsafar; authentication cookies remain inside the provider's WebView profile. */
enum class PluginConnectionStatus {
    DISCONNECTED,
    LOGIN_PENDING,
    USER_ACKNOWLEDGED
}

data class PluginConnectionRecord(
    val pluginId: String,
    val status: PluginConnectionStatus,
    val lastActivityAtMillis: Long
)

interface PluginConnectionRepository {
    suspend fun get(pluginId: String): PluginConnectionRecord?
    suspend fun save(record: PluginConnectionRecord)
    suspend fun clear(pluginId: String)
}

object PluginSessionPolicy {
    const val IDLE_TIMEOUT_MILLIS: Long = 7L * 24L * 60L * 60L * 1000L

    /** Clock rollback is treated as expiry to avoid extending a session by changing device time. */
    fun isExpired(lastActivityAtMillis: Long, nowMillis: Long): Boolean =
        lastActivityAtMillis <= 0L || nowMillis < lastActivityAtMillis ||
            nowMillis - lastActivityAtMillis >= IDLE_TIMEOUT_MILLIS
}
