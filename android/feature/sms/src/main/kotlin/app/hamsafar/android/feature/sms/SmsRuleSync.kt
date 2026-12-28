package app.hamsafar.android.feature.sms

import android.content.Context
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.HamsafarApiTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Outcome of one SMS rule sync pull, consumed by [SmsRecoveryWorker].
 *
 * [COMPLETED] means the batch was fully processed (empty batch, all changes
 * applied, or all changes safely ignored) and the per-account cursor was
 * advanced. [PENDING_RETRY] means the batch was incomplete or the transport
 * failed; the cursor is intentionally left untouched so the same batch is
 * redelivered by the existing WorkManager retry path. Applied changes remain
 * applied: redelivery is idempotent because version checks and rule-id
 * upserts make repeated batches converge instead of duplicating.
 */
enum class SmsRuleSyncOutcome { COMPLETED, PENDING_RETRY }

/** Narrow rule write surface the sync applier needs (JVM-testable). */
interface SmsRuleSyncTarget {
    suspend fun ruleById(ruleId: String): SmsRuleRecord?
    suspend fun upsertRule(rule: SmsRuleRecord)
    suspend fun deleteRule(ruleId: String)
}

/** Per-account cursor persistence boundary (owner-key isolated). */
interface SmsRuleCursorStore {
    fun cursor(ownerKey: String): String?
    fun advance(ownerKey: String, nextCursor: String)
}

private class SmsLocalStoreSyncTarget(private val store: SmsLocalStore) : SmsRuleSyncTarget {
    override suspend fun ruleById(ruleId: String): SmsRuleRecord? = store.ruleById(ruleId)
    override suspend fun upsertRule(rule: SmsRuleRecord) = store.upsertRule(rule)
    override suspend fun deleteRule(ruleId: String) = store.deleteRule(ruleId)
}

private class SmsPrefsCursorStore(context: Context) : SmsRuleCursorStore {
    private val prefs = context.getSharedPreferences("sms_rule_sync", Context.MODE_PRIVATE)
    override fun cursor(ownerKey: String): String? = prefs.getString("cursor:$ownerKey", null)
    override fun advance(ownerKey: String, nextCursor: String) {
        prefs.edit().putString("cursor:$ownerKey", nextCursor).apply()
    }
}

/** Applies only backend-issued, privacy-safe sms_rule changes; never SMS content. */
class SmsRuleSync internal constructor(
    private val transport: HamsafarApiTransport?,
    private val target: SmsRuleSyncTarget,
    private val cursors: SmsRuleCursorStore,
    private val ownerKey: () -> String,
    private val clockMs: () -> Long,
) {
    constructor(dependencies: SmsDependencies, context: Context) : this(
        dependencies.remoteTransport,
        SmsLocalStoreSyncTarget(dependencies.store()),
        SmsPrefsCursorStore(context),
        { dependencies.currentOwnerKey() },
        dependencies.clockMs,
    )

    suspend fun pullAndApply(): SmsRuleSyncOutcome {
        val transport = transport ?: return SmsRuleSyncOutcome.PENDING_RETRY
        val owner = ownerKey()
        val cursor = cursors.cursor(owner)
        val body = buildString { append("{\"limit\":100"); if (cursor != null) append(",\"cursor\":\"").append(cursor).append("\""); append('}') }
        val response = transport.execute(ApiRequest("POST", "/api/v1/sync/pull", bodyJson = body))
        val payload = (response as? AppResult.Success)?.value?.bodyJson
            ?: return SmsRuleSyncOutcome.PENDING_RETRY
        val root = runCatching { Json.parseToJsonElement(payload).jsonObject }.getOrNull()
            ?: return SmsRuleSyncOutcome.PENDING_RETRY

        // Envelope validation per the backend pull contract: the response
        // always carries a JSON-array "changes" (possibly empty) and a string
        // "next_cursor". A missing, null or non-array "changes", or a missing
        // or malformed "next_cursor", is an invalid response: never apply the
        // batch and never advance the persisted cursor.
        val changes = root["changes"] as? JsonArray
            ?: return SmsRuleSyncOutcome.PENDING_RETRY
        // next_cursor must be a non-blank JSON *string* primitive; numbers,
        // booleans, null, objects and arrays are invalid envelope responses.
        val nextCursor = root.strictString("next_cursor")
            ?: return SmsRuleSyncOutcome.PENDING_RETRY

        val blocked = applyRuleChanges(changes, target, clockMs)
        if (blocked) {
            // An incomplete batch must never report success: the worker then
            // returns Result.retry() and WorkManager redelivers the same batch
            // (cursor unchanged) with its configured backoff.
            return SmsRuleSyncOutcome.PENDING_RETRY
        }
        cursors.advance(owner, nextCursor)
        return SmsRuleSyncOutcome.COMPLETED
    }

    companion object {
        /**
         * The only operations the backend ever emits for an `sms_rule` sync
         * change (see SmsService._append_rule_change: rule create/update and
         * status transitions produce "upsert"; deletion produces "delete").
         * Any other operation value is unsupported and blocks the batch; it
         * is never re-interpreted as an upsert.
         */
        private const val OPERATION_UPSERT = "upsert"
        private const val OPERATION_DELETE = "delete"

        /**
         * Applies the sms_rule changes of one pulled batch.
         *
         * Returns true when at least one change could NOT be fully processed
         * (malformed, unsupported operation, or invalid entity version).
         * Such a change must not advance the cursor, otherwise a valid rule
         * that appears later in the same batch would be permanently skipped.
         * Changes that were applied before the blocker stay applied; safe
         * no-ops (already current, stale revision, delete of an absent rule,
         * other entity types) never block advancement.
         */
        private suspend fun applyRuleChanges(
            changes: JsonArray,
            target: SmsRuleSyncTarget,
            clockMs: () -> Long,
        ): Boolean {
            var blocked = false
            for (change in changes) {
                val item = change as? JsonObject
                if (item == null) {
                    blocked = true
                    continue
                }
                val entityType = item.strictString("entity_type")
                if (entityType == null) {
                    // Missing, null, non-string or blank entity_type: malformed.
                    blocked = true
                    continue
                }
                // A valid string other than "sms_rule" is another sync entity
                // type and is safely ignored (never blocks advancement).
                if (entityType != "sms_rule") continue
                // entity_version must be a positive numeric JSON literal
                // (not a quoted string) within the Kotlin Int range; zero,
                // negative, non-numeric or overflowing values are rejected
                // before any toInt() conversion can truncate.
                val versionElement = item["entity_version"] as? JsonPrimitive
                val version = when {
                    versionElement == null || versionElement.isString -> null
                    else -> runCatching { versionElement.longOrNull }.getOrNull()
                }
                if (version == null || version <= 0L || version > Int.MAX_VALUE.toLong()) {
                    blocked = true
                    continue
                }
                val operation = item.primitiveString("operation")
                if (operation != OPERATION_UPSERT && operation != OPERATION_DELETE) {
                    // Unknown or unsupported operation: blocked, never an upsert.
                    blocked = true
                    continue
                }
                val command = runCatching { item["payload"]?.jsonObject?.get("command")?.jsonObject }.getOrNull()
                val id = command?.primitiveString("rule_id")
                if (command == null || id.isNullOrBlank()) {
                    blocked = true
                    continue
                }
                val existing = target.ruleById(id)
                // Already current (or a duplicate delivery): safe no-op.
                if (existing != null && existing.version >= version) continue
                val commandStatus = command.primitiveString("status")
                if (operation == OPERATION_DELETE || commandStatus == "deleted") {
                    if (existing != null) target.deleteRule(id)
                    continue
                }
                val specJson = command["spec"]?.toString()?.takeUnless { it == "null" }
                val spec = specJson?.let { runCatching { SmsRuleCodec.decodeOrNull(it) }.getOrNull() }
                if (spec == null || spec.version.toLong() != version) {
                    // Malformed / unsupported rule version: retry later instead of
                    // silently losing the change.
                    blocked = true
                    continue
                }
                target.upsertRule(SmsRuleRecord(
                    ruleId = id, name = spec.name, status = spec.status.name, specJson = specJson!!,
                    version = version.toInt(), createdInstruction = null, approvedAtEpochMs = null,
                    createdAtEpochMs = existing?.createdAtEpochMs ?: clockMs(), updatedAtEpochMs = clockMs(),
                ))
            }
            return blocked
        }

        private fun JsonObject.primitiveString(key: String): String? =
            this[key]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }

        /**
         * Strict JSON *string* primitive accessor: returns the value only when
         * it is a non-blank string literal. Numbers, booleans, null, objects
         * and arrays are never coerced into strings and yield null.
         */
        private fun JsonObject.strictString(key: String): String? {
            val element = this[key] as? JsonPrimitive ?: return null
            if (!element.isString) return null
            return element.content.takeUnless { it.isBlank() }
        }
    }
}
