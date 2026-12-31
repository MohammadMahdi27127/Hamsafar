package app.hamsafar.android.core.permissions

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat

/**
 * Phase 4 device capability synchronization (Android side).
 *
 * The catalog is exactly the set of capability ids declared by the local
 * tool manifests ([AndroidToolPermissionIds]); the reported states use the
 * same wire values the backend identity/policy layer understands:
 * ``granted`` / ``denied`` / ``not_determined`` / ``unsupported``.
 *
 * ``not_determined`` (never asked) is distinguished from ``denied`` by a
 * local ask-log that records every capability the app has actually asked the
 * user about. This matters: "denied" blocks the tool at policy level, while
 * "not determined" must keep the on-device permission flow reachable.
 */
object DeviceCapabilityIds {
    /** Canonical catalog, identical to the Android local tool manifest ids. */
    val CATALOG: List<String> = listOf(
        AndroidToolPermissionIds.USAGE_ACCESS,
        AndroidToolPermissionIds.MEDIA_READ,
        AndroidToolPermissionIds.SMS_READ,
    )
}

object DeviceCapabilityStates {
    const val GRANTED = "granted"
    const val DENIED = "denied"
    const val NOT_DETERMINED = "not_determined"
    const val UNSUPPORTED = "unsupported"
}

/** Local record of capabilities the user has explicitly been asked about. */
interface PermissionAskLog {
    fun markAsked(capabilityId: String)
    fun wasAsked(capabilityId: String): Boolean
}

/**
 * SharedPreferences-backed ask-log. Written only by the permission-request UI
 * path (never by background execution); read when reporting capability state.
 */
class SharedPreferencesPermissionAskLog(context: Context) : PermissionAskLog {
    private val preferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun markAsked(capabilityId: String) {
        if (capabilityId.isBlank()) return
        preferences.edit().putBoolean(capabilityId, true).apply()
    }

    override fun wasAsked(capabilityId: String): Boolean =
        capabilityId.isNotBlank() && preferences.getBoolean(capabilityId, false)

    companion object {
        const val PREFERENCES_NAME = "hamsafar_permission_asks"
    }
}

/**
 * Computes the current capability states from real Android APIs. Read-only:
 * it never requests a permission and never triggers a dialog.
 */
fun interface DeviceCapabilitySource {
    /** Current state for every catalog capability id. */
    suspend fun snapshot(): Map<String, String>
}

class AndroidDeviceCapabilitySource(
    context: Context,
    private val askLog: PermissionAskLog,
) : DeviceCapabilitySource {
    private val appContext = context.applicationContext
    private val gateway = AndroidPermissionGateway(appContext)

    override suspend fun snapshot(): Map<String, String> =
        DeviceCapabilityIds.CATALOG.associateWith { stateFor(it) }

    suspend fun stateFor(capabilityId: String): String = when {
        !isDeclaredForCapability(capabilityId) -> DeviceCapabilityStates.UNSUPPORTED
        capabilityId == AndroidToolPermissionIds.SMS_READ -> osPermissionState(capabilityId)
        capabilityId == AndroidToolPermissionIds.USAGE_ACCESS -> usageAccessState(capabilityId)
        else -> when (gateway.state(capabilityId)) {
            PermissionState.Granted -> DeviceCapabilityStates.GRANTED
            PermissionState.Unsupported -> DeviceCapabilityStates.UNSUPPORTED
            PermissionState.Denied -> askedOrNotDetermined(capabilityId)
            PermissionState.NotDetermined -> askedOrNotDetermined(capabilityId)
        }
    }

    private fun osPermissionState(permissionId: String): String =
        if (ContextCompat.checkSelfPermission(appContext, permissionId) == PackageManager.PERMISSION_GRANTED) {
            DeviceCapabilityStates.GRANTED
        } else {
            askedOrNotDetermined(permissionId)
        }

    private fun usageAccessState(capabilityId: String): String {
        val appOps = appContext.getSystemService(AppOpsManager::class.java)
        val mode = if (appOps == null) {
            AppOpsManager.MODE_ERRORED
        } else if (Build.VERSION.SDK_INT >= 29) {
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
        return if (mode == AppOpsManager.MODE_ALLOWED) {
            DeviceCapabilityStates.GRANTED
        } else {
            askedOrNotDetermined(capabilityId)
        }
    }

    private fun askedOrNotDetermined(capabilityId: String): String =
        if (askLog.wasAsked(capabilityId)) DeviceCapabilityStates.DENIED
        else DeviceCapabilityStates.NOT_DETERMINED

    /**
     * True when the capability can exist on this build/declaration. For the
     * raw OS permission ids this is the real manifest declaration check; the
     * composite capability ids map to declared media permissions.
     */
    private fun isDeclaredForCapability(capabilityId: String): Boolean = when (capabilityId) {
        AndroidToolPermissionIds.MEDIA_READ -> true
        else -> isDeclared(capabilityId)
    }

    private fun isDeclared(permission: String): Boolean = runCatching {
        val info = appContext.packageManager.getPackageInfo(
            appContext.packageName, PackageManager.GET_PERMISSIONS,
        )
        info.requestedPermissions?.contains(permission) == true
    }.getOrDefault(false)
}
