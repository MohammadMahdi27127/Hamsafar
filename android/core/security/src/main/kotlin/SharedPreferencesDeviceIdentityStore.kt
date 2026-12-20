package app.hamsafar.android.core.security

import android.content.Context
import java.util.UUID

/**
 * SharedPreferences-backed [DeviceIdentityStore]. The installation id is a
 * random UUID generated once; the server device id is only written from
 * authenticated backend responses. No token or secret is stored here.
 */
class SharedPreferencesDeviceIdentityStore(
    context: Context,
    preferencesName: String = "hamsafar_device_identity",
) : DeviceIdentityStore {

    private val preferences = context.applicationContext
        .getSharedPreferences(preferencesName, Context.MODE_PRIVATE)

    @Synchronized
    override fun installationId(): String {
        preferences.getString(KEY_INSTALLATION_ID, null)?.takeIf { it.isNotBlank() }?.let {
            return it
        }
        val generated = UUID.randomUUID().toString()
        preferences.edit().putString(KEY_INSTALLATION_ID, generated).commit()
        return preferences.getString(KEY_INSTALLATION_ID, null) ?: generated
    }

    override fun serverDeviceId(): String? =
        preferences.getString(KEY_SERVER_DEVICE_ID, null)?.takeIf { it.isNotBlank() }

    override fun storeServerDeviceId(deviceId: String) {
        preferences.edit().putString(KEY_SERVER_DEVICE_ID, deviceId).apply()
    }

    private companion object {
        const val KEY_INSTALLATION_ID = "installation_id"
        const val KEY_SERVER_DEVICE_ID = "server_device_id"
    }
}
