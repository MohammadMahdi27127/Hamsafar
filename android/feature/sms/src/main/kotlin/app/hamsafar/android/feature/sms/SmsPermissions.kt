package app.hamsafar.android.feature.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

/**
 * Permission integration for SMS monitoring.
 *
 * Monitoring needs [Manifest.permission.RECEIVE_SMS] to observe incoming
 * messages. Historical import additionally needs [Manifest.permission.READ_SMS]
 * and is opt-in. Permission *requests* are always UI-driven
 * (ActivityResultContracts.RequestPermission), never from a background worker or
 * a tool executor — this object only *reports* state.
 *
 * Uses `androidx.activity.ComponentActivity` for requests (the app has no
 * AppCompat dependency), exposing the required permission ids for the UI layer.
 */
object SmsPermissions {

    /** Permission required to observe incoming SMS messages. */
    const val RECEIVE_SMS: String = Manifest.permission.RECEIVE_SMS

    /** Optional permission for importing historical messages. */
    const val READ_SMS: String = Manifest.permission.READ_SMS

    /** Permissions the UI should request for the monitoring feature. */
    fun requiredPermissions(): Array<String> = arrayOf(RECEIVE_SMS)

    fun hasReceiveSms(context: Context): Boolean = hasPermission(context, RECEIVE_SMS)

    fun hasReadSms(context: Context): Boolean = hasPermission(context, READ_SMS)

    /** True when SMS monitoring can run (RECEIVE_SMS granted). */
    fun hasMonitoringPermission(context: Context): Boolean = hasReceiveSms(context)

    /** True when match notifications may be posted (always true below API 33). */
    fun hasNotificationsPermission(context: Context): Boolean =
        android.os.Build.VERSION.SDK_INT < 33 || hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)

    private fun hasPermission(context: Context, permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
