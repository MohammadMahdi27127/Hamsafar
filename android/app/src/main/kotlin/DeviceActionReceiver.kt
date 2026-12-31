package app.hamsafar.android

import android.content.Context
import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.DeviceAction
import app.hamsafar.android.core.network.DeviceActionPollResult
import app.hamsafar.android.core.network.HamsafarApiTransport
import app.hamsafar.android.core.permissions.PermissionGateway
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import app.hamsafar.android.core.toolruntime.ToolRuntime
import app.hamsafar.android.core.toolruntime.ToolExecutionAuthorization
import app.hamsafar.android.feature.voice.VoiceDeviceActionGateway
import app.hamsafar.android.feature.voice.VoiceDeviceActionKind
import app.hamsafar.android.feature.voice.VoiceDeviceActionPending
import java.security.MessageDigest
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Authenticated polling receiver for the durable Android action queue.
 *
 * A local permission or confirmation decision is deliberately not reported as
 * a failed tool result. It is persisted as a pending state, exposed to the
 * Voice Companion, and only then may the exact invocation be resumed.
 */
class DeviceActionReceiver(
    private val transport: HamsafarApiTransport,
    private val identityStore: DeviceIdentityStore,
    private val runtime: ToolRuntime,
    private val executionStore: DeviceActionExecutionStore,
    private val permissionGateway: PermissionGateway? = null,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) : VoiceDeviceActionGateway {
    private val executionMutex = Mutex()
    private val _pendingDeviceAction = MutableStateFlow<VoiceDeviceActionPending?>(null)
    override val pendingDeviceAction: StateFlow<VoiceDeviceActionPending?> = _pendingDeviceAction.asStateFlow()

    suspend fun poll(): AppResult<DeviceActionPollResult> {
        restorePendingAction()
        retryStoredResults()
        val deviceId = identityStore.serverDeviceId()?.takeIf { it.isNotBlank() }
            ?: return AppResult.Failure(AppError("device_unregistered", "This installation has no registered server device."))
        return when (val result = transport.execute(ApiRequest("GET", "/api/v1/agent/devices/$deviceId/actions"))) {
            is AppResult.Failure -> result
            is AppResult.Success -> if (result.value.statusCode !in 200..299) {
                AppResult.Failure(AppError("device_action_poll_failed", "The device action queue could not be read.", retryable = result.value.statusCode >= 500))
            } else parseActions(result.value.bodyJson, deviceId)
        }
    }

    suspend fun receive(action: DeviceAction): DeviceActionResult = executionMutex.withLock {
        receiveLocked(action)
    }

    override suspend fun approveDeviceAction(pending: VoiceDeviceActionPending): Boolean =
        executionMutex.withLock { resolvePendingLocked(pending, approved = true, permissionGranted = true) }

    override suspend fun rejectDeviceAction(pending: VoiceDeviceActionPending): Boolean =
        executionMutex.withLock { resolvePendingLocked(pending, approved = false, permissionGranted = false) }

    override suspend fun resolveDevicePermission(pending: VoiceDeviceActionPending, granted: Boolean): Boolean =
        executionMutex.withLock { resolvePendingLocked(pending, approved = granted, permissionGranted = granted) }

    override suspend fun refreshDevicePermission(pending: VoiceDeviceActionPending): Boolean =
        executionMutex.withLock {
            val permissionId = pending.permissionId ?: return@withLock false
            val granted = permissionGateway?.state(permissionId) == app.hamsafar.android.core.permissions.PermissionState.Granted
            if (!granted) return@withLock false
            resolvePendingLocked(pending, approved = true, permissionGranted = true)
        }

    private suspend fun receiveLocked(action: DeviceAction): DeviceActionResult {
        val validation = validate(action)
        if (validation != null) return validation

        val stored = executionStore.load(action.invocationId)
        if (stored != null) {
            when (stored.state) {
                DeviceActionExecutionState.WAITING_CONFIRMATION,
                DeviceActionExecutionState.WAITING_PERMISSION -> {
                    val storedAction = stored.action
                    if (storedAction != null && !sameImmutableAction(storedAction, action)) {
                        return DeviceActionResult.failure(action, "action_mismatch")
                    }
                    // A pending decision may outlive the backend claim lease.
                    // Rebind only the transport claim, never the invocation or
                    // payload, when polling returns a fresh claim.
                    if (storedAction == null || storedAction.claimId != action.claimId) {
                        executionStore.savePending(action, stored.state, stored.permissionId)
                    }
                    publishPending(action, stored.state, stored.permissionId)
                    return DeviceActionResult.pending(action, stored.state.wire)
                }
                DeviceActionExecutionState.STARTED -> {
                    val interrupted = StoredDeviceResult(
                        status = "failed", claimId = action.claimId,
                        errorCode = "EXECUTION_INTERRUPTED",
                        errorMessage = "The previous device execution did not produce a durable result.",
                    )
                    executionStore.saveResult(action.invocationId, interrupted)
                    return submitStoredResult(action, interrupted)
                }
                DeviceActionExecutionState.RESULT_STORED -> {
                    if (stored.action != null && !sameImmutableAction(stored.action, action)) {
                        return DeviceActionResult.failure(action, "action_mismatch")
                    }
                    val result = stored.result ?: return DeviceActionResult.failure(action, "stored_result_missing")
                    val rebound = result.copy(claimId = action.claimId)
                    executionStore.saveResult(action.invocationId, rebound)
                    return submitStoredResult(action, rebound)
                }
            }
        }

        val schema = action.inputSchemaVersion.substringBefore(".").toIntOrNull()
            ?: return DeviceActionResult.failure(action, "schema_mismatch")
        executionStore.markStarted(action)
        val request = LocalToolRequest(
            toolId = action.toolName, schemaVersion = schema,
            requestId = action.invocationId, payloadJson = action.inputPayloadJson,
        )
        // A device action is emitted only after the Central Agent has passed
        // policy (and, when required, the backend confirmation lifecycle) and
        // the authenticated device has claimed that exact invocation. Do not
        // run the normal local confirmation gate here: doing so would create a
        // second approval that the backend cannot authorize after dispatch.
        // The typed authorization still binds execution to the exact request
        // id and canonical input hash; permissions remain an independent OS
        // gate and may return a pending state below.
        val local = runtime.invokeAuthorized(
            request,
            ToolExecutionAuthorization(action.invocationId, action.inputHash),
        )
        return handleLocalResult(action, local, approved = true)
    }

    private suspend fun resolvePendingLocked(
        pending: VoiceDeviceActionPending,
        approved: Boolean,
        permissionGranted: Boolean,
    ): Boolean {
        val stored = executionStore.load(pending.invocationId) ?: return false
        val action = stored.action ?: return false
        if (action.invocationId != pending.invocationId ||
            action.runId != pending.runId || action.conversationId != pending.conversationId
        ) return false
        val expectedState = when (pending.kind) {
            VoiceDeviceActionKind.CONFIRMATION -> DeviceActionExecutionState.WAITING_CONFIRMATION
            VoiceDeviceActionKind.PERMISSION -> DeviceActionExecutionState.WAITING_PERMISSION
        }
        if (stored.state != expectedState) return false
        if (validate(action) != null) return false
        if (!approved) {
            if (pending.kind == VoiceDeviceActionKind.CONFIRMATION &&
                !rejectBackendConfirmation(action, pending)
            ) return false
            if (pending.kind == VoiceDeviceActionKind.CONFIRMATION) {
                executionStore.clear(action.invocationId)
                _pendingDeviceAction.value = null
                return true
            }
            val result = StoredDeviceResult(
                status = "failed", claimId = action.claimId,
                errorCode = if (pending.kind == VoiceDeviceActionKind.CONFIRMATION) "USER_REJECTED" else "PERMISSION_DENIED",
                errorMessage = if (pending.kind == VoiceDeviceActionKind.CONFIRMATION) "The user rejected the requested operation." else "The required Android permission was denied.",
            )
            executionStore.saveResult(action.invocationId, result)
            return submitStoredResult(action, result).submitted
        }
        if (pending.kind == VoiceDeviceActionKind.PERMISSION && !permissionGranted) return false
        val permissionId = stored.permissionId
        if (pending.kind == VoiceDeviceActionKind.PERMISSION && !permissionId.isNullOrBlank() && permissionGateway != null) {
            val current = permissionGateway.state(permissionId)
            if (current != app.hamsafar.android.core.permissions.PermissionState.Granted) return false
        }
        val schema = action.inputSchemaVersion.substringBefore(".").toIntOrNull() ?: return false
        val request = LocalToolRequest(action.toolName, schema, action.invocationId, action.inputPayloadJson)
        // The backend action itself is the authorization for this exact
        // invocation. Granting an Android permission only clears the OS gate;
        // it never manufactures operation approval. For the exceptional
        // locally-pending confirmation path, require the authoritative backend
        // decision first; otherwise the delivered action's typed authorization
        // is sufficient for this exact invocation and input hash.
        val authorization = if (pending.kind == VoiceDeviceActionKind.CONFIRMATION) {
            authorizeBackendConfirmation(action, pending) ?: return false
        } else {
            ToolExecutionAuthorization(action.invocationId, action.inputHash)
        }
        val local = runtime.invokeAuthorized(request, authorization)
        // A permission grant may expose the next policy gate (for example,
        // confirmation) instead of executing immediately. Treat both a
        // submitted result and a newly persisted pending state as a handled
        // decision; neither is a tool failure.
        val outcome = handleLocalResult(action, local, approved = pending.kind == VoiceDeviceActionKind.CONFIRMATION)
        return outcome.submitted || outcome.pending
    }

    private suspend fun handleLocalResult(action: DeviceAction, local: LocalToolResult, approved: Boolean): DeviceActionResult {
        when (local) {
            LocalToolResult.PermissionRequired -> {
                val permissionId = runtime.requiredPermissionIds(
                    LocalToolRequest(action.toolName, action.inputSchemaVersion.substringBefore(".").toIntOrNull() ?: 0, action.invocationId, action.inputPayloadJson),
                ).firstOrNull()
                executionStore.savePending(action, DeviceActionExecutionState.WAITING_PERMISSION, permissionId)
                publishPending(action, DeviceActionExecutionState.WAITING_PERMISSION, permissionId)
                return DeviceActionResult.pending(action, "PERMISSION_REQUIRED")
            }
            LocalToolResult.ConfirmationRequired -> {
                executionStore.savePending(action, DeviceActionExecutionState.WAITING_CONFIRMATION, null)
                publishPending(action, DeviceActionExecutionState.WAITING_CONFIRMATION, null)
                return DeviceActionResult.pending(action, "CONFIRMATION_REQUIRED")
            }
            else -> Unit
        }
        val durable = local.toStoredResult().copy(claimId = action.claimId)
        executionStore.saveResult(action.invocationId, durable)
        return submitStoredResult(action, durable)
    }

    /**
     * Resolve the current server confirmation immediately before execution.
     * The token is intentionally short-lived and never enters the durable
     * device-action store or the UI state.
     */
    private suspend fun authorizeBackendConfirmation(
        action: DeviceAction,
        pending: VoiceDeviceActionPending,
    ): ToolExecutionAuthorization? {
        if (pending.inputHash != action.inputHash || pending.invocationId != action.invocationId ||
            pending.runId != action.runId || pending.conversationId != action.conversationId
        ) return null
        val current = fetchBackendConfirmation(action) ?: return null
        if (current.status != "pending" || current.invocationId != action.invocationId ||
            current.runId != action.runId || current.confirmationId.isBlank() ||
            current.boundInputHash != action.inputHash || current.token.isBlank() ||
            current.expiresAt?.let { parseEpochMs(it) <= clockEpochMs() } == true
        ) return null
        val body = JSONObject()
            .put("confirmation_id", current.confirmationId)
            .put("input_hash", action.inputHash)
            .put("token", current.token)
        val response = transport.execute(
            ApiRequest(
                "POST",
                "/api/v1/agent/invocations/${action.invocationId}/confirm",
                headers = mapOf("Content-Type" to "application/json", "X-Confirmation-Token" to current.token),
                bodyJson = body.toString(),
            ),
        )
        return if (response is AppResult.Success && response.value.statusCode in 200..299) {
            ToolExecutionAuthorization(action.invocationId, action.inputHash)
        } else null
    }

    private suspend fun rejectBackendConfirmation(
        action: DeviceAction,
        pending: VoiceDeviceActionPending,
    ): Boolean {
        if (pending.inputHash != action.inputHash || pending.invocationId != action.invocationId ||
            pending.runId != action.runId || pending.conversationId != action.conversationId
        ) return false
        val current = fetchBackendConfirmation(action) ?: return false
        if (current.status != "pending" || current.invocationId != action.invocationId ||
            current.runId != action.runId || current.confirmationId.isBlank() ||
            current.boundInputHash != action.inputHash || current.token.isBlank() ||
            current.expiresAt?.let { parseEpochMs(it) <= clockEpochMs() } == true
        ) return false
        val body = JSONObject()
            .put("confirmation_id", current.confirmationId)
            .put("input_hash", action.inputHash)
            .put("token", current.token)
        val response = transport.execute(
            ApiRequest(
                "POST",
                "/api/v1/agent/invocations/${action.invocationId}/reject",
                headers = mapOf("Content-Type" to "application/json", "X-Confirmation-Token" to current.token),
                bodyJson = body.toString(),
            ),
        )
        return response is AppResult.Success && response.value.statusCode in 200..299
    }

    private suspend fun fetchBackendConfirmation(action: DeviceAction): BackendConfirmation? {
        val response = transport.execute(
            ApiRequest("GET", "/api/v1/agent/runs/${action.runId}/pending-confirmation"),
        )
        if (response !is AppResult.Success || response.value.statusCode !in 200..299) return null
        return runCatching {
            val body = JSONObject(response.value.bodyJson ?: return@runCatching null)
            BackendConfirmation(
                runId = body.optString("run_id"),
                invocationId = body.optString("invocation_id"),
                confirmationId = body.optString("confirmation_id"),
                status = body.optString("status"),
                boundInputHash = body.optString("bound_input_hash"),
                token = body.optString("token"),
                expiresAt = body.optString("expires_at").ifBlank { null },
            )
        }.getOrNull()
    }

    private fun sameImmutableAction(left: DeviceAction, right: DeviceAction): Boolean =
        left.invocationId == right.invocationId && left.runId == right.runId &&
            left.conversationId == right.conversationId && left.deviceId == right.deviceId &&
            left.toolName == right.toolName && left.toolVersion == right.toolVersion &&
            left.inputSchemaVersion == right.inputSchemaVersion && left.inputHash == right.inputHash &&
            runCatching { canonicalJson(JSONObject(left.inputPayloadJson)) == canonicalJson(JSONObject(right.inputPayloadJson)) }
                .getOrDefault(false)

    private fun validate(action: DeviceAction): DeviceActionResult? {
        val localDeviceId = identityStore.serverDeviceId()
        if (localDeviceId.isNullOrBlank() || localDeviceId != action.deviceId) return DeviceActionResult.failure(action, "device_mismatch")
        if (action.invocationId.isBlank() || action.runId.isBlank() || action.conversationId.isBlank() || action.claimId.isBlank() || action.toolName.isBlank() || action.toolVersion.isBlank()) {
            return DeviceActionResult.failure(action, "invalid_action")
        }
        val expiryValid = runCatching {
            action.expiresAt?.let { parseEpochMs(it) <= clockEpochMs() } == true ||
                action.claimExpiresAt?.let { parseEpochMs(it) <= clockEpochMs() } == true
        }.getOrElse { return DeviceActionResult.failure(action, "invalid_action") }
        if (expiryValid) return DeviceActionResult.failure(action, "action_expired")
        val hashMatches = runCatching { sha256CanonicalJson(action.inputPayloadJson) == action.inputHash }.getOrDefault(false)
        return if (!hashMatches) DeviceActionResult.failure(action, "input_hash_mismatch") else null
    }

    private suspend fun submitStoredResult(action: DeviceAction, result: StoredDeviceResult): DeviceActionResult {
        if (!submitResult(action.deviceId, action.invocationId, action.claimId, result)) return DeviceActionResult.failure(action, "result_submission_failed")
        if (!acknowledge(action.deviceId, action.invocationId, action.claimId)) return DeviceActionResult.failure(action, "action_ack_failed")
        executionStore.clear(action.invocationId)
        if (_pendingDeviceAction.value?.invocationId == action.invocationId) _pendingDeviceAction.value = null
        return DeviceActionResult(action, true, null)
    }

    private suspend fun retryStoredResults() {
        val deviceId = identityStore.serverDeviceId() ?: return
        executionStore.pending().forEach { (invocationId, stored) ->
            val claimId = stored.claimId ?: return@forEach
            if (submitResult(deviceId, invocationId, claimId, stored) && acknowledge(deviceId, invocationId, claimId)) {
                executionStore.clear(invocationId)
            }
        }
    }

    private fun restorePendingAction() {
        val pending = executionStore.pendingActions().firstOrNull() ?: return
        publishPending(pending.action, pending.state, pending.permissionId)
    }

    private fun publishPending(action: DeviceAction, state: DeviceActionExecutionState, permissionId: String?) {
        _pendingDeviceAction.value = VoiceDeviceActionPending(
            invocationId = action.invocationId,
            runId = action.runId,
            conversationId = action.conversationId,
            toolName = action.toolName,
            summary = pendingSummary(action),
            kind = if (state == DeviceActionExecutionState.WAITING_CONFIRMATION) {
                VoiceDeviceActionKind.CONFIRMATION
            } else {
                VoiceDeviceActionKind.PERMISSION
            },
            inputHash = action.inputHash,
            permissionId = permissionId,
        )
    }

    private fun pendingSummary(action: DeviceAction): String {
        val payload = action.inputPayloadJson.trim().replace("\\s+".toRegex(), " ")
        val details = payload.take(220).let { if (payload.length > 220) "$it?" else it }
        return if (details.isBlank() || details == "{}") {
            "\u0627\u0628\u0632\u0627\u0631 \u062f\u0633\u062a\u06af\u0627\u0647 \u00ab${action.toolName}\u00bb \u0628\u0631\u0627\u06cc \u0627\u062f\u0627\u0645\u0647 \u0628\u0647 \u062a\u0635\u0645\u06cc\u0645 \u0634\u0645\u0627 \u0646\u06cc\u0627\u0632 \u062f\u0627\u0631\u062f."
        } else {
            "\u0627\u0628\u0632\u0627\u0631 \u062f\u0633\u062a\u06af\u0627\u0647 \u00ab${action.toolName}\u00bb \u0628\u0631\u0627\u06cc \u0627\u062f\u0627\u0645\u0647 \u0628\u0647 \u062a\u0635\u0645\u06cc\u0645 \u0634\u0645\u0627 \u0646\u06cc\u0627\u0632 \u062f\u0627\u0631\u062f. \u0648\u0631\u0648\u062f\u06cc: $details"
        }
    }

    private suspend fun submitResult(deviceId: String, invocationId: String, claimId: String, result: StoredDeviceResult): Boolean {
        val body = JSONObject().put("invocation_id", invocationId).put("claim_id", claimId).put("status", result.status)
        result.outputJson?.let { body.put("output", JSONObject(it)) }
        result.errorCode?.let { body.put("error_code", it) }
        result.errorMessage?.let { body.put("error_message", it) }
        val response = transport.execute(ApiRequest("POST", "/api/v1/agent/devices/$deviceId/results", headers = mapOf("Content-Type" to "application/json"), bodyJson = body.toString()))
        return response is AppResult.Success && response.value.statusCode in 200..299
    }

    private suspend fun acknowledge(deviceId: String, invocationId: String, claimId: String): Boolean {
        val response = transport.execute(ApiRequest("POST", "/api/v1/agent/devices/$deviceId/actions/$invocationId/ack", headers = mapOf("Content-Type" to "application/json"), bodyJson = JSONObject().put("claim_id", claimId).toString()))
        return response is AppResult.Success && response.value.statusCode in 200..299
    }

    private fun parseActions(raw: String?, deviceId: String): AppResult<DeviceActionPollResult> = try {
        val items = JSONObject(raw ?: "{}").optJSONArray("items") ?: JSONArray()
        val actions = buildList {
            for (i in 0 until items.length()) {
                val o = items.getJSONObject(i)
                val payload = o.optJSONObject("input_payload") ?: JSONObject()
                add(DeviceAction(
                    invocationId = o.getString("invocation_id"), runId = o.getString("run_id"), conversationId = o.getString("conversation_id"),
                    deviceId = o.getString("device_id").also { require(it == deviceId) }, toolName = o.getString("tool_name"), toolVersion = o.getString("tool_version"),
                    inputSchemaVersion = o.getString("input_schema_version"), inputHash = o.getString("input_hash"), inputPayloadJson = payload.toString(), riskLevel = o.optString("risk_level"),
                    claimId = o.getString("claim_id"), claimExpiresAt = o.optString("claim_expires_at").ifBlank { null }, expiresAt = o.optString("expires_at").ifBlank { null },
                ))
            }
        }
        AppResult.Success(DeviceActionPollResult(actions))
    } catch (_: Exception) { AppResult.Failure(AppError("malformed_device_action", "The backend returned an invalid device action.")) }

    private fun parseEpochMs(value: String): Long = Instant.parse(value).toEpochMilli()
    private fun sha256CanonicalJson(raw: String): String = MessageDigest.getInstance("SHA-256").digest(canonicalJson(JSONObject(raw)).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun canonicalJson(value: Any?): String = when (value) {
        JSONObject.NULL, null -> "null"
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(prefix = "{", postfix = "}", separator = ",") { key -> JSONObject.quote(key) + ":" + canonicalJson(value.get(key)) }
        is JSONArray -> (0 until value.length()).joinToString(prefix = "[", postfix = "]", separator = ",") { index -> canonicalJson(value.get(index)) }
        is String -> JSONObject.quote(value)
        is Boolean, is Number -> value.toString()
        else -> JSONObject.quote(value.toString())
    }
}

enum class DeviceActionExecutionState(val wire: String) {
    STARTED("started"), WAITING_CONFIRMATION("waiting_confirmation"), WAITING_PERMISSION("waiting_permission"), RESULT_STORED("result_stored");
    companion object { fun fromWire(value: String?) = entries.firstOrNull { it.wire == value } ?: STARTED }
}

data class StoredDeviceResult(val status: String, val claimId: String? = null, val outputJson: String? = null, val errorCode: String? = null, val errorMessage: String? = null)
data class StoredDeviceExecution(
    val result: StoredDeviceResult?,
    val state: DeviceActionExecutionState = if (result == null) DeviceActionExecutionState.STARTED else DeviceActionExecutionState.RESULT_STORED,
    val action: DeviceAction? = null,
    val permissionId: String? = null,
)
data class PendingStoredDeviceAction(val action: DeviceAction, val state: DeviceActionExecutionState, val permissionId: String?)

private data class BackendConfirmation(
    val runId: String,
    val invocationId: String,
    val confirmationId: String,
    val status: String,
    val boundInputHash: String,
    val token: String,
    val expiresAt: String?,
)

interface DeviceActionExecutionStore {
    fun load(invocationId: String): StoredDeviceExecution?
    fun markStarted(action: DeviceAction)
    fun savePending(action: DeviceAction, state: DeviceActionExecutionState, permissionId: String?) = Unit
    fun saveResult(invocationId: String, result: StoredDeviceResult)
    fun clear(invocationId: String)
    fun pending(): Map<String, StoredDeviceResult>
    fun pendingActions(): List<PendingStoredDeviceAction> = emptyList()
}

class SharedPreferencesDeviceActionExecutionStore(
    context: Context,
    private val ownerKeyProvider: () -> String = { "local-account" },
) : DeviceActionExecutionStore {
    private val preferences = context.applicationContext.getSharedPreferences("hamsafar_device_action_execution", Context.MODE_PRIVATE)
    private fun namespace(): String = ownerKeyProvider().trim().ifBlank { "signed-out" }
        .toByteArray(Charsets.UTF_8).let { MessageDigest.getInstance("SHA-256").digest(it) }
        .joinToString("") { "%02x".format(it) }.take(16)
    private fun prefix(): String = "${PREFIX}${namespace()}_"
    @Synchronized override fun load(invocationId: String): StoredDeviceExecution? = runCatching {
        val json = preferences.getString(key(invocationId), null)?.let(::JSONObject) ?: return@runCatching null
        val hasResult = json.optBoolean("has_result", false)
        StoredDeviceExecution(
            result = if (!hasResult) null else StoredDeviceResult(
                status = json.optString("status"),
                claimId = json.optString("claim_id").ifBlank { null },
                outputJson = json.optString("output").ifBlank { null },
                errorCode = json.optString("error_code").ifBlank { null },
                errorMessage = json.optString("error_message").ifBlank { null },
            ),
            state = DeviceActionExecutionState.fromWire(json.optString("state")),
            action = json.optJSONObject("action")?.let(::actionFromJson),
            permissionId = json.optString("permission_id").ifBlank { null },
        )
    }.getOrNull()
    @Synchronized override fun markStarted(action: DeviceAction) {
        val json = JSONObject()
            .put("has_result", false)
            .put("state", DeviceActionExecutionState.STARTED.wire)
            .put("action", actionToJson(action))
        preferences.edit().putString(key(action.invocationId), json.toString()).commit()
    }
    @Synchronized override fun savePending(action: DeviceAction, state: DeviceActionExecutionState, permissionId: String?) {
        val json = JSONObject()
            .put("has_result", false)
            .put("state", state.wire)
            .put("action", actionToJson(action))
        permissionId?.let { json.put("permission_id", it) }
        preferences.edit().putString(key(action.invocationId), json.toString()).commit()
    }
    @Synchronized override fun saveResult(invocationId: String, result: StoredDeviceResult) {
        // Preserve the validated action envelope and permission binding. A
        // result may need to be retried after process recreation or rebound to
        // a fresh backend claim, so replacing the whole record is unsafe.
        val json = runCatching {
            preferences.getString(key(invocationId), null)?.let(::JSONObject)
        }.getOrNull() ?: JSONObject()
        json.put("has_result", true)
            .put("state", DeviceActionExecutionState.RESULT_STORED.wire)
            .put("status", result.status)
        result.claimId?.let { json.put("claim_id", it) } ?: json.remove("claim_id")
        result.outputJson?.let { json.put("output", it) } ?: json.remove("output")
        result.errorCode?.let { json.put("error_code", it) } ?: json.remove("error_code")
        result.errorMessage?.let { json.put("error_message", it) } ?: json.remove("error_message")
        preferences.edit().putString(key(invocationId), json.toString()).commit()
    }
    @Synchronized override fun clear(invocationId: String) { preferences.edit().remove(key(invocationId)).commit() }
    @Synchronized override fun pending(): Map<String, StoredDeviceResult> = preferences.all.keys.mapNotNull { fullKey -> if (!fullKey.startsWith(prefix())) null else load(fullKey.removePrefix(prefix()))?.result?.let { fullKey.removePrefix(prefix()) to it } }.toMap()
    @Synchronized override fun pendingActions(): List<PendingStoredDeviceAction> = preferences.all.keys.mapNotNull { fullKey -> if (!fullKey.startsWith(prefix())) null else load(fullKey.removePrefix(prefix()))?.let { stored -> if (stored.state == DeviceActionExecutionState.WAITING_CONFIRMATION || stored.state == DeviceActionExecutionState.WAITING_PERMISSION) stored.action?.let { PendingStoredDeviceAction(it, stored.state, stored.permissionId) } else null } }
    private fun key(invocationId: String) = prefix() + invocationId
    private companion object { const val PREFIX = "execution_" }
}

private fun actionToJson(action: DeviceAction) = JSONObject().put("invocation_id", action.invocationId).put("run_id", action.runId).put("conversation_id", action.conversationId).put("device_id", action.deviceId).put("tool_name", action.toolName).put("tool_version", action.toolVersion).put("input_schema_version", action.inputSchemaVersion).put("input_hash", action.inputHash).put("input_payload", JSONObject(action.inputPayloadJson)).put("risk_level", action.riskLevel).put("claim_id", action.claimId).put("claim_expires_at", action.claimExpiresAt ?: JSONObject.NULL).put("expires_at", action.expiresAt ?: JSONObject.NULL)
private fun actionFromJson(o: JSONObject) = DeviceAction(o.getString("invocation_id"), o.getString("run_id"), o.getString("conversation_id"), o.getString("device_id"), o.getString("tool_name"), o.getString("tool_version"), o.getString("input_schema_version"), o.getString("input_hash"), o.getJSONObject("input_payload").toString(), o.optString("risk_level"), o.getString("claim_id"), o.optString("claim_expires_at").ifBlank { null }, o.optString("expires_at").ifBlank { null })

private fun LocalToolResult.toStoredResult(): StoredDeviceResult = when (this) {
    is LocalToolResult.Success -> StoredDeviceResult("succeeded", outputJson = outputJson)
    is LocalToolResult.Failure -> StoredDeviceResult("failed", errorCode = error.code, errorMessage = error.message)
    LocalToolResult.PermissionRequired -> error("pending result must be handled before conversion")
    LocalToolResult.ConfirmationRequired -> error("pending result must be handled before conversion")
}

data class DeviceActionResult(val action: DeviceAction, val submitted: Boolean, val errorCode: String?, val pending: Boolean = false) {
    companion object {
        fun failure(action: DeviceAction, code: String) = DeviceActionResult(action, false, code)
        fun pending(action: DeviceAction, code: String) = DeviceActionResult(action, false, code, pending = true)
    }
}
