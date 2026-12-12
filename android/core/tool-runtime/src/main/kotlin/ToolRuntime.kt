package app.hamsafar.android.core.toolruntime

import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult

/**
 * Local tool runtime boundary (Appendix D): owns the invocation lifecycle —
 * manifest/schema-version validation, PermissionGateway check, confirmation
 * coordination, then delegation to a [LocalToolExecutor].
 * Foundation declares the boundary only; the runtime implementation and
 * confirmation UX land with their phases. No tool may bypass this runtime.
 */
interface ToolRuntime {
    suspend fun invoke(request: LocalToolRequest): LocalToolResult
}
