package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.security.SecureTokenStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Observer for the authenticated local account scope. [currentOwnerKey] is an
 * opaque local isolation key (never sent to the backend); null means no
 * authenticated account is loaded.
 */
fun interface AccountScopeListener {
    fun onAccountScopeChanged(previousOwnerKey: String?, currentOwnerKey: String?)
}

/**
 * Backend session lifecycle over the relative API transport:
 * - development bootstrap (`/auth/dev/session`) only when explicitly enabled
 *   by build/runtime configuration (backend refuses it in production);
 * - refresh rotation (`/auth/token/refresh`) with single-flight protection
 *   so concurrent 401s never replay the same refresh token;
 * - device registration (`/devices/register`) and logout.
 *
 * Tokens live only in [SecureTokenStore]; the server device id lives in
 * [DeviceIdentityStore]. Errors are returned as booleans/AppResult — never
 * thrown into UI or logged with credentials.
 */
class SessionManager(
    private val baseTransport: HamsafarApiTransport,
    private val tokenStore: SecureTokenStore,
    private val deviceIdentityStore: DeviceIdentityStore,
    private val devAuthEnabled: Boolean,
) : SessionTokenProvider {

    private val refreshMutex = Mutex()
    private val accountScopeListeners = CopyOnWriteArrayList<AccountScopeListener>()

    @Volatile
    private var accountOwnerKey: String? = null

    /** Local owner key for the authenticated account, or null when signed out. */
    val currentAccountOwnerKey: String? get() = accountOwnerKey

    fun addAccountScopeListener(listener: AccountScopeListener) {
        accountScopeListeners.addIfAbsent(listener)
    }

    fun removeAccountScopeListener(listener: AccountScopeListener) {
        accountScopeListeners.remove(listener)
    }

    /** Establish a usable session at app start when possible. */
    suspend fun ensureSession(): Boolean {
        val access = tokenStore.loadAccessToken()
        if (access != null && tokenStore.loadRefreshToken() != null) {
            bindScopeFromAccessToken(access)
            return true
        }
        if (tokenStore.loadRefreshToken() != null) {
            return refreshAccessToken()
        }
        return if (devAuthEnabled) bootstrapDevSession() else false
    }

    suspend fun bootstrapDevSession(): Boolean {
        if (!devAuthEnabled) return false
        val body = JSONObject()
            .put("installation_id", deviceIdentityStore.installationId())
            .put("platform", "android")
            .toString()
        val result = baseTransport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/auth/dev/session",
                headers = JSON_HEADERS,
                bodyJson = body,
            ),
        )
        return when (result) {
            is AppResult.Failure -> false
            is AppResult.Success -> applyTokenPair(result.value)
        }
    }

    override suspend fun currentAccessToken(): String? = tokenStore.loadAccessToken()

    override suspend fun refreshAccessToken(): Boolean {
        val seenAccessToken = tokenStore.loadAccessToken()
        return refreshMutex.withLock {
            val currentAccessToken = tokenStore.loadAccessToken()
            if (currentAccessToken != null && currentAccessToken != seenAccessToken) {
                // Another caller already refreshed while we waited.
                return@withLock true
            }
            val refreshToken = tokenStore.loadRefreshToken() ?: return@withLock false
            val body = JSONObject().put("refresh_token", refreshToken).toString()
            val result = baseTransport.execute(
                ApiRequest(
                    method = "POST",
                    path = "/api/v1/auth/token/refresh",
                    headers = JSON_HEADERS,
                    bodyJson = body,
                ),
            )
            when (result) {
                is AppResult.Failure -> false
                is AppResult.Success -> {
                    val response = result.value
                    if (response.statusCode in 200..299) {
                        applyTokenPair(response)
                    } else {
                        if (response.statusCode == 400 || response.statusCode == 401) {
                            tokenStore.clearAll()
                            updateAccountScope(null)
                        }
                        false
                    }
                }
            }
        }
    }

    suspend fun registerDevice(
        appVersion: String? = null,
        osVersion: String? = null,
        deviceLabel: String? = null,
    ): Boolean {
        val accessToken = tokenStore.loadAccessToken() ?: return false
        val payload = JSONObject()
            .put("installation_id", deviceIdentityStore.installationId())
            .put("platform", "android")
        if (!appVersion.isNullOrBlank()) payload.put("app_version", appVersion)
        if (!osVersion.isNullOrBlank()) payload.put("os_version", osVersion)
        if (!deviceLabel.isNullOrBlank()) payload.put("device_label", deviceLabel)
        val result = baseTransport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/devices/register",
                headers = mapOf(
                    "Authorization" to "Bearer $accessToken",
                    "Content-Type" to "application/json",
                ),
                bodyJson = payload.toString(),
            ),
        )
        return when (result) {
            is AppResult.Failure -> false
            is AppResult.Success -> {
                val response = result.value
                if (response.statusCode !in 200..299) {
                    false
                } else {
                    val deviceId = runCatching {
                        JSONObject(response.bodyJson ?: "").optString("id")
                    }.getOrDefault("")
                    if (deviceId.isNotBlank()) {
                        deviceIdentityStore.storeServerDeviceId(deviceId)
                    }
                    true
                }
            }
        }
    }

    suspend fun logout(): Boolean {
        val accessToken = tokenStore.loadAccessToken()
        val succeeded = if (accessToken != null) {
            val result = baseTransport.execute(
                ApiRequest(
                    method = "POST",
                    path = "/api/v1/auth/logout",
                    headers = mapOf("Authorization" to "Bearer $accessToken"),
                    bodyJson = "{}",
                ),
            )
            result is AppResult.Success && result.value.statusCode in 200..299
        } else {
            false
        }
        tokenStore.clearAll()
        updateAccountScope(null)
        return succeeded
    }

    private suspend fun applyTokenPair(response: ApiResponse): Boolean {
        if (response.statusCode !in 200..299) return false
        return try {
            val json = JSONObject(response.bodyJson ?: return false)
            val accessToken = json.optString("access_token")
            val refreshToken = json.optString("refresh_token")
            if (accessToken.isBlank() || refreshToken.isBlank()) return false
            tokenStore.storeAccessToken(accessToken)
            tokenStore.storeRefreshToken(refreshToken)
            val deviceId = json.optString("device_id")
            if (deviceId.isNotBlank() && deviceId != "null") {
                deviceIdentityStore.storeServerDeviceId(deviceId)
            }
            val userId = validUserId(json.optString("user_id")) ?: userIdFromAccessToken(accessToken)
            if (userId != null) {
                // Scope is derived locally from the verified session response or
                // the signed backend token payload. The backend still validates
                // every request independently; this is isolation, not auth.
                updateAccountScope(ownerKeyForUser(userId))
            }
            true
        } catch (error: Exception) {
            false
        }
    }

    private fun bindScopeFromAccessToken(accessToken: String) {
        val userId = userIdFromAccessToken(accessToken) ?: return
        updateAccountScope(ownerKeyForUser(userId))
    }

    private fun userIdFromAccessToken(token: String): String? {
        return runCatching {
            val parts = token.split('.')
            if (parts.size != 3 || parts[0] != "hsa1") return@runCatching null
            val payload = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            validUserId(JSONObject(payload).optString("uid"))
        }.getOrNull()
    }

    private fun validUserId(raw: String?): String? =
        raw?.trim()?.takeIf { it.isNotEmpty() && it != "null" && it.length <= 200 }

    private fun ownerKeyForUser(userId: String): String = "account:$userId"

    private fun updateAccountScope(newOwnerKey: String?) {
        val previous = accountOwnerKey
        if (previous == newOwnerKey) return
        accountOwnerKey = newOwnerKey
        for (listener in accountScopeListeners) {
            runCatching { listener.onAccountScopeChanged(previous, newOwnerKey) }
        }
    }

    private companion object {
        val JSON_HEADERS = mapOf("Content-Type" to "application/json")
    }
}
