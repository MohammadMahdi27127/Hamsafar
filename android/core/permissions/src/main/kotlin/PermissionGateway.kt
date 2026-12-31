package app.hamsafar.android.core.permissions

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


/** Stable capability ids used by local tool manifests. */
object AndroidToolPermissionIds {
    const val USAGE_ACCESS = "android.permission.PACKAGE_USAGE_STATS"
    const val MEDIA_READ = "hamsafar.permission.MEDIA_READ"
    /** Runtime permission for local-first SMS inbox reading (never auto-requested). */
    const val SMS_READ = "android.permission.READ_SMS"
}
