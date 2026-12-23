package app.hamsafar.android.feature.sms

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.appcompat.app.AppCompatActivity
import app.hamsafar.android.core.permissions.PermissionGateway
import app.hamsafar.android.core.permissions.PermissionState

/**
 * Permission integration for the SMS monitoring feature.
 *
 * - `hasSmsPermission`: true when RECEIVE_SMS is granted and, if
 *   historical import is enabled, READ_SMS is also granted.
 * - `requestSmsPermission`: launches the system permission dialog via
 *   the existing [PermissionGateway] pattern (UI-driven only).
 * - `getCurrentUserId`: reads the stored user identity from SharedPreferences;
 *   falls back to the device identity store when absent.
 */
class SmsPermissions private constructor(
    private val gateway: PermissionGateway,
    private val prefs: SharedPreferences,
) {

    companion object {
        @Volatile private var INSTANCE: SmsPermissions? = null

        fun get(context: Context): SmsPermissions {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SmsPermissions(
                    // The concrete gateway is provided by the DI root; this default
                    // uses the system permission check directly.
                    DefaultGateway(context),
                    context.getSharedPreferences("hamsafar_sms", Context.MODE_PRIVATE),
                ).also { INSTANCE = it }
            }
        }
    }

    suspend fun hasSmsPermission(): Boolean {
        val receive = gateway.state("RECEIVE_SMS")
        if (receive != PermissionState.Granted) return false
        val importHistorical = prefs.getBoolean("historical_import", false)
        if (!importHistorical) return true
        val read = gateway.state("READ_SMS")
        return read == PermissionState.Granted
    }

    suspend fun requestSmsPermission(activity: AppCompatActivity): Boolean {
        val receive = gateway.requestPermission("RECEIVE_SMS")
        if (receive != PermissionState.Granted) return false
        val importHistorical = prefs.getBoolean("historical_import", false)
        if (!importHistorical) return true
        val read = gateway.requestPermission("READ_SMS")
        return read == PermissionState.Granted
    }

    fun getCurrentUserId(context: Context): String {
        val cached = prefs.getString("user_id", null)
        if (cached != null && cached.isNotBlank()) return cached
        val deviceId = try {
            val store = app.hamsafar.android.core.security.DeviceIdentityStore.get(context)
            store.serverDeviceId() ?: "local-unregistered"
        } catch (_: Exception) {
            "local-unregistered"
        }
        prefs.edit().putString("user_id", deviceId).apply()
        return deviceId
    }
}

/** Default gateway using Android's runtime permissions API. */
class DefaultGateway(private val context: Context) : PermissionGateway {
    override suspend fun state(permissionId: String): PermissionState {
        val androidPerm = when (permissionId) {
            "RECEIVE_SMS" -> android.Manifest.permission.RECEIVE_SMS
            "READ_SMS" -> android.Manifest.permission.READ_SMS
            else -> return PermissionState.Unsupported
        }
        return if (context.checkSelfPermission(androidPerm) == PackageManager.PERMISSION_GRANTED)
            PermissionState.Granted else PermissionState.Denied
    }

    override suspend fun requestPermission(permissionId: String): PermissionState {
        return state(permissionId)
    }
}

/** Inline helper for context.getSharedPreferences without boilerplate. */
fun Context.prefs(name: String): SharedPreferences = getSharedPreferences(name, Context.MODE_PRIVATE)
