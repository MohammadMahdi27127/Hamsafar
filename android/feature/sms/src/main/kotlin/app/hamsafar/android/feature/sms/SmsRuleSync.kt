package app.hamsafar.android.feature.sms

import android.content.Context
import app.hamsafar.android.core.network.ApiRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Applies only backend-issued, privacy-safe sms_rule changes; never SMS content. */
class SmsRuleSync(private val dependencies: SmsDependencies, private val context: Context) {
    suspend fun pullAndApply(): Boolean {
        val transport = dependencies.remoteTransport ?: return false
        val prefs = context.getSharedPreferences("sms_rule_sync", Context.MODE_PRIVATE)
        val cursorKey = "cursor:${dependencies.currentOwnerKey()}"
        val cursor = prefs.getString(cursorKey, null)
        val body = buildString { append("{\"limit\":100"); if (cursor != null) append(",\"cursor\":\"").append(cursor).append("\""); append('}') }
        val response = transport.execute(ApiRequest("POST", "/api/v1/sync/pull", bodyJson = body))
        val payload = (response as? app.hamsafar.android.core.common.AppResult.Success)?.value?.bodyJson ?: return false
        val root = runCatching { Json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return false
        val store = dependencies.store()

        // A change we cannot fully process (malformed or unsupported) must NOT
        // advance the cursor, otherwise a valid rule that appears later in the
        // same batch would be permanently skipped. Applied changes and safe
        // no-ops (already current, delete of an absent rule, other entity types)
        // do not block advancement.
        var blocked = false

        for (change in root["changes"]?.let { it as? kotlinx.serialization.json.JsonArray }.orEmpty()) {
            val item = change.jsonObject
            if (item["entity_type"]?.jsonPrimitive?.content != "sms_rule") continue
            val version = item["entity_version"]?.jsonPrimitive?.longOrNull
            val operation = item["operation"]?.jsonPrimitive?.content
            val command = item["payload"]?.jsonObject?.get("command")?.jsonObject
            val id = command?.get("rule_id")?.jsonPrimitive?.content
            if (version == null || operation == null || id.isNullOrBlank()) {
                blocked = true
                continue
            }
            val existing = store.ruleById(id)
            // Already current (or a duplicate delivery): safe no-op.
            if (existing != null && existing.version >= version) continue
            if (operation == "delete" || command["status"]?.jsonPrimitive?.content == "deleted") {
                if (existing != null) store.deleteRule(id)
                continue
            }
            val specJson = command["spec"]?.toString()?.takeUnless { it == "null" }
            val spec = specJson?.let { SmsRuleCodec.decodeOrNull(it) }
            if (spec == null || spec.version.toLong() != version) {
                // Malformed / unsupported rule version: retry later instead of
                // silently losing the change.
                blocked = true
                continue
            }
            store.upsertRule(SmsRuleRecord(
                ruleId = id, name = spec.name, status = spec.status.name, specJson = specJson,
                version = version.toInt(), createdInstruction = null, approvedAtEpochMs = null,
                createdAtEpochMs = existing?.createdAtEpochMs ?: dependencies.clockMs(), updatedAtEpochMs = dependencies.clockMs(),
            ))
        }

        if (!blocked) {
            root["next_cursor"]?.jsonPrimitive?.content?.let { prefs.edit().putString(cursorKey, it).apply() }
        }
        return true
    }
}
