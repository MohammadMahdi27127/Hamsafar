package app.hamsafar.android.core.security

/**
 * Stable installation identity (client-generated random UUID, never a
 * hardware identifier) plus the server-assigned device id returned by the
 * backend after registration. Neither value is a secret; tokens stay in
 * [SecureTokenStore].
 */
interface DeviceIdentityStore {
    /** Random per-install UUID; created once and persisted. */
    fun installationId(): String

    /** Server-assigned device UUID once a session/registration succeeded. */
    fun serverDeviceId(): String?

    fun storeServerDeviceId(deviceId: String)
}
