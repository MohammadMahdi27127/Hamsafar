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
 * Read-only boundary over the platform SMS inbox. Implementations must be a
 * single bounded read per call: no caching, no background scanning, no logs
 * and no upload of message content.
 */
interface SmsInboxSource {
    /** Newest-first inbox messages, capped at [scanLimit]. */
    fun readRecent(scanLimit: Int): List<SmsInboxMessage>
}

/**
 * Android SMS-provider reader. Requires READ_SMS (enforced by the tool
 * runtime before execution and re-checked by the platform here).
 */
class ContentResolverSmsInboxSource(context: Context) : SmsInboxSource {
    private val resolver = context.applicationContext.contentResolver

    override fun readRecent(scanLimit: Int): List<SmsInboxMessage> {
        if (scanLimit <= 0) return emptyList()
        val columns = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.BODY)
        val messages = ArrayList<SmsInboxMessage>(minOf(scanLimit, 64))
        resolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            columns,
            null,
            null,
            "${Telephony.Sms.DATE} DESC",
        )?.use { cursor ->
            val addressIndex = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
            val dateIndex = cursor.getColumnIndex(Telephony.Sms.DATE)
            val bodyIndex = cursor.getColumnIndex(Telephony.Sms.BODY)
            while (cursor.moveToNext() && messages.size < scanLimit) {
                val body = if (bodyIndex >= 0) cursor.getString(bodyIndex).orEmpty() else ""
                val sender = if (addressIndex >= 0) cursor.getString(addressIndex).orEmpty() else ""
                val receivedAt = if (dateIndex >= 0) cursor.getLong(dateIndex) else 0L
                messages.add(
                    SmsInboxMessage(
                        sender = sender,
                        receivedAtEpochMs = receivedAt,
                        body = body,
                    ),
                )
            }
        }
        return messages
    }
}

/**
 * Android-side executor for the Central Agent `sms.read_messages` tool
 * (local-first SMS retrieval, Phase 3).
 *
 * Privacy contract (mirrors the backend manifest and is enforced here):
 * - `exists` answers a yes/no question and returns no message content;
 * - `latest`/`list` return at most a small bounded page of truncated snippets;
 * - one bounded scan per invocation; nothing is stored, logged or uploaded;
 * - the OS permission ([AndroidToolPermissionIds.SMS_READ]) is an independent
 *   gate owned by :core:tool-runtime and surfaced as PERMISSION_REQUIRED.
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

            val mode = payload.optString("mode", MODE_EXISTS)
            if (mode !in MODES) return invalid("mode must be one of $MODES")

            val sinceHours = payload.optInt("since_hours", DEFAULT_SINCE_HOURS)
            if (sinceHours < 1 || sinceHours > MAX_SINCE_HOURS) {
                return invalid("since_hours must be between 1 and $MAX_SINCE_HOURS")
            }
            val limit = payload.optInt("limit", DEFAULT_LIST_LIMIT)
            if (limit < 1 || limit > MAX_LIST_LIMIT) {
                return invalid("limit must be between 1 and $MAX_LIST_LIMIT")
            }
            val senderFilter = payload.optString("sender_contains").trim()
            val bodyFilter = payload.optString("body_contains").trim()

            val scanned = try {
                source.readRecent(SCAN_LIMIT)
            } catch (_: SecurityException) {
                // The OS gate was closed after the runtime check: report the
                // real state instead of pretending there are no messages.
                return LocalToolResult.Failure(
                    AppError("PERMISSION_DENIED", "Reading the SMS inbox requires the SMS permission."),
                )
            } catch (_: Exception) {
                return LocalToolResult.Failure(
                    AppError("EXECUTION_FAILED", "The SMS inbox could not be read."),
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

        /** Bounded newest-first scan; the cap is reported as a limitation. */
        const val SCAN_LIMIT = 400
        const val DEFAULT_SINCE_HOURS = 24
        const val MAX_SINCE_HOURS = 8760
        const val DEFAULT_LIST_LIMIT = 3
        const val MAX_LIST_LIMIT = 10

        /** Output minimization: truncated snippets only. */
        const val MAX_SNIPPET_CHARS = 300
        const val MAX_SENDER_CHARS = 64
    }
}
