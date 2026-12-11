// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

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
