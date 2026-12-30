package app.hamsafar.android.core.toolapi

import app.hamsafar.android.core.common.AppError

/**
 * Local Tool contract (Appendix D / C-06): a versioned manifest + a request
 * envelope + a result envelope. A tool is a capability of the single
 * Central Agent architecture — never an independent agent. Executors run
 * ONLY on Android, only after :core:tool-runtime has run permission and
 * confirmation checks; the model never supplies code/SQL/shell to execute.
 */
enum class LocalToolRisk {
    /** Read-only and does not change device or user data. */
    READ_ONLY,
    /** Changes local state but has no external side effect. */
    STATE_CHANGE,
    /** Can affect another person, service, account or the physical world. */
    EXTERNAL_SIDE_EFFECT,
}

data class LocalToolManifest(
    val toolId: String,
    val schemaVersion: Int,
    val titleKey: String,
    val descriptionKey: String,
    val requiresConfirmation: Boolean,
    /** OS permission identifiers checked by the single PermissionGateway. */
    val permissionIds: Set<String> = emptySet(),
    /** Trusted by the installed manifest; never supplied by the model. */
    val risk: LocalToolRisk = LocalToolRisk.READ_ONLY,
    val idempotent: Boolean = false,
    /** Hard execution ceiling enforced by the shared runtime. */
    val timeoutMs: Long = 30_000L,
)

data class LocalToolRequest(
    val toolId: String,
    val schemaVersion: Int,
    val requestId: String,
    val payloadJson: String,
)

sealed interface LocalToolResult {
    data class Success(val outputJson: String) : LocalToolResult
    data class Failure(val error: AppError) : LocalToolResult
    /** Permission denied or not yet asked: caller must surface this, not treat as success. */
    data object PermissionRequired : LocalToolResult
    /** User confirmation required/declined: execution must not proceed without it. */
    data object ConfirmationRequired : LocalToolResult
}

interface LocalToolExecutor {
    val manifest: LocalToolManifest
    suspend fun execute(request: LocalToolRequest): LocalToolResult
}
