package app.hamsafar.android.feature.calendar

/**
 * Google Calendar client models (Phase 6).
 *
 * Mirrors the backend CalendarConnection wire shape
 * (OPENAPI CalendarConnection + additive calendar_id / write_enabled).
 * Token material NEVER exists on the client: OAuth tokens are issued
 * to, encrypted by, and used only by the backend.
 */

enum class CalendarConnectionStatus(val wire: String) {
    CONNECTED("connected"), EXPIRED("expired"),
    REVOKED("revoked"), ERROR("error"), UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String?): CalendarConnectionStatus =
            entries.firstOrNull { it.wire == value } ?: UNKNOWN
    }
}

enum class CalendarRecordStatus(val wire: String) {
    PENDING("pending"), SYNCED("synced"), CONFLICT("conflict"),
    FAILED("failed"), DELETED("deleted"), UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String?): CalendarRecordStatus =
            entries.firstOrNull { it.wire == value } ?: UNKNOWN
    }
}

/** User decisions on a conflicted / externally-deleted sync record. */
enum class CalendarResolution(val wire: String) {
    KEEP_LOCAL("keep_local"), KEEP_REMOTE("keep_remote"),
    DELETE_LOCAL("delete_local"), KEEP_DELETED("keep_deleted");
}

data class CalendarConnection(
    val id: String,
    val provider: String,
    val status: CalendarConnectionStatus,
    val grantedScopes: List<String>,
    val connectedAtEpochMs: Long?,
    val calendarId: String?,
    /** True only after the user explicitly opted in AND Google granted
     *  the write scope on reauthorization. */
    val writeEnabled: Boolean,
    /** Google-verified email returned by the backend (never user-entered hint). */
    val accountEmail: String? = null,
    val syncStatus: String = "idle",
    val lastSyncedAtIso: String? = null,
    val lastErrorCode: String? = null,
    val serverCanRead: Boolean? = null,
    val serverCanWrite: Boolean? = null,
) {
    val canRead: Boolean
        get() = serverCanRead ?: (
            status == CalendarConnectionStatus.CONNECTED &&
                grantedScopes.any {
                    it == "https://www.googleapis.com/auth/calendar.readonly" ||
                        it == "https://www.googleapis.com/auth/calendar"
                }
            )

    val canWrite: Boolean
        get() = serverCanWrite ?: (
            status == CalendarConnectionStatus.CONNECTED &&
                writeEnabled &&
                grantedScopes.any { it == "https://www.googleapis.com/auth/calendar" }
            )
}

data class GoogleCalendarOption(
    val id: String,
    val summary: String?,
    val primary: Boolean,
    val selected: Boolean,
)

/** One Task <-> Google event mapping as the backend reports it. A
 *  DELETED record with errorCode "external_deleted" means the event was
 *  deleted remotely and the local Task is preserved pending the user's
 *  decision (never auto-deleted). */
data class CalendarSyncRecordOut(
    val id: String,
    val taskId: String?,
    val remoteEventId: String?,
    val direction: String,
    val status: CalendarRecordStatus,
    val errorCode: String?,
)

data class CalendarSyncOutcome(
    val connectionId: String,
    val inboundCreated: Int,
    val inboundUpdated: Int,
    val externalDeletions: Int,
    val conflicts: Int,
    val pushed: Int,
    val failed: Int,
    val writeBlocked: Boolean,
    val status: String,
    val errorCode: String?,
)

/** Durable sync acknowledgement (HTTP 202): the backend enqueued a real
 *  worker job; the client polls connection/records for the outcome. */
data class CalendarSyncQueued(
    val connectionId: String,
    val jobId: String,
    val status: String,
    val created: Boolean,
)
