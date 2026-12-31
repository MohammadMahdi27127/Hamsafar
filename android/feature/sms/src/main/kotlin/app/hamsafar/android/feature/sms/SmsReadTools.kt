package app.hamsafar.android.feature.sms

import android.content.Context
import android.provider.Telephony
import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.permissions.AndroidToolPermissionIds
import app.hamsafar.android.core.toolapi.LocalToolExecutor
import app.hamsafar.android.core.toolapi.LocalToolManifest
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import app.hamsafar.android.core.toolapi.LocalToolRisk
import org.json.JSONArray
import org.json.JSONObject

/** One inbox message as read locally; never persisted by this path. */
data class SmsInboxMessage(
    val sender: String,
    val receivedAtEpochMs: Long,
    val body: String,
)

/**
 * Typed outcome of one bounded inbox read. An empty inbox and a failed query
 * are structurally different results and must never be conflated: a provider
 * failure can never be answered as ``exists=false``.
 */
sealed interface SmsInboxReadResult {
    /** The provider answered; zero rows is a valid empty result. */
    data class Success(val messages: List<SmsInboxMessage>) : SmsInboxReadResult

    /** The OS permission was missing/revoked at read time. */
    data object PermissionDenied : SmsInboxReadResult

    /** Provider/cursor unavailable, malformed or failing — not "no messages". */
    data object QueryUnavailable : SmsInboxReadResult
}

/**
 * Read-only boundary over the platform SMS inbox. Implementations must be a
 * single bounded read per call: no caching, no background scanning, no logs
 * and no upload of message content.
 */
interface SmsInboxSource {
    /** Newest-first inbox messages, capped at [scanLimit]. */
    fun readRecent(scanLimit: Int): SmsInboxReadResult
}

/**
 * Android SMS-provider reader. Requires READ_SMS (enforced by the tool
 * runtime before execution and re-checked by the platform here).
 *
 * Every failure mode maps to a typed result: a null cursor, missing required
 * columns or a cursor/provider exception is [SmsInboxReadResult.QueryUnavailable]
 * (an execution failure), never an empty inbox.
 */
class ContentResolverSmsInboxSource(context: Context) : SmsInboxSource {
    private val resolver = context.applicationContext.contentResolver

    override fun readRecent(scanLimit: Int): SmsInboxReadResult {
        if (scanLimit <= 0) return SmsInboxReadResult.Success(emptyList())
        val columns = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.BODY)
        val cursor = try {
            resolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                columns,
                null,
                null,
                "${Telephony.Sms.DATE} DESC",
            )
        } catch (_: SecurityException) {
            return SmsInboxReadResult.PermissionDenied
        } catch (_: Exception) {
            return SmsInboxReadResult.QueryUnavailable
        } ?: return SmsInboxReadResult.QueryUnavailable

        return try {
            cursor.use { openCursor ->
                val addressIndex = openCursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val dateIndex = openCursor.getColumnIndex(Telephony.Sms.DATE)
                val bodyIndex = openCursor.getColumnIndex(Telephony.Sms.BODY)
                if (addressIndex < 0 || dateIndex < 0 || bodyIndex < 0) {
                    // A provider that cannot answer with the documented columns
                    // is unavailable for this query; it is not an empty inbox.
                    return SmsInboxReadResult.QueryUnavailable
                }
                val messages = ArrayList<SmsInboxMessage>(minOf(scanLimit, 64))
                while (openCursor.moveToNext() && messages.size < scanLimit) {
                    messages.add(
                        SmsInboxMessage(
                            sender = openCursor.getString(addressIndex).orEmpty(),
                            receivedAtEpochMs = openCursor.getLong(dateIndex),
                            body = openCursor.getString(bodyIndex).orEmpty(),
                        ),
                    )
                }
                SmsInboxReadResult.Success(messages)
            }
        } catch (_: SecurityException) {
            // Revoked between the runtime gate and the read.
            SmsInboxReadResult.PermissionDenied
        } catch (_: Exception) {
            SmsInboxReadResult.QueryUnavailable
        }
    }
}

/**
 * Android-side executor for the Central Agent `sms.read_messages` tool
 * (local-first SMS retrieval, Phase 3; reliability + contract parity Phase 4).
 *
 * Privacy contract (mirrors the backend manifest and is enforced here):
 * - `exists` answers a yes/no question and returns no message content;
 * - `latest`/`list` return at most a small bounded page of truncated snippets;
 * - one bounded scan per invocation; nothing is stored, logged or uploaded;
 * - the OS permission ([AndroidToolPermissionIds.SMS_READ]) is an independent
 *   gate owned by :core:tool-runtime and surfaced as PERMISSION_REQUIRED.
 *
 * Input validation mirrors the backend manifest exactly (types, bounds,
 * allowed keys) so the same payload can never mean two different things.
 */
class SmsReadTools(
    private val source: SmsInboxSource,
    private val clockIso: () -> String,
    private val nowEpochMs: () -> Long = { System.currentTimeMillis() },
) {

    fun executors(): List<LocalToolExecutor> = listOf(ReadMessagesExecutor())

    inner class ReadMessagesExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = TOOL_ID,
            schemaVersion = SCHEMA_VERSION,
            titleKey = "sms_tool_read_messages_title",
            descriptionKey = "sms_tool_read_messages_desc",
            requiresConfirmation = false,
            permissionIds = setOf(AndroidToolPermissionIds.SMS_READ),
            risk = LocalToolRisk.READ_ONLY,
            idempotent = true,
            timeoutMs = 30_000L,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val payload = runCatching {
                JSONObject(request.payloadJson.ifBlank { "{}" })
            }.getOrElse {
                return invalid("payload must be a JSON object")
            }

            val keys = payload.keys().asSequence().toList()
            if (keys.any { it !in KNOWN_KEYS }) {
                return invalid("payload contains an unknown field")
            }
            if (payload.has("mode") && payload.isNull("mode")) return invalid("mode must be a string")
            val modeValue = payload.opt("mode")
            if (modeValue != null && modeValue !is String) return invalid("mode must be a string")
            val mode = (modeValue as? String) ?: MODE_EXISTS
            if (mode !in MODES) return invalid("mode must be one of $MODES")

            val sinceHours = when (val raw = payload.opt("since_hours")) {
                null -> DEFAULT_SINCE_HOURS
                is Int -> raw
                is Long -> if (raw in 1..MAX_SINCE_HOURS.toLong()) raw.toInt()
                else return invalid("since_hours must be between 1 and $MAX_SINCE_HOURS")
                else -> return invalid("since_hours must be an integer")
            }
            if (sinceHours < 1 || sinceHours > MAX_SINCE_HOURS) {
                return invalid("since_hours must be between 1 and $MAX_SINCE_HOURS")
            }

            val limit = when (val raw = payload.opt("limit")) {
                null -> DEFAULT_LIST_LIMIT
                is Int -> raw
                is Long -> if (raw in 1..MAX_LIST_LIMIT.toLong()) raw.toInt()
                else return invalid("limit must be between 1 and $MAX_LIST_LIMIT")
                else -> return invalid("limit must be an integer")
            }
            if (limit < 1 || limit > MAX_LIST_LIMIT) {
                return invalid("limit must be between 1 and $MAX_LIST_LIMIT")
            }

            val senderFilter = filterValue(payload, "sender_contains", MAX_SENDER_FILTER_CHARS)
                ?: return invalid("sender_contains must be a string of at most $MAX_SENDER_FILTER_CHARS characters")
            val bodyFilter = filterValue(payload, "body_contains", MAX_BODY_FILTER_CHARS)
                ?: return invalid("body_contains must be a string of at most $MAX_BODY_FILTER_CHARS characters")

            val scanned = when (val read = source.readRecent(SCAN_LIMIT)) {
                is SmsInboxReadResult.Success -> read.messages
                // Permission revoked after the runtime gate: this is the same
                // durable permission-pending state the runtime raises, so the
                // SAME invocation can resume once the user grants it — never a
                // terminal failure and never a fabricated empty result.
                SmsInboxReadResult.PermissionDenied -> return LocalToolResult.PermissionRequired
                // Provider failure must never look like "no messages".
                SmsInboxReadResult.QueryUnavailable -> return LocalToolResult.Failure(
                    AppError("INBOX_UNAVAILABLE", "The SMS inbox provider did not return a usable result."),
                )
            }

            val threshold = nowEpochMs() - sinceHours.toLong() * 3_600_000L
            val matching = scanned.filter { message ->
                message.receivedAtEpochMs >= threshold &&
                    matchesSender(message.sender, senderFilter) &&
                    matchesBody(message.body, bodyFilter)
            }

            val output = JSONObject()
                .put("status", "succeeded")
                .put("observed_at", clockIso())
                .put("matched_count", matching.size)
                .put("exists", matching.isNotEmpty())
            val messages = JSONArray()
            if (mode != MODE_EXISTS) {
                matching.take(if (mode == MODE_LATEST) 1 else limit).forEach { message ->
                    val body = message.body.trim()
                    messages.put(
                        JSONObject()
                            .put("sender", message.sender.trim().take(MAX_SENDER_CHARS))
                            .put("received_at_epoch_ms", message.receivedAtEpochMs)
                            .put("snippet", body.take(MAX_SNIPPET_CHARS))
                            .put("truncated", body.length > MAX_SNIPPET_CHARS),
                    )
                }
            }
            output.put("messages", messages)
            val limitations = JSONArray()
            if (scanned.size >= SCAN_LIMIT) limitations.put("scan_window_capped")
            output.put("limitations", limitations)
            return LocalToolResult.Success(output.toString())
        }

        /** Null means "present but not a valid string within bounds". */
        private fun filterValue(payload: JSONObject, key: String, maxChars: Int): String? {
            if (!payload.has(key)) return ""
            if (payload.isNull(key)) return null
            val value = payload.opt(key)
            if (value !is String || value.length > maxChars) return null
            return value.trim()
        }
    }

    private fun matchesSender(sender: String, filter: String): Boolean {
        if (filter.isBlank()) return true
        val normalizedSender = SmsSenderResolver.normalize(sender)
        val normalizedFilter = SmsSenderResolver.normalize(filter)
        if (normalizedFilter.isBlank()) return true
        return normalizedSender.contains(normalizedFilter) ||
            SmsSenderResolver.resolveAlias(sender)?.contains(normalizedFilter) == true
    }

    private fun matchesBody(body: String, filter: String): Boolean {
        if (filter.isBlank()) return true
        return body.contains(filter, ignoreCase = true)
    }

    private fun invalid(message: String) = LocalToolResult.Failure(AppError("INVALID_INPUT", message))

    companion object {
        const val TOOL_ID = "sms.read_messages"
        const val SCHEMA_VERSION = 1

        const val MODE_EXISTS = "exists"
        const val MODE_LATEST = "latest"
        const val MODE_LIST = "list"
        val MODES = setOf(MODE_EXISTS, MODE_LATEST, MODE_LIST)

        /** Exactly the backend manifest's declared input keys. */
        val KNOWN_KEYS = setOf("mode", "sender_contains", "body_contains", "since_hours", "limit")

        /** Bounded newest-first scan; the cap is reported as a limitation. */
        const val SCAN_LIMIT = 400
        const val DEFAULT_SINCE_HOURS = 24
        const val MAX_SINCE_HOURS = 8760
        const val DEFAULT_LIST_LIMIT = 3
        const val MAX_LIST_LIMIT = 10

        /** Backend manifest bounds for the two text filters. */
        const val MAX_SENDER_FILTER_CHARS = 100
        const val MAX_BODY_FILTER_CHARS = 200

        /** Output minimization: truncated snippets only. */
        const val MAX_SNIPPET_CHARS = 300
        const val MAX_SENDER_CHARS = 64
    }
}
