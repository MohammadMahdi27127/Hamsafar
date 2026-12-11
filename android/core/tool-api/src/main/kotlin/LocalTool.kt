// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/**
 * Local Tool contract (Appendix D / C-06): a versioned manifest + a request
 * envelope + a result envelope. A tool is a capability of the single
 * Central Agent architecture — never an independent agent. Executors run
 * ONLY on Android, only after :core:tool-runtime has run permission and
 * confirmation checks; the model never supplies code/SQL/shell to execute.
 */
data class LocalToolManifest(
    val toolId: String,
    val schemaVersion: Int,
    val titleKey: String,
    val descriptionKey: String,
    val requiresConfirmation: Boolean,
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
