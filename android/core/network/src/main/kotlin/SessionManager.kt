package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.security.SecureTokenStore
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * Observer for the authenticated local account scope. [currentOwnerKey] is an
 * opaque local isolation key (never sent to the backend); null means no
 * authenticated account is loaded.
 */
fun interface AccountScopeListener {
    fun onAccountScopeChanged(previousOwnerKey: String?, currentOwnerKey: String?)
}

/** Explicit session lifecycle states exposed to features. */
enum class SessionState {
    UNINITIALIZED,
    INITIALIZING,
    AUTHENTICATED,
    REFRESHING,
    UNAUTHENTICATED,
    INITIALIZATION_FAILED,
}

/** Typed result of a session establishment attempt. Never contains raw tokens. */
sealed interface SessionResult {
    data object Success : SessionResult
    data object NoCredentials : SessionResult
    data object DevelopmentAuthenticationDisabled : SessionResult
    data class NetworkFailure(val retryable: Boolean) : SessionResult
    data class BackendFailure(val statusCode: Int) : SessionResult
    data class StorageFailure(val stage: String) : SessionResult
    data class MalformedResponse(val stage: String) : SessionResult
    data object InvalidRefreshToken : SessionResult
    data object Cancelled : SessionResult
    data class UnexpectedFailure(val stage: String) : SessionResult
}

/**
 * Backend session lifecycle over the relative API transport:
 * - development bootstrap (`/auth/dev/session`) only when explicitly enabled
 *   by build/runtime configuration (backend refuses it in production);
 * - OTP authentication (`/auth/otp/request` + `/auth/otp/verify`) for production;
 * - refresh rotation (`/auth/token/refresh`) with single-flight protection
 *   so concurrent 401s never replay the same refresh token;
 * - device registration (`/devices/register`) and logout.
 *
 * Tokens live only in [SecureTokenStore]; the server device id lives in
 * [DeviceIdentityStore]. Errors are returned as typed results — never thrown
 * into UI or logged with credentials.
 */
class SessionManager(
    private val baseTransport: HamsafarApiTransport,
    private val tokenStore: SecureTokenStore,
    private val deviceIdentityStore: DeviceIdentityStore,
    private val devAuthEnabled: Boolean,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) : SessionTokenProvider {

    private val refreshMutex = Mutex()
    private val initializationMutex = Mutex()
    private val accountScopeListeners = CopyOnWriteArrayList<AccountScopeListener>()
    private val sessionEpoch = AtomicLong(0L)

    @Volatile
    private var accountOwnerKey: String? = null

    /** Local owner key for the authenticated account, or null when signed out. */
    val currentAccountOwnerKey: String? get() = accountOwnerKey

    private val _sessionState = MutableStateFlow(SessionState.UNINITIALIZED)
    val sessionState: StateFlow<SessionState> = _sessionState.asStateFlow()

    private class InitFlight(val deferred: CompletableDeferred<SessionResult>)

    @Volatile
    private var inFlightInitialization: InitFlight? = null

    fun addAccountScopeListener(listener: AccountScopeListener) {
        accountScopeListeners.addIfAbsent(listener)
    }

    fun removeAccountScopeListener(listener: AccountScopeListener) {
        accountScopeListeners.remove(listener)
    }

    /** Establish a usable session at app start when possible. */
    suspend fun ensureSession(): Boolean {
        return when (awaitSession()) {
            SessionResult.Success -> true
            else -> false
        }
    }

    /**
     * Single-flight session readiness. Concurrent callers share the same
     * initialization attempt. The creator performs bootstrap/restore/refresh;
     * all other callers await the shared [CompletableDeferred]. A usable stored
     * session returns immediately without bootstrapping.
     */
    override suspend fun awaitSession(): SessionResult {
        val fast = readUsableSession()
        when (fast) {
            is FastSession.Usable -> {
                bindScopeFromAccessToken(fast.accessToken)
                publishState(SessionState.AUTHENTICATED)
                return SessionResult.Success
            }
            is FastSession.NeedsRefresh -> return refreshSessionResult()
            is FastSession.Missing -> Unit
            is FastSession.StorageError -> {
                publishState(SessionState.INITIALIZATION_FAILED)
                return SessionResult.StorageFailure("token_load")
            }
        }

        val (flight, isCreator) = initializationMutex.withLock {
            val current = inFlightInitialization
            if (current != null) {
                current to false
            } else {
                InitFlight(CompletableDeferred()).also { inFlightInitialization = it } to true
            }
        }
        if (!isCreator) {
            return flight.deferred.await()
        }

        var result: SessionResult
        try {
            result = performInitialization()
        } catch (e: CancellationException) {
            publishState(SessionState.UNAUTHENTICATED)
            flight.deferred.complete(SessionResult.Cancelled)
            throw e
        } catch (_: Exception) {
            publishState(SessionState.INITIALIZATION_FAILED)
            result = SessionResult.UnexpectedFailure("initialization")
        } finally {
            initializationMutex.withLock {
                if (inFlightInitialization === flight) {
                    inFlightInitialization = null
                }
            }
        }
        if (!flight.deferred.isCompleted) {
            flight.deferred.complete(result)
        }
        return result
    }

    private sealed interface FastSession {
        data class Usable(val accessToken: String) : FastSession
        data class NeedsRefresh(val refreshToken: String) : FastSession
        data object Missing : FastSession
        data class StorageError(val stage: String) : FastSession
    }

    private suspend fun readUsableSession(): FastSession {
        val access = try {
            tokenStore.loadAccessToken()
        } catch (_: Exception) {
            ChatDiagnostics.w("session init: access token load failed")
            return FastSession.StorageError("token_load")
        }
        val refresh = try {
            tokenStore.loadRefreshToken()
        } catch (_: Exception) {
            ChatDiagnostics.w("session init: refresh token load failed")
            return FastSession.StorageError("token_load")
        }
        if (access != null && refresh != null) {
            return if (isAccessTokenExpired(access)) {
                ChatDiagnostics.d("session init: stored access token expired, refresh required")
                FastSession.NeedsRefresh(refresh)
            } else {
                ChatDiagnostics.d("session init: existing stored session found")
                FastSession.Usable(access)
            }
        }
        if (refresh != null) {
            ChatDiagnostics.d("session init: refresh token exists without access token, refresh required")
            return FastSession.NeedsRefresh(refresh)
        }
        if (access != null) {
            ChatDiagnostics.w("session init: partial token state detected, clearing safely")
            safeClearTokens()
            return FastSession.Missing
        }
        return FastSession.Missing
    }

    private suspend fun performInitialization(): SessionResult {
        publishState(SessionState.INITIALIZING)
        val fast = readUsableSession()
        when (fast) {
            is FastSession.Usable -> {
                bindScopeFromAccessToken(fast.accessToken)
                publishState(SessionState.AUTHENTICATED)
                return SessionResult.Success
            }
            is FastSession.NeedsRefresh -> return refreshSessionResult()
            is FastSession.StorageError -> {
                publishState(SessionState.INITIALIZATION_FAILED)
                return SessionResult.StorageFailure("token_load")
            }
            is FastSession.Missing -> Unit
        }

        // No stored session. In production the user must authenticate via OTP.
        // In explicitly enabled development environments, bootstrap via dev session.
        if (!devAuthEnabled) {
            ChatDiagnostics.w("session init: no stored session and development bootstrap is disabled")
            publishState(SessionState.UNAUTHENTICATED)
            return SessionResult.DevelopmentAuthenticationDisabled
        }
        return bootstrapDevSession()
    }

    private suspend fun refreshSessionResult(): SessionResult {
        publishState(SessionState.REFRESHING)
        val outcome = refreshInternal(failedAccessToken = null, publishStates = true)
        return when (outcome) {
            RefreshOutcome.Success, RefreshOutcome.AlreadyRefreshed -> SessionResult.Success
            RefreshOutcome.NoRefreshToken -> {
                safeClearTokens()
                updateAccountScope(null)
                publishState(SessionState.UNAUTHENTICATED)
                SessionResult.InvalidRefreshToken
            }
            RefreshOutcome.InvalidOrExpired -> SessionResult.InvalidRefreshToken
            is RefreshOutcome.NetworkFailure -> SessionResult.NetworkFailure(outcome.retryable)
            is RefreshOutcome.BackendFailure -> SessionResult.BackendFailure(outcome.statusCode)
            is RefreshOutcome.StorageFailure -> SessionResult.StorageFailure(outcome.stage)
            RefreshOutcome.MalformedResponse -> SessionResult.MalformedResponse("refresh")
            RefreshOutcome.LoggedOut -> SessionResult.Cancelled
        }
    }

    // ── Public lifecycle callbacks (called after external authentication) ─────

    /**
     * Programmatically update the account scope.
     * Called after OTP authentication succeeds and tokens are persisted.
     */
    fun updateAccountScope(newOwnerKey: String?) {
        val previous = accountOwnerKey
        if (previous == newOwnerKey) return
        accountOwnerKey = newOwnerKey
        for (listener in accountScopeListeners) {
            runCatching { listener.onAccountScopeChanged(previous, newOwnerKey) }
        }
    }

    /**
     * Notify the SessionManager that tokens were stored externally
     * (e.g. after OTP verification via [AuthViewModel]) so it transitions to
     * the Authenticated state and unblocks any awaiting callers.
     *
     * SECURITY: the authenticated state is NEVER published unless a complete,
     * readable access+refresh token pair exists in the shared [SecureTokenStore].
     * A partial or missing pair clears any residual token state and publishes
     * UNAUTHENTICATED instead — this also guarantees a late login result can
     * never resurrect a session after logout cleared the store.
     *
     * Returns true only when the authenticated state was actually published.
     */
    suspend fun notifyAuthenticated(serverDeviceId: String? = null): Boolean {
        val access = try {
            tokenStore.loadAccessToken()
        } catch (_: Exception) {
            ChatDiagnostics.w("session notify: access token read failed")
            null
        }
        val refresh = try {
            tokenStore.loadRefreshToken()
        } catch (_: Exception) {
            ChatDiagnostics.w("session notify: refresh token read failed")
            null
        }
        if (access.isNullOrBlank() || refresh.isNullOrBlank()) {
            safeClearTokens()
            updateAccountScope(null)
            publishState(SessionState.UNAUTHENTICATED)
            ChatDiagnostics.w("session notify: rejected authenticated transition without stored token pair")
            return false
        }
        if (!serverDeviceId.isNullOrBlank() && serverDeviceId != "null") {
            runCatching { deviceIdentityStore.storeServerDeviceId(serverDeviceId) }
        }
        publishState(SessionState.AUTHENTICATED)
        ChatDiagnostics.d("session notify: authenticated state published after external token persist")
        return true
    }

    // ── Development bootstrap (not for production) ────────────────────────────

    suspend fun bootstrapDevSession(): SessionResult = bootstrapDevSessionResult()

    private suspend fun bootstrapDevSessionResult(): SessionResult {
        if (!devAuthEnabled) {
            publishState(SessionState.UNAUTHENTICATED)
            return SessionResult.DevelopmentAuthenticationDisabled
        }
        val epoch = sessionEpoch.get()
        val body = try {
            JSONObject()
                .put("installation_id", deviceIdentityStore.installationId())
                .put("platform", "android")
                .toString()
        } catch (_: Exception) {
            publishState(SessionState.INITIALIZATION_FAILED)
            return SessionResult.UnexpectedFailure("bootstrap_request_build")
        }
        ChatDiagnostics.d("session bootstrap: POST /api/v1/auth/dev/session")
        val result = baseTransport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/auth/dev/session",
                headers = JSON_HEADERS,
                bodyJson = body,
            ),
        )
        return when (result) {
            is AppResult.Failure -> {
                ChatDiagnostics.w(
                    "session bootstrap: network failure code=${result.error.code} retryable=${result.error.retryable}"
                )
                publishState(SessionState.INITIALIZATION_FAILED)
                SessionResult.NetworkFailure(result.error.retryable)
            }
            is AppResult.Success -> handleBootstrapResponse(result.value, epoch)
        }
    }

    private suspend fun handleBootstrapResponse(response: ApiResponse, expectedEpoch: Long): SessionResult {
        ChatDiagnostics.d("session bootstrap: response status=${response.statusCode}")
        if (response.statusCode !in 200..299) {
            publishState(SessionState.INITIALIZATION_FAILED)
            return SessionResult.BackendFailure(response.statusCode)
        }
        return when (val apply = applyTokenPair(response, expectedEpoch)) {
            ApplyTokenResult.Success -> {
                publishState(SessionState.AUTHENTICATED)
                SessionResult.Success
            }
            ApplyTokenResult.Malformed -> {
                publishState(SessionState.INITIALIZATION_FAILED)
                SessionResult.MalformedResponse("bootstrap")
            }
            is ApplyTokenResult.StorageFailure -> {
                publishState(SessionState.INITIALIZATION_FAILED)
                SessionResult.StorageFailure(apply.stage)
            }
            ApplyTokenResult.EpochChanged -> {
                publishState(SessionState.UNAUTHENTICATED)
                SessionResult.Cancelled
            }
        }
    }

    // ── Token access ──────────────────────────────────────────────────────────

    override suspend fun currentAccessToken(): String? = try {
        tokenStore.loadAccessToken()
    } catch (_: Exception) {
        ChatDiagnostics.w("session token load: access token read failed")
        null
    }

    override suspend fun refreshAccessToken(): Boolean = refreshAccessToken(failedAccessToken = null)

    override suspend fun refreshAccessToken(failedAccessToken: String?): Boolean {
        val outcome = refreshInternal(failedAccessToken, publishStates = false)
        return outcome == RefreshOutcome.Success || outcome == RefreshOutcome.AlreadyRefreshed
    }

    private sealed interface RefreshOutcome {
        data object Success : RefreshOutcome
        data object AlreadyRefreshed : RefreshOutcome
        data object NoRefreshToken : RefreshOutcome
        data object InvalidOrExpired : RefreshOutcome
        data class NetworkFailure(val retryable: Boolean) : RefreshOutcome
        data class BackendFailure(val statusCode: Int) : RefreshOutcome
        data class StorageFailure(val stage: String) : RefreshOutcome
        data object MalformedResponse : RefreshOutcome
        data object LoggedOut : RefreshOutcome
    }

    private suspend fun refreshInternal(failedAccessToken: String?, publishStates: Boolean): RefreshOutcome {
        val seenAccessToken = try {
            tokenStore.loadAccessToken()
        } catch (_: Exception) {
            ChatDiagnostics.w("session refresh: access token read failed")
            return RefreshOutcome.StorageFailure("token_load")
        }
        return refreshMutex.withLock {
            val epoch = sessionEpoch.get()
            val currentAccessToken = try {
                tokenStore.loadAccessToken()
            } catch (_: Exception) {
                ChatDiagnostics.w("session refresh: access token read failed")
                return@withLock RefreshOutcome.StorageFailure("token_load")
            }
            if (failedAccessToken != null) {
                if (currentAccessToken != null && currentAccessToken != failedAccessToken) {
                    return@withLock RefreshOutcome.AlreadyRefreshed
                }
            } else if (currentAccessToken != null && currentAccessToken != seenAccessToken) {
                return@withLock RefreshOutcome.AlreadyRefreshed
            }
            val refreshToken = try {
                tokenStore.loadRefreshToken()
            } catch (_: Exception) {
                ChatDiagnostics.w("session refresh: refresh token read failed")
                return@withLock RefreshOutcome.StorageFailure("token_load")
            } ?: return@withLock RefreshOutcome.NoRefreshToken

            if (publishStates) publishState(SessionState.REFRESHING)
            ChatDiagnostics.d("session refresh: POST /api/v1/auth/token/refresh")
            val body = try {
                JSONObject().put("refresh_token", refreshToken).toString()
            } catch (_: Exception) {
                ChatDiagnostics.w("session refresh: request build failed")
                return@withLock RefreshOutcome.MalformedResponse
            }
            val result = baseTransport.execute(
                ApiRequest(
                    method = "POST",
                    path = "/api/v1/auth/token/refresh",
                    headers = JSON_HEADERS,
                    bodyJson = body,
                ),
            )
            when (result) {
                is AppResult.Failure -> {
                    ChatDiagnostics.w(
                        "session refresh: network failure code=${result.error.code} retryable=${result.error.retryable}"
                    )
                    if (publishStates) publishState(SessionState.INITIALIZATION_FAILED)
                    RefreshOutcome.NetworkFailure(result.error.retryable)
                }
                is AppResult.Success -> {
                    val response = result.value
                    ChatDiagnostics.d("session refresh: response status=${response.statusCode}")
                    if (response.statusCode in 200..299) {
                        when (val apply = applyTokenPair(response, epoch)) {
                            ApplyTokenResult.Success -> {
                                publishState(SessionState.AUTHENTICATED)
                                RefreshOutcome.Success
                            }
                            ApplyTokenResult.Malformed -> {
                                publishState(SessionState.INITIALIZATION_FAILED)
                                RefreshOutcome.MalformedResponse
                            }
                            is ApplyTokenResult.StorageFailure -> {
                                publishState(SessionState.INITIALIZATION_FAILED)
                                RefreshOutcome.StorageFailure(apply.stage)
                            }
                            ApplyTokenResult.EpochChanged -> {
                                publishState(SessionState.UNAUTHENTICATED)
                                RefreshOutcome.LoggedOut
                            }
                        }
                    } else {
                        if (response.statusCode == 400 || response.statusCode == 401) {
                            ChatDiagnostics.w(
                                "session refresh: rejected status=${response.statusCode}, clearing session"
                            )
                            safeClearTokens()
                            updateAccountScope(null)
                            publishState(SessionState.UNAUTHENTICATED)
                            RefreshOutcome.InvalidOrExpired
                        } else {
                            publishState(SessionState.INITIALIZATION_FAILED)
                            RefreshOutcome.BackendFailure(response.statusCode)
                        }
                    }
                }
            }
        }
    }

    // ── Device registration ───────────────────────────────────────────────────

    suspend fun registerDevice(
        appVersion: String? = null,
        osVersion: String? = null,
        deviceLabel: String? = null,
    ): Boolean {
        val accessToken = currentAccessToken() ?: return false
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
                        runCatching { deviceIdentityStore.storeServerDeviceId(deviceId) }
                    }
                    true
                }
            }
        }
    }

    // ── Logout ────────────────────────────────────────────────────────────────

    suspend fun logout(): Boolean {
        sessionEpoch.incrementAndGet()
        val accessToken = currentAccessToken()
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
        safeClearTokens()
        updateAccountScope(null)
        publishState(SessionState.UNAUTHENTICATED)
        ChatDiagnostics.d("session logout: completed local sign-out")
        return succeeded
    }

    // ── Token persistence helpers ─────────────────────────────────────────────

    private sealed interface ApplyTokenResult {
        data object Success : ApplyTokenResult
        data object Malformed : ApplyTokenResult
        data class StorageFailure(val stage: String) : ApplyTokenResult
        data object EpochChanged : ApplyTokenResult
    }

    private suspend fun applyTokenPair(response: ApiResponse, expectedEpoch: Long): ApplyTokenResult {
        if (response.statusCode !in 200..299) return ApplyTokenResult.Malformed
        if (sessionEpoch.get() != expectedEpoch) return ApplyTokenResult.EpochChanged
        val json = try {
            JSONObject(response.bodyJson ?: return ApplyTokenResult.Malformed)
        } catch (_: Exception) {
            return ApplyTokenResult.Malformed
        }
        val accessToken = json.optString("access_token")
        val refreshToken = json.optString("refresh_token")
        if (accessToken.isBlank() || refreshToken.isBlank()) return ApplyTokenResult.Malformed
        try {
            tokenStore.storeAccessToken(accessToken)
        } catch (_: Exception) {
            safeClearTokens()
            ChatDiagnostics.w("session token persist: access token store failed")
            return ApplyTokenResult.StorageFailure("store_access")
        }
        try {
            tokenStore.storeRefreshToken(refreshToken)
        } catch (_: Exception) {
            safeClearTokens()
            ChatDiagnostics.w("session token persist: refresh token store failed")
            return ApplyTokenResult.StorageFailure("store_refresh")
        }
        if (sessionEpoch.get() != expectedEpoch) {
            safeClearTokens()
            return ApplyTokenResult.EpochChanged
        }
        val persistedAccess = try {
            tokenStore.loadAccessToken()
        } catch (_: Exception) {
            safeClearTokens()
            return ApplyTokenResult.StorageFailure("readback_access")
        }
        val persistedRefresh = try {
            tokenStore.loadRefreshToken()
        } catch (_: Exception) {
            safeClearTokens()
            return ApplyTokenResult.StorageFailure("readback_refresh")
        }
        if (persistedAccess != accessToken || persistedRefresh != refreshToken) {
            safeClearTokens()
            ChatDiagnostics.w("session token persist: readback mismatch")
            return ApplyTokenResult.StorageFailure("readback_mismatch")
        }

        val deviceId = json.optString("device_id")
        if (deviceId.isNotBlank() && deviceId != "null") {
            runCatching { deviceIdentityStore.storeServerDeviceId(deviceId) }
        }
        val userId = validUserId(json.optString("user_id")) ?: userIdFromAccessToken(accessToken)
        if (userId != null) {
            updateAccountScope(ownerKeyForUser(userId))
        }
        ChatDiagnostics.d("session token persist: success")
        return ApplyTokenResult.Success
    }

    private suspend fun safeClearTokens() {
        try {
            tokenStore.clearAll()
        } catch (_: Exception) {
            ChatDiagnostics.w("session token clear: failed")
        }
    }

    private fun bindScopeFromAccessToken(accessToken: String) {
        val userId = userIdFromAccessToken(accessToken) ?: return
        updateAccountScope(ownerKeyForUser(userId))
    }

    // ── Token introspection (client-side, never authoritative) ────────────────

    private fun userIdFromAccessToken(token: String): String? {
        return runCatching {
            val parts = token.split('.')
            if (parts.size != 3 || parts[0] != "hsa1") return@runCatching null
            val payload = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            validUserId(JSONObject(payload).optString("uid"))
        }.getOrNull()
    }

    private fun isAccessTokenExpired(token: String): Boolean {
        val expiresAtMs = accessTokenExpiresAtMs(token) ?: return false
        return expiresAtMs <= clockEpochMs()
    }

    private fun accessTokenExpiresAtMs(token: String): Long? {
        return runCatching {
            val parts = token.split('.')
            if (parts.size != 3 || parts[0] != "hsa1") return@runCatching null
            val payload = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            val exp = JSONObject(payload).optLong("exp", 0L)
            if (exp <= 0L) return@runCatching null
            exp * 1000L
        }.getOrNull()
    }

    private fun validUserId(raw: String?): String? =
        raw?.trim()?.takeIf { it.isNotEmpty() && it != "null" && it.length <= 200 }

    private fun ownerKeyForUser(userId: String): String = "account:$userId"

    private fun publishState(state: SessionState) {
        _sessionState.value = state
    }

    private companion object {
        val JSON_HEADERS = mapOf("Content-Type" to "application/json")
    }
}
