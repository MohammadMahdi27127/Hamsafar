package app.hamsafar.android.core.permissions

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat

/**
 * Read-only Android adapter for the shared [PermissionGateway] contract.
 * Permission requests remain an Activity/UI responsibility; a background tool
 * invocation can only observe the current state and fail closed.
 */
class AndroidPermissionGateway(context: Context) : PermissionGateway {
    private val appContext = context.applicationContext

    override suspend fun state(permissionId: String): PermissionState {
        val normalized = permissionId.trim()
        if (normalized.isBlank()) return PermissionState.Unsupported

        if (normalized == AndroidToolPermissionIds.USAGE_ACCESS || normalized == android.Manifest.permission.PACKAGE_USAGE_STATS) {
            val appOps = appContext.getSystemService(AppOpsManager::class.java)
                ?: return PermissionState.Unsupported
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    appContext.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    appContext.packageName,
                )
            }
            return if (mode == AppOpsManager.MODE_ALLOWED) PermissionState.Granted else PermissionState.Denied
        }

        if (normalized == AndroidToolPermissionIds.MEDIA_READ) {
            val candidates = if (Build.VERSION.SDK_INT >= 33) {
                listOf(
                    android.Manifest.permission.READ_MEDIA_IMAGES,
                    android.Manifest.permission.READ_MEDIA_VIDEO,
                    android.Manifest.permission.READ_MEDIA_AUDIO,
                )
            } else {
                listOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            return when {
                candidates.any { ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED } -> PermissionState.Granted
                candidates.all { ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_DENIED } -> PermissionState.Denied
                else -> PermissionState.Unsupported
            }
        }

        return when (ContextCompat.checkSelfPermission(appContext, normalized)) {
            PackageManager.PERMISSION_GRANTED -> PermissionState.Granted
            PackageManager.PERMISSION_DENIED -> PermissionState.Denied
            else -> PermissionState.Unsupported
        }
    }

    /** No permission dialog can be shown from a tool/runtime call. */
    override suspend fun requestPermission(permissionId: String): PermissionState = state(permissionId)

    companion object {
        const val PERMISSION_USAGE_ACCESS = AndroidToolPermissionIds.USAGE_ACCESS
    }
}
