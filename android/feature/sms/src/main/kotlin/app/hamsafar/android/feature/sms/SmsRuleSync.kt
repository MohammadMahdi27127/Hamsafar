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
        val cursor = prefs.getString("cursor:${dependencies.currentOwnerKey()}", null)
        val body = buildString { append("{\"limit\":100"); if (cursor != null) append(",\"cursor\":\"").append(cursor).append("\""); append('}') }
        val response = transport.execute(ApiRequest("POST", "/api/v1/sync/pull", bodyJson = body))
        val payload = (response as? app.hamsafar.android.core.common.AppResult.Success)?.value?.bodyJson ?: return false
        val root = runCatching { Json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return false
        val store = dependencies.store()
        for (change in root["changes"]?.let { it as? kotlinx.serialization.json.JsonArray }.orEmpty()) {
            val item = change.jsonObject
            if (item["entity_type"]?.jsonPrimitive?.content != "sms_rule") continue
            val version = item["entity_version"]?.jsonPrimitive?.longOrNull ?: continue
            val operation = item["operation"]?.jsonPrimitive?.content ?: continue
            val command = item["payload"]?.jsonObject?.get("command")?.jsonObject ?: continue
            val specJson = command["spec"]?.toString()?.takeUnless { it == "null" }
            val id = command["rule_id"]?.jsonPrimitive?.content ?: continue
            val existing = store.ruleById(id)
            if (existing != null && existing.version >= version) continue
            if (operation == "delete" || command["status"]?.jsonPrimitive?.content == "deleted") {
                if (existing != null) store.deleteRule(id)
                continue
            }
            val spec = specJson?.let { SmsRuleCodec.decodeOrNull(it) } ?: continue
            if (spec.version < version) continue
            store.upsertRule(SmsRuleRecord(
                ruleId = id, name = spec.name, status = spec.status.name, specJson = specJson,
                version = version.toInt(), createdInstruction = null, approvedAtEpochMs = null,
                createdAtEpochMs = existing?.createdAtEpochMs ?: dependencies.clockMs(), updatedAtEpochMs = dependencies.clockMs(),
            ))
        }
        root["next_cursor"]?.jsonPrimitive?.content?.let { prefs.edit().putString("cursor:${dependencies.currentOwnerKey()}", it).apply() }
        return true
    }
}
