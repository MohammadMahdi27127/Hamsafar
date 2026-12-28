package app.hamsafar.android.google

import java.net.URI
import java.net.URLDecoder
import java.util.UUID

enum class GoogleIntegrationProvider(val wire: String, val labelFa: String) {
    CALENDAR("calendar", "تقویم گوگل"),
    GMAIL("gmail", "جیمیل");

    companion object {
        fun fromWire(value: String?): GoogleIntegrationProvider? =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) }
    }
}

enum class OAuthReturnStatus(val wire: String) {
    CONNECTED("connected"),
    CANCELLED("cancelled"),
    ACCOUNT_MISMATCH("account_mismatch"),
    ERROR("error");

    companion object {
        fun fromWire(value: String?): OAuthReturnStatus =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: ERROR
    }
}

/**
 * Parsed return event from `hamsafar://oauth/callback`.
 *
 * SECURITY: this object carries ONLY safe status metadata — never tokens,
 * authorization codes, or OAuth state. It is NEVER treated as proof that a
 * connection exists; the controller always verifies against the backend API.
 */
data class OAuthCallbackEvent(
    val eventId: String,
    val provider: GoogleIntegrationProvider,
    val status: OAuthReturnStatus,
    val correlationId: String?,
)

object OAuthCallbackParser {
    private const val EXPECTED_SCHEME = "hamsafar"
    private const val EXPECTED_HOST = "oauth"
    private const val EXPECTED_PATH = "/callback"

    fun parseUri(rawUri: String?, eventId: String = UUID.randomUUID().toString()): OAuthCallbackEvent? {
        if (rawUri.isNullOrBlank()) return null
        val uri = runCatching { URI(rawUri) }.getOrNull() ?: return null
        if (!EXPECTED_SCHEME.equals(uri.scheme, ignoreCase = true)) return null
        if (!EXPECTED_HOST.equals(uri.host, ignoreCase = true)) return null
        if (uri.path != EXPECTED_PATH) return null

        val params = parseQuery(uri.rawQuery)
        val provider = GoogleIntegrationProvider.fromWire(params["provider"]) ?: return null
        val status = OAuthReturnStatus.fromWire(params["status"])
        val correlation = params["correlation"]?.trim()?.takeIf { it.isNotEmpty() && it.length <= 200 }
        return OAuthCallbackEvent(
            eventId = eventId,
            provider = provider,
            status = status,
            correlationId = correlation,
        )
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
            val rawValue = if (idx >= 0) pair.substring(idx + 1) else ""
            val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrDefault(rawKey)
            val value = runCatching { URLDecoder.decode(rawValue, "UTF-8") }.getOrDefault(rawValue)
            if (key.isNotEmpty() && !result.containsKey(key)) {
                result[key] = value
            }
        }
        return result
    }
}
