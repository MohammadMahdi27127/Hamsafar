package app.hamsafar.android.google

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.HamsafarApiTransport
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

enum class GmailConnectionStatus(val wire: String) {
    CONNECTED("connected"),
    EXPIRED("expired"),
    REVOKED("revoked"),
    ERROR("error"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String?): GmailConnectionStatus =
            entries.firstOrNull { it.wire == value } ?: UNKNOWN
    }
}

data class GmailConnection(
    val id: String,
    val provider: String,
    val status: GmailConnectionStatus,
    val accountEmail: String?,
    val grantedScopes: List<String>,
    val connectedAtIso: String?,
    val historyId: String?,
    val lastSyncedAtIso: String?,
    val lastErrorCode: String?,
    val syncStatus: String,
    val writeEnabled: Boolean,
    val canRead: Boolean,
    val canWrite: Boolean,
    val canSend: Boolean = false,
)

data class GmailSyncQueued(
    val jobId: String,
    val status: String,
    val created: Boolean,
)

/**
 * Backend-mediated Gmail client over the shared authenticated transport.
 *
 * OAuth tokens and client secrets stay exclusively on the backend. This
 * client never handles raw Gmail tokens or uploads Android SMS data.
 */
class GmailRepository(
    private val transport: HamsafarApiTransport,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
) {
    suspend fun listConnections(): AppResult<List<GmailConnection>> =
        executeJson("GET", "/api/v1/gmail/connections") { json ->
            val items = json.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    add(parseConnection(item))
                }
            }
        }

    suspend fun beginConnect(loginHint: String? = null): AppResult<String> {
        val body = JSONObject().apply {
            val hint = loginHint?.trim()?.takeIf { it.isNotEmpty() }
            if (hint != null) put("login_hint", hint)
        }.toString()
        return executeJson("POST", "/api/v1/gmail/oauth/start", body) { json ->
            json.optString("authorization_url").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("missing authorization_url")
        }
    }

    suspend fun beginEnableWrite(connectionId: String): AppResult<String> =
        executeJson(
            "POST",
            "/api/v1/gmail/connections/$connectionId/enable-write",
            "{}",
        ) { json ->
            json.optString("authorization_url").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("missing authorization_url")
        }

    suspend fun disconnect(connectionId: String): AppResult<GmailConnection> =
        executeJson(
            "POST",
            "/api/v1/gmail/connections/$connectionId/disconnect",
            "{}",
            headers = mapOf("Idempotency-Key" to idFactory()),
        ) { json -> parseConnection(json) }

    suspend fun syncNow(connectionId: String): AppResult<GmailSyncQueued> =
        executeJson(
            "POST",
            "/api/v1/gmail/connections/$connectionId/sync",
            "{}",
            headers = mapOf("Idempotency-Key" to idFactory()),
        ) { json ->
            GmailSyncQueued(
                jobId = json.optString("job_id"),
                status = json.optString("status").ifBlank { "pending" },
                created = json.optBoolean("created", false),
            )
        }

    private suspend fun <T> executeJson(
        method: String,
        path: String,
        bodyJson: String? = null,
        headers: Map<String, String> = emptyMap(),
        parse: (JSONObject) -> T,
    ): AppResult<T> {
        val finalHeaders = if (bodyJson != null) {
            headers + ("Content-Type" to "application/json")
        } else {
            headers
        }
        return when (val result = transport.execute(ApiRequest(method, path, finalHeaders, bodyJson))) {
            is AppResult.Failure -> result
            is AppResult.Success -> {
                val http = result.value
                val parsed = runCatching {
                    JSONObject(http.bodyJson.orEmpty())
                }.getOrNull()
                if (http.statusCode !in 200..299 || parsed == null) {
                    val err = parsed?.optJSONObject("error")
                    val code = err?.optString("code")?.takeIf { it.isNotBlank() }
                        ?: parsed?.optString("code")?.takeIf { it.isNotBlank() }
                        ?: "HTTP_${http.statusCode}"
                    val message = err?.optString("message")?.takeIf { it.isNotBlank() }
                        ?: parsed?.optString("message")?.takeIf { it.isNotBlank() }
                        ?: "درخواست جیمیل ناموفق بود (${http.statusCode})."
                    val retryable = err?.optBoolean("retryable", false) == true ||
                        http.statusCode == 429 || http.statusCode >= 500
                    AppResult.Failure(AppError(code, message, retryable))
                } else {
                    try {
                        AppResult.Success(parse(parsed))
                    } catch (_: Exception) {
                        AppResult.Failure(AppError("PROTOCOL_ERROR", "پاسخ جیمیل نامعتبر بود."))
                    }
                }
            }
        }
    }

    private fun parseConnection(json: JSONObject): GmailConnection {
        val scopesArray = json.optJSONArray("granted_scopes") ?: JSONArray()
        val scopes = buildList {
            for (i in 0 until scopesArray.length()) {
                scopesArray.optString(i).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        val status = GmailConnectionStatus.fromWire(json.optString("status"))
        val writeEnabled = json.optBoolean("write_enabled", false)
        val caps = json.optJSONObject("capabilities")
        val canRead = caps?.optBoolean("read") ?: (
            status == GmailConnectionStatus.CONNECTED &&
                scopes.any { it == SCOPE_GMAIL_READONLY || it == SCOPE_GMAIL_MODIFY }
            )
        val canWrite = caps?.optBoolean("write") ?: (
            status == GmailConnectionStatus.CONNECTED &&
                writeEnabled &&
                scopes.any { it == SCOPE_GMAIL_MODIFY }
            )
        return GmailConnection(
            id = json.getString("id"),
            provider = json.optString("provider").ifBlank { "gmail" },
            status = status,
            accountEmail = json.optString("account_email").takeIf { it.isNotBlank() && it != "null" },
            grantedScopes = scopes,
            connectedAtIso = json.optString("connected_at").takeIf { it.isNotBlank() && it != "null" },
            historyId = json.optString("history_id").takeIf { it.isNotBlank() && it != "null" },
            lastSyncedAtIso = json.optString("last_synced_at").takeIf { it.isNotBlank() && it != "null" },
            lastErrorCode = json.optString("last_error_code").takeIf { it.isNotBlank() && it != "null" },
            syncStatus = json.optString("sync_status").takeIf { it.isNotBlank() && it != "null" } ?: "idle",
            writeEnabled = writeEnabled,
            canRead = canRead,
            canWrite = canWrite,
            canSend = false,
        )
    }

    companion object {
        const val SCOPE_GMAIL_READONLY = "https://www.googleapis.com/auth/gmail.readonly"
        const val SCOPE_GMAIL_MODIFY = "https://www.googleapis.com/auth/gmail.modify"
    }
}
