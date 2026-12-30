package app.hamsafar.android

import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.DeviceAction
import app.hamsafar.android.core.network.DeviceActionPollResult
import app.hamsafar.android.core.network.HamsafarApiTransport

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import app.hamsafar.android.core.toolruntime.ToolRuntime
import java.security.MessageDigest
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Polls the authenticated backend action queue and dispatches only to the
 * already-installed LocalToolRuntime. Backend names, payloads and risk levels
 * never create a new executor or bypass the local manifest.
 */
class DeviceActionReceiver(
    private val transport: HamsafarApiTransport,
    private val identityStore: DeviceIdentityStore,
    private val runtime: ToolRuntime,
    private val executionStore: DeviceActionExecutionStore,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun poll(): AppResult<DeviceActionPollResult> {
        retryStoredResults()
        val deviceId = identityStore.serverDeviceId()?.takeIf { it.isNotBlank() }
            ?: return AppResult.Failure(app.hamsafar.android.core.common.AppError(
                "device_unregistered", "This installation has no registered server device."))
        return when (val result = transport.execute(
            ApiRequest("GET", "/api/v1/agent/devices/$deviceId/actions")
        )) {
            is AppResult.Failure -> result
            is AppResult.Success -> if (result.value.statusCode !in 200..299) {
                AppResult.Failure(app.hamsafar.android.core.common.AppError(
                    "device_action_poll_failed", "The device action queue could not be read.",
                    retryable = result.value.statusCode >= 500))
            } else {
                parseActions(result.value.bodyJson, deviceId)
            }
        }
    }

    suspend fun receive(action: DeviceAction): DeviceActionResult {
        val localDeviceId = identityStore.serverDeviceId()
        if (localDeviceId.isNullOrBlank() || localDeviceId != action.deviceId) {
            return DeviceActionResult.failure(action, "device_mismatch")
        }
        if (action.invocationId.isBlank() || action.runId.isBlank() ||
            action.conversationId.isBlank() || action.claimId.isBlank() ||
            action.toolName.isBlank() || action.toolVersion.isBlank()) {
            return DeviceActionResult.failure(action, "invalid_action")
        }
        if (action.expiresAt?.let { parseEpochMs(it) <= clockEpochMs() } == true ||
            action.claimExpiresAt?.let { parseEpochMs(it) <= clockEpochMs() } == true) {
            return DeviceActionResult.failure(action, "action_expired")
        }
        val calculatedHash = sha256CanonicalJson(action.inputPayloadJson)
        if (calculatedHash != action.inputHash) {
            return DeviceActionResult.failure(action, "input_hash_mismatch")
        }
        val stored = executionStore.load(action.invocationId)
        if (stored != null && stored.result == null) {
            // A previous process died after marking the invocation started.
            // Do not execute an unknown-side-effect tool a second time.
            val interrupted = StoredDeviceResult(
                status = "failed", claimId = action.claimId,
                errorCode = "EXECUTION_INTERRUPTED",
                errorMessage = "The previous device execution did not produce a durable result.",
            )
            executionStore.saveResult(action.invocationId, interrupted)
            return submitStoredResult(action, interrupted)
        }
        if (stored?.result != null) {
            // A redelivery can carry a fresh claim after the old lease
            // expired. Keep the durable result, but bind its retry to the
            // current claim so result submission and ACK use one envelope.
            val rebound = stored.result.copy(claimId = action.claimId)
            executionStore.saveResult(action.invocationId, rebound)
            return submitStoredResult(action, rebound)
        }

        val schema = action.inputSchemaVersion.substringBefore(".").toIntOrNull()
            ?: return DeviceActionResult.failure(action, "schema_mismatch")
        executionStore.markStarted(action.invocationId)
        val local = runtime.invoke(LocalToolRequest(
            toolId = action.toolName, schemaVersion = schema,
            requestId = action.invocationId, payloadJson = action.inputPayloadJson,
        ))
        val durable = local.toStoredResult().copy(claimId = action.claimId)
        executionStore.saveResult(action.invocationId, durable)
        return submitStoredResult(action, durable)
    }

    private suspend fun submitStoredResult(action: DeviceAction, result: StoredDeviceResult): DeviceActionResult {
        if (!submitResult(action.deviceId, action.invocationId, action.claimId, result)) {
            return DeviceActionResult.failure(action, "result_submission_failed")
        }
        if (!acknowledge(action.deviceId, action.invocationId, action.claimId)) {
            return DeviceActionResult.failure(action, "action_ack_failed")
        }
        executionStore.clear(action.invocationId)
        return DeviceActionResult(action, true, null)
    }

    private suspend fun retryStoredResults() {
        val deviceId = identityStore.serverDeviceId() ?: return
        executionStore.pending().forEach { (invocationId, stored) ->
            val claimId = stored.claimId ?: return@forEach
            if (submitResult(deviceId, invocationId, claimId, stored) &&
                acknowledge(deviceId, invocationId, claimId)) {
                executionStore.clear(invocationId)
            }
        }
    }

    private suspend fun submitResult(
        deviceId: String,
        invocationId: String,
        claimId: String,
        result: StoredDeviceResult,
    ): Boolean {
        val body = JSONObject().put("invocation_id", invocationId)
            .put("claim_id", claimId).put("status", result.status)
        result.outputJson?.let { body.put("output", JSONObject(it)) }
        result.errorCode?.let { body.put("error_code", it) }
        result.errorMessage?.let { body.put("error_message", it) }
        val response = transport.execute(ApiRequest(
            "POST", "/api/v1/agent/devices/$deviceId/results",
            headers = mapOf("Content-Type" to "application/json"), bodyJson = body.toString(),
        ))
        return response is AppResult.Success && response.value.statusCode in 200..299
    }

    private suspend fun acknowledge(deviceId: String, invocationId: String, claimId: String): Boolean {
        val response = transport.execute(ApiRequest(
            "POST", "/api/v1/agent/devices/$deviceId/actions/$invocationId/ack",
            headers = mapOf("Content-Type" to "application/json"),
            bodyJson = JSONObject().put("claim_id", claimId).toString(),
        ))
        return response is AppResult.Success && response.value.statusCode in 200..299
    }

    private fun parseActions(raw: String?, deviceId: String): AppResult<DeviceActionPollResult> = try {
        val items = JSONObject(raw ?: "{}").optJSONArray("items") ?: JSONArray()
        val actions = buildList {
            for (i in 0 until items.length()) {
                val o = items.getJSONObject(i)
                val payload = o.optJSONObject("input_payload") ?: JSONObject()
                add(DeviceAction(
                    invocationId = o.getString("invocation_id"), runId = o.getString("run_id"),
                    conversationId = o.getString("conversation_id"), deviceId = o.getString("device_id").also {
                        require(it == deviceId)
                    }, toolName = o.getString("tool_name"), toolVersion = o.getString("tool_version"),
                    inputSchemaVersion = o.getString("input_schema_version"), inputHash = o.getString("input_hash"),
                    inputPayloadJson = payload.toString(), riskLevel = o.optString("risk_level"),
                    claimId = o.getString("claim_id"), claimExpiresAt = o.optString("claim_expires_at").ifBlank { null },
                    expiresAt = o.optString("expires_at").ifBlank { null },
                ))
            }
        }
        AppResult.Success(DeviceActionPollResult(actions))
    } catch (_: Exception) {
        AppResult.Failure(app.hamsafar.android.core.common.AppError(
            "malformed_device_action", "The backend returned an invalid device action."))
    }

    private fun parseEpochMs(value: String): Long = java.time.Instant.parse(value).toEpochMilli()
    private fun sha256CanonicalJson(raw: String): String {
        val canonical = canonicalJson(JSONObject(raw))
        return MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun canonicalJson(value: Any?): String = when (value) {
        JSONObject.NULL, null -> "null"
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(
            prefix = "{", postfix = "}", separator = ","
        ) { key -> JSONObject.quote(key) + ":" + canonicalJson(value.get(key)) }
        is JSONArray -> (0 until value.length()).joinToString(
            prefix = "[", postfix = "]", separator = ","
        ) { index -> canonicalJson(value.get(index)) }
        is String -> JSONObject.quote(value)
        is Boolean, is Number -> value.toString()
        else -> JSONObject.quote(value.toString())
    }
}

data class StoredDeviceResult(
    val status: String,
    val claimId: String? = null,
    val outputJson: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
)

data class StoredDeviceExecution(val result: StoredDeviceResult?)

interface DeviceActionExecutionStore {
    fun load(invocationId: String): StoredDeviceExecution?
    fun markStarted(invocationId: String)
    fun saveResult(invocationId: String, result: StoredDeviceResult)
    fun clear(invocationId: String)
    fun pending(): Map<String, StoredDeviceResult>
}

class SharedPreferencesDeviceActionExecutionStore(context: Context) : DeviceActionExecutionStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        "hamsafar_device_action_execution", Context.MODE_PRIVATE
    )

    @Synchronized
    override fun load(invocationId: String): StoredDeviceExecution? {
        val raw = preferences.getString(key(invocationId), null) ?: return null
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val hasResult = json.optBoolean("has_result", false)
        return StoredDeviceExecution(
            if (!hasResult) null else StoredDeviceResult(
                status = json.optString("status"),
                claimId = json.optString("claim_id").ifBlank { null },
                outputJson = json.optString("output").ifBlank { null },
                errorCode = json.optString("error_code").ifBlank { null },
                errorMessage = json.optString("error_message").ifBlank { null },
            )
        )
    }

    @Synchronized
    override fun markStarted(invocationId: String) {
        preferences.edit().putString(key(invocationId), JSONObject().put("has_result", false).toString()).apply()
    }

    @Synchronized
    override fun saveResult(invocationId: String, result: StoredDeviceResult) {
        val json = JSONObject().put("has_result", true).put("status", result.status)
        result.claimId?.let { json.put("claim_id", it) }
        result.outputJson?.let { json.put("output", it) }
        result.errorCode?.let { json.put("error_code", it) }
        result.errorMessage?.let { json.put("error_message", it) }
        preferences.edit().putString(key(invocationId), json.toString()).apply()
    }

    @Synchronized
    override fun clear(invocationId: String) { preferences.edit().remove(key(invocationId)).apply() }

    @Synchronized
    override fun pending(): Map<String, StoredDeviceResult> = preferences.all.keys.mapNotNull { fullKey ->
        if (!fullKey.startsWith(PREFIX)) return@mapNotNull null
        val id = fullKey.removePrefix(PREFIX)
        load(id)?.result?.let { id to it }
    }.toMap()

    private fun key(invocationId: String) = PREFIX + invocationId
    private companion object { const val PREFIX = "execution_" }
}

private fun LocalToolResult.toStoredResult(): StoredDeviceResult = when (this) {
    is LocalToolResult.Success -> StoredDeviceResult("succeeded", outputJson = outputJson)
    is LocalToolResult.Failure -> StoredDeviceResult("failed", errorCode = error.code, errorMessage = error.message)
    LocalToolResult.PermissionRequired -> StoredDeviceResult("failed", errorCode = "PERMISSION_DENIED")
    LocalToolResult.ConfirmationRequired -> StoredDeviceResult("failed", errorCode = "CONFIRMATION_REQUIRED")
}

data class DeviceActionResult(val action: DeviceAction, val submitted: Boolean, val errorCode: String?) {
    companion object {
        fun failure(action: DeviceAction, code: String) = DeviceActionResult(action, false, code)
    }
}


