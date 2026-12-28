package app.hamsafar.android.feature.auth

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.HamsafarApiTransport
import app.hamsafar.android.core.network.SessionManager
import app.hamsafar.android.core.network.SessionState
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.security.SecureStorageErrorReason
import app.hamsafar.android.core.security.SecureStorageException
import app.hamsafar.android.core.security.SecureTokenStore
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class StubAuthTransport : HamsafarApiTransport {
    override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> = when (request.path) {
        "/api/v1/auth/otp/request" -> AppResult.Success(
            ApiResponse(
                200,
                """{"correlation_id":"corr-1","resend_after":"2030-01-01T00:00:00Z","expires_at":"2030-01-01T00:02:00Z","delivery_status":"delivered"}""",
            ),
        )
        "/api/v1/auth/otp/verify" -> {
            val payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("""{"uid":"u-42","exp":4102444800}""".toByteArray())
            AppResult.Success(
                ApiResponse(
                    200,
                    """{"access_token":"hsa1.$payload.sig","refresh_token":"refresh-new","user_id":"u-42","device_id":"dev-1","session_id":"sess-1"}""",
                ),
            )
        }
        else -> AppResult.Success(ApiResponse(404, "{}"))
    }
}

private class StubDeviceIdentity : DeviceIdentityStore {
    var serverId: String? = null
    override fun installationId(): String = "33333333-3333-3333-3333-333333333333"
    override fun serverDeviceId(): String? = serverId
    override fun storeServerDeviceId(deviceId: String) { serverId = deviceId }
}

private class RecordingTokenStore(
    var access: String? = null,
    var refresh: String? = null,
    var onStorePair: ((String, String) -> Unit)? = null,
    var onLoadAccess: ((Int) -> String?)? = null,
    var onLoadRefresh: ((Int) -> String?)? = null,
) : SecureTokenStore {
    var clearCalls: Int = 0
    var storePairCalls: Int = 0
    private var accessReads = 0
    private var refreshReads = 0

    override suspend fun loadAccessToken(): String? {
        accessReads++
        onLoadAccess?.let { return it(accessReads) }
        return access
    }

    override suspend fun storeAccessToken(token: String) {
        access = token
    }

    override suspend fun loadRefreshToken(): String? {
        refreshReads++
        onLoadRefresh?.let { return it(refreshReads) }
        return refresh
    }

    override suspend fun storeRefreshToken(token: String) {
        refresh = token
    }

    override suspend fun storeTokenPair(accessToken: String, refreshToken: String) {
        storePairCalls++
        onStorePair?.invoke(accessToken, refreshToken)
        access = accessToken
        refresh = refreshToken
    }

    override suspend fun clearAll() {
        clearCalls++
        access = null
        refresh = null
    }
}

class AuthViewModelPersistenceTest {

    private fun runOtpFlow(tokens: RecordingTokenStore): Triple<AuthViewModel, SessionManager, CoroutineScope> {
        val transport = StubAuthTransport()
        val device = StubDeviceIdentity()
        val session = SessionManager(transport, tokens, device, devAuthEnabled = false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val vm = AuthViewModel(AuthApiClient(transport), tokens, session, scope)
        vm.requestOtp("09121234567", device.installationId())
        vm.verifyOtp("123456", device.installationId())
        return Triple(vm, session, scope)
    }

    @Test
    fun successfulVerifyPersistsAtomicallyAndPublishesAuthenticated() = runBlocking {
        val tokens = RecordingTokenStore()
        val (vm, session, scope) = runOtpFlow(tokens)
        try {
            assertEquals(1, tokens.storePairCalls)
            assertEquals(0, tokens.clearCalls)
            assertEquals(AuthState.Authenticated, vm.authState.value)
            assertEquals(SessionState.AUTHENTICATED, session.sessionState.value)
            assertEquals("account:u-42", session.currentAccountOwnerKey)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun storePairFailureNeverClearsPriorCredentialsOrPublishesAuthenticated() = runBlocking {
        val tokens = RecordingTokenStore(
            access = "prior-access",
            refresh = "prior-refresh",
            onStorePair = { _, _ ->
                throw SecureStorageException(SecureStorageErrorReason.WRITE_FAILED, "commit failed")
            },
        )
        val (vm, session, scope) = runOtpFlow(tokens)
        try {
            assertTrue(vm.authState.value is AuthState.OtpError)
            assertTrue((vm.authState.value as AuthState.OtpError).message.contains("write_failed"))
            assertEquals(0, tokens.clearCalls)
            assertEquals("prior-access", tokens.access)
            assertEquals("prior-refresh", tokens.refresh)
            assertNotEquals(SessionState.AUTHENTICATED, session.sessionState.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun readbackAccessStorageFailureNeverClearsCredentials() = runBlocking {
        val tokens = RecordingTokenStore(
            onLoadAccess = {
                throw SecureStorageException(SecureStorageErrorReason.DECRYPT_FAILED, "bad tag")
            },
        )
        val (vm, session, scope) = runOtpFlow(tokens)
        try {
            assertTrue(vm.authState.value is AuthState.OtpError)
            assertTrue((vm.authState.value as AuthState.OtpError).message.contains("decrypt_failed"))
            assertEquals(0, tokens.clearCalls)
            assertNotEquals(SessionState.AUTHENTICATED, session.sessionState.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun readbackRefreshStorageFailureNeverClearsCredentials() = runBlocking {
        val tokens = RecordingTokenStore(
            onLoadRefresh = {
                throw SecureStorageException(SecureStorageErrorReason.KEYSTORE_KEY_INVALIDATED, "invalidated")
            },
        )
        val (vm, session, scope) = runOtpFlow(tokens)
        try {
            assertTrue(vm.authState.value is AuthState.OtpError)
            assertTrue((vm.authState.value as AuthState.OtpError).message.contains("keystore_key_invalidated"))
            assertEquals(0, tokens.clearCalls)
            assertNotEquals(SessionState.AUTHENTICATED, session.sessionState.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun readbackMismatchNeverClearsCredentials() = runBlocking {
        val tokens = RecordingTokenStore(
            onLoadAccess = { "wrong-value" },
        )
        val (vm, session, scope) = runOtpFlow(tokens)
        try {
            assertTrue(vm.authState.value is AuthState.OtpError)
            assertEquals(0, tokens.clearCalls)
            assertNotEquals(SessionState.AUTHENTICATED, session.sessionState.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun notifyAuthenticatedStorageFailureNeverClearsOrSwitchesScope() = runBlocking {
        lateinit var tokens: RecordingTokenStore
        tokens = RecordingTokenStore(
            // First read (inside AuthViewModel read-back) succeeds; second read
            // (inside SessionManager.notifyAuthenticatedResult) fails!
            onLoadAccess = { count ->
                if (count == 1) tokens.access
                else throw SecureStorageException(SecureStorageErrorReason.KEYSTORE_ERROR, "transient keystore")
            },
        )
        val (vm, session, scope) = runOtpFlow(tokens)
        try {
            assertTrue(vm.authState.value is AuthState.OtpError)
            assertTrue((vm.authState.value as AuthState.OtpError).message.contains("keystore_error"))
            assertEquals(0, tokens.clearCalls)
            assertEquals(SessionState.INITIALIZATION_FAILED, session.sessionState.value)
            assertNull(session.currentAccountOwnerKey)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cancellationDuringReadbackNeverClearsCredentials() = runBlocking {
        val tokens = RecordingTokenStore(
            access = "prior-access",
            refresh = "prior-refresh",
            onLoadAccess = { throw CancellationException("cancelled") },
        )
        val (vm, session, scope) = runOtpFlow(tokens)
        try {
            assertNotEquals(AuthState.Authenticated, vm.authState.value)
            assertNotEquals(SessionState.AUTHENTICATED, session.sessionState.value)
            assertEquals(0, tokens.clearCalls)
        } finally {
            scope.cancel()
        }
    }
}
