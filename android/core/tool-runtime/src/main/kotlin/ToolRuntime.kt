package app.hamsafar.android.core.toolruntime

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.permissions.PermissionGateway
import app.hamsafar.android.core.permissions.PermissionState
import app.hamsafar.android.core.toolapi.LocalToolExecutor
import app.hamsafar.android.core.toolapi.LocalToolManifest
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local tool runtime boundary (Appendix D): owns the invocation lifecycle -
 * manifest/schema validation, PermissionGateway checks, confirmation
 * coordination, then delegation to a registered executor. A model supplies
 * only the request payload; the installed manifest remains the authority for
 * risk, permission and confirmation policy.
 */
interface ToolRuntime {
    suspend fun invoke(request: LocalToolRequest): LocalToolResult

    /**
     * Execute only with a typed, invocation-bound authorization issued by the
     * authoritative backend. A boolean or a payload flag is not an
     * authorization and callers cannot bypass this boundary accidentally.
     */
    suspend fun invokeAuthorized(
        request: LocalToolRequest,
        authorization: ToolExecutionAuthorization,
    ): LocalToolResult = LocalToolResult.Failure(
        AppError("authorization_required", "A backend-bound tool authorization is required."),
    )

    /** Returns the exact manifest permissions associated with a request. */
    suspend fun requiredPermissionIds(request: LocalToolRequest): Set<String> = emptySet()
}

data class ToolExecutionAuthorization(
    val invocationId: String,
    val inputHash: String,
)

/**
 * Confirmation is evaluated against the complete request and trusted manifest,
 * not against a detached boolean. Implementations can bind the decision to an
 * invocation id/hash in the surrounding Agent contract.
 */
fun interface ToolConfirmationGate {
    suspend fun isApproved(request: LocalToolRequest, manifest: LocalToolManifest): Boolean
}

class DefaultToolRuntime(
    executors: Collection<LocalToolExecutor>,
    private val permissions: PermissionGateway,
    private val confirmationGate: ToolConfirmationGate? = null,
) : ToolRuntime {
    private val executorsById: Map<String, LocalToolExecutor> = executors
        .onEach {
            require(it.manifest.toolId.isNotBlank()) { "Tool id must not be blank." }
            require(it.manifest.timeoutMs > 0) { "Tool timeout must be positive." }
        }
        .associateBy { it.manifest.toolId }
        .also { map ->
            require(map.size == executors.size) { "Duplicate local tool ids are not allowed." }
        }

    override suspend fun requiredPermissionIds(request: LocalToolRequest): Set<String> {
        val executor = executorsById[request.toolId] ?: return emptySet()
        return executor.manifest.permissionIds.filterTo(linkedSetOf()) {
            permissions.state(it) != PermissionState.Granted
        }
    }

    override suspend fun invokeAuthorized(
        request: LocalToolRequest,
        authorization: ToolExecutionAuthorization,
    ): LocalToolResult {
        if (request.requestId.isBlank() || request.toolId.isBlank()) {
            return failure("invalid_request", "Tool id and request id are required.")
        }
        if (authorization.invocationId != request.requestId ||
            authorization.inputHash != canonicalInputHash(request.payloadJson)
        ) {
            return failure("authorization_mismatch", "The backend authorization does not match this tool request.")
        }
        val executor = executorsById[request.toolId]
            ?: return failure("tool_not_registered", "The requested local tool is not registered.")
        val manifest = executor.manifest
        if (request.schemaVersion != manifest.schemaVersion) {
            return failure("schema_mismatch", "The requested tool schema is not supported.")
        }
        for (permissionId in manifest.permissionIds) {
            if (permissions.state(permissionId) != PermissionState.Granted) return LocalToolResult.PermissionRequired
        }
        // Some legacy local executors also expose a `confirmed` payload flag.
        // The runtime remains the authority; it adds this internal marker only
        // after the caller has supplied the bound approval.
        val approvedRequest = request.copy(
            payloadJson = runCatching {
                org.json.JSONObject(request.payloadJson.ifBlank { "{}" })
                    .put("confirmed", true)
                    .toString()
            }.getOrDefault(request.payloadJson),
        )
        return try {
            withTimeout(manifest.timeoutMs) { executor.execute(approvedRequest) }
        } catch (_: TimeoutCancellationException) {
            failure("tool_timeout", "The local tool exceeded its time limit.", retryable = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure("tool_execution_failed", "The local tool could not complete.", retryable = true)
        }
    }

    private fun canonicalInputHash(raw: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(canonicalJson(JSONObject(raw.ifBlank { "{}" })).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun canonicalJson(value: Any?): String = when (value) {
        JSONObject.NULL, null -> "null"
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(separator = ",", prefix = "{", postfix = "}") { key ->
            JSONObject.quote(key) + ":" + canonicalJson(value.get(key))
        }
        is JSONArray -> (0 until value.length()).joinToString(separator = ",", prefix = "[", postfix = "]") { canonicalJson(value.get(it)) }
        is String -> JSONObject.quote(value)
        is Boolean, is Number -> value.toString()
        else -> JSONObject.quote(value.toString())
    }

    override suspend fun invoke(request: LocalToolRequest): LocalToolResult {
        if (request.requestId.isBlank() || request.toolId.isBlank()) {
            return failure("invalid_request", "Tool id and request id are required.")
        }
        val executor = executorsById[request.toolId]
            ?: return failure("tool_not_registered", "The requested local tool is not registered.")
        val manifest = executor.manifest
        if (request.schemaVersion != manifest.schemaVersion) {
            return failure("schema_mismatch", "The requested tool schema is not supported.")
        }

        for (permissionId in manifest.permissionIds) {
            when (permissions.state(permissionId)) {
                PermissionState.Granted -> Unit
                PermissionState.Denied,
                PermissionState.NotDetermined,
                PermissionState.Unsupported,
                -> return LocalToolResult.PermissionRequired
            }
        }

        if (manifest.requiresConfirmation &&
            (confirmationGate == null || !confirmationGate.isApproved(request, manifest))
        ) {
            return LocalToolResult.ConfirmationRequired
        }

        return try {
            withTimeout(manifest.timeoutMs) { executor.execute(request) }
        } catch (_: TimeoutCancellationException) {
            failure("tool_timeout", "The local tool exceeded its time limit.", retryable = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Do not expose stack traces, payloads or platform internals to the
            // model/UI. The executor's own typed errors are returned unchanged.
            failure("tool_execution_failed", "The local tool could not complete.", retryable = true)
        }
    }

    private fun failure(code: String, message: String, retryable: Boolean = false) =
        LocalToolResult.Failure(AppError(code, message, retryable))
}
