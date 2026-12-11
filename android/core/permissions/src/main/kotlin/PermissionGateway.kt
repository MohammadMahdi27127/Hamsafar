// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/**
 * Permission boundary: the ONLY path through which features/tools learn
 * about or request OS permissions (Appendix D). Requests happen via UI,
 * never from background/tool execution; denied permission means the tool
 * result is "unknown", never "clean/safe" (Appendix B).
 *
 * The permission catalog itself is unresolved (on-device capability matrix,
 * F.12 #6) — hence an opaque [permissionId] instead of an invented enum.
 */
interface PermissionGateway {
    suspend fun state(permissionId: String): PermissionState
    suspend fun requestPermission(permissionId: String): PermissionState
}

sealed interface PermissionState {
    data object Granted : PermissionState
    data object Denied : PermissionState
    data object NotDetermined : PermissionState
    /** Device/Android version cannot provide this capability — report as unknown, not success. */
    data object Unsupported : PermissionState
}
