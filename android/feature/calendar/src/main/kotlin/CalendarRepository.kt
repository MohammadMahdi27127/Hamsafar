package app.hamsafar.android.feature.calendar

import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.HamsafarApiTransport

import java.util.UUID

/**
 * Google Calendar repository (Phase 6): thin, backend-mediated client.
 *
 * OAuth custody lives entirely on the backend: this client only
 * (1) fetches the authorization URL, (2) hands it to the system browser,
 * and (3) posts the returned code+state to the backend callback. No
 * token ever reaches the device, and no redirect URI is configured
 * here — which browser/Custom-Tab flow returns the code depends on the
 * B-08 application identity + the B-06 OAuth project registration
 * (architect decisions, deliberately not invented).
 *
 * Connecting requests the read-only scope only. Write access requires
 * the explicit [enableWrite] reauthorization; the server flips
 * write_enabled only when Google actually grants the write scope.
 * Conflicts and external deletions are surfaced as records for an
 * explicit user decision — nothing is overwritten or deleted silently.
 */
class CalendarRepository(
    private val transport: HamsafarApiTransport,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
) {
    suspend fun listConnections(): AppResult<List<CalendarConnection>> =
        request("GET", "/api/v1/calendar/connections") { body ->
            items(body).map { connectionFrom(it) }
        }

    /** Returns the authorization URL for the caller to open. */
    suspend fun beginConnect(loginHint: String? = null): AppResult<String> {
        val body = buildMap<String, Any?> {
            val hint = loginHint?.trim()?.takeIf { it.isNotEmpty() }
            if (hint != null) put("login_hint", hint)
        }
        return request("POST", "/api/v1/calendar/oauth/start", body) { parsed ->
            parsed["authorization_url"] as? String
                ?: throw IllegalStateException("missing authorization_url")
        }
    }

    suspend fun completeConnect(code: String, state: String): AppResult<CalendarConnection> =
        request(
            "POST", "/api/v1/calendar/oauth/callback",
            mapOf("code" to code, "state" to state),
        ) { body -> connectionFrom(body) }

    /** Explicit write opt-in: authorization URL for re-consent. */
    suspend fun beginEnableWrite(connectionId: String): AppResult<String> =
        request(
            "POST", "/api/v1/calendar/connections/$connectionId/enable-write",
            emptyMap(),
        ) { body ->
            body["authorization_url"] as? String
                ?: throw IllegalStateException("missing authorization_url")
        }

    suspend fun disconnect(connectionId: String): AppResult<CalendarConnection> =
        request(
            "POST", "/api/v1/calendar/connections/$connectionId/disconnect",
            emptyMap(),
            idempotencyKey = idFactory(),
        ) { body -> connectionFrom(body) }

    suspend fun listCalendars(connectionId: String): AppResult<List<GoogleCalendarOption>> =
        request("GET", "/api/v1/calendar/connections/$connectionId/calendars") { body ->
            items(body).map { item ->
                GoogleCalendarOption(
                    id = item["id"] as String,
                    summary = item["summary"] as? String,
                    primary = item["primary"] == true,
                    selected = item["selected"] == true,
                )
            }
        }

    suspend fun selectCalendar(
        connectionId: String,
        calendarId: String,
    ): AppResult<CalendarConnection> =
        request(
            "POST", "/api/v1/calendar/connections/$connectionId/calendars/select",
            mapOf("calendar_id" to calendarId),
        ) { body -> connectionFrom(body) }

    /** Trigger a durable sync. The backend accepts the work (HTTP 202)
     *  with a real worker job id; the outcome is read back from the
     *  connection/records endpoints as the job progresses. */
    suspend fun syncNow(connectionId: String): AppResult<CalendarSyncQueued> =
        request(
            "POST", "/api/v1/calendar/connections/$connectionId/sync",
            emptyMap(),
            idempotencyKey = idFactory(),
        ) { body ->
            CalendarSyncQueued(
                connectionId = body["connection_id"] as? String ?: connectionId,
                jobId = body["job_id"] as? String ?: "",
                status = body["status"] as? String ?: "pending",
                created = body["created"] == true,
            )
        }

    suspend fun listRecords(
        connectionId: String,
        status: String? = null,
    ): AppResult<List<CalendarSyncRecordOut>> {
        val path = "/api/v1/calendar/connections/$connectionId/records" +
            (status?.let { "?status=$it" } ?: "")
        return request("GET", path) { body ->
            items(body).map { item ->
                CalendarSyncRecordOut(
                    id = item["id"] as String,
                    taskId = item["task_id"] as? String,
                    remoteEventId = item["remote_event_id"] as? String,
                    direction = item["direction"] as? String ?: "",
                    status = CalendarRecordStatus.fromWire(item["status"] as? String),
                    errorCode = item["error_code"] as? String,
                )
            }
        }
    }

    suspend fun resolveRecord(
        connectionId: String,
        recordId: String,
        resolution: CalendarResolution,
    ): AppResult<CalendarSyncRecordOut> =
        request(
            "POST",
            "/api/v1/calendar/connections/$connectionId/records/$recordId/resolve",
            mapOf("action" to resolution.wire),
            idempotencyKey = idFactory(),
        ) { body ->
            CalendarSyncRecordOut(
                id = body["id"] as String,
                taskId = body["task_id"] as? String,
                remoteEventId = body["remote_event_id"] as? String,
                direction = body["direction"] as? String ?: "",
                status = CalendarRecordStatus.fromWire(body["status"] as? String),
                errorCode = body["error_code"] as? String,
            )
        }

    // -- plumbing -------------------------------------------------------------

    private suspend fun <T> request(
        method: String,
        path: String,
        body: Map<String, Any?>? = null,
        idempotencyKey: String? = null,
        parse: (Map<String, Any?>) -> T,
    ): AppResult<T> {
        val headers = if (idempotencyKey != null) {
            mapOf("Idempotency-Key" to idempotencyKey)
        } else {
            emptyMap()
        }
        val response = transport.execute(
            ApiRequest(
                method = method,
                path = path,
                headers = headers,
                bodyJson = body?.let { CalendarJson.write(it) },
            )
        )
        return when (response) {
            is AppResult.Failure -> response
            is AppResult.Success -> {
                val http = response.value
                val parsed = CalendarJson.readObject(http.bodyJson)
                if (http.statusCode !in 200..299 || parsed == null) {
                    val code = parsed?.get("code") as? String ?: "HTTP_${http.statusCode}"
                    val message = parsed?.get("message") as? String
                        ?: "calendar request failed"
                    val retryable = parsed?.get("retryable") == true ||
                        http.statusCode == 429 || http.statusCode >= 500
                    AppResult.Failure(AppError(code, message, retryable))
                } else {
                    try {
                        AppResult.Success(parse(parsed))
                    } catch (e: Exception) {
                        AppResult.Failure(
                            AppError("PROTOCOL_ERROR", "unexpected calendar response shape")
                        )
                    }
                }
            }
        }
    }

    private fun items(body: Map<String, Any?>): List<Map<String, Any?>> {
        val raw = body["items"] as? List<*> ?: return emptyList()
        return raw.filterIsInstance<Map<String, Any?>>()
    }

    private fun connectionFrom(body: Map<String, Any?>): CalendarConnection {
        val capabilities = body["capabilities"] as? Map<*, *>
        return CalendarConnection(
            id = body["id"] as String,
            provider = body["provider"] as? String ?: "google",
            status = CalendarConnectionStatus.fromWire(body["status"] as? String),
            grantedScopes = (body["granted_scopes"] as? List<*>)
                ?.filterIsInstance<String>() ?: emptyList(),
            connectedAtEpochMs = (body["connected_at"] as? String)?.let { parseIsoToEpochMs(it) },
            calendarId = body["calendar_id"] as? String,
            writeEnabled = body["write_enabled"] == true,
            accountEmail = (body["account_email"] as? String)?.takeIf { it.isNotBlank() },
            syncStatus = (body["sync_status"] as? String)?.takeIf { it.isNotBlank() } ?: "idle",
            lastSyncedAtIso = (body["last_synced_at"] as? String)?.takeIf { it.isNotBlank() },
            lastErrorCode = (body["last_error_code"] as? String)?.takeIf { it.isNotBlank() },
            serverCanRead = capabilities?.get("read") as? Boolean,
            serverCanWrite = capabilities?.get("write") as? Boolean,
        )
    }

    /** RFC3339 -> epoch ms without java.time (minSdk-safe); null on failure. */
    private fun parseIsoToEpochMs(value: String): Long? {
        // Backend emits offset-aware ISO-8601; conversion happens in the
        // presentation layer when java.time is available (desugaring is
        // a B-08 build decision). Keep the raw parse best-effort here.
        return try {
            val dt = value
            val date = dt.substring(0, 10).split("-").map { it.toInt() }
            val timePart = dt.substring(11)
            val offsetIdx = timePart.indexOfAny(charArrayOf('Z', '+', '-'), 1)
            val time = timePart.substring(0, if (offsetIdx < 0) timePart.length else offsetIdx)
                .split(":").map { it.toInt() }
            val epochDay = daysFromCivil(date[0], date[1], date[2])
            var ms = (((epochDay * 24 + time.getOrElse(0) { 0 }) * 60 +
                time.getOrElse(1) { 0 }) * 60 + time.getOrElse(2) { 0 }) * 1000L
            val offsetMinutes = when {
                offsetIdx < 0 || timePart[offsetIdx] == 'Z' -> 0
                else -> {
                    val sign = if (timePart[offsetIdx] == '+') 1 else -1
                    val rest = timePart.substring(offsetIdx + 1).split(":")
                    sign * ((rest[0].toIntOrNull() ?: 0) * 60 + (rest.getOrNull(1)?.toIntOrNull() ?: 0))
                }
            }
            ms - offsetMinutes * 60_000L
        } catch (e: Exception) {
            null
        }
    }

    private fun daysFromCivil(yearIn: Int, month: Int, day: Int): Long {
        // Howard Hinnant's days_from_civil (days since 1970-01-01).
        val year = if (month <= 2) yearIn - 1 else yearIn
        val era = Math.floorDiv(year, 400)
        val yoe = year - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }
}
