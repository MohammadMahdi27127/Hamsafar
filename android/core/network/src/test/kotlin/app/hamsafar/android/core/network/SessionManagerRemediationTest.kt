package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.security.SecureStorageErrorReason
import app.hamsafar.android.core.security.SecureStorageException
import app.hamsafar.android.core.security.SecureTokenStore
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private fun makeJwt(expSeconds: Long, uid: String = "user-1"): String {
    val payload = Base64.getUrlEncoder().withoutPadding()
        .encodeToString("""{"uid":"$uid","exp":$expSeconds}""".toByteArray())
    return "hsa1.$payload.sig"
}

private class ScriptedDeviceStore : DeviceIdentityStore {
    var serverId: String? = null
    override fun installationId(): String = "22222222-2222-2222-2222-222222222222"
    override fun serverDeviceId(): String? = serverId
    override fun storeServerDeviceId(deviceId: String) { serverId = deviceId }
}

private class FaultyTokenStore(
    var access: String? = null,
    var refresh: String? = null,
    var onLoadAccess: (() -> Unit)? = null,
    var onLoadRefresh: (() -> Unit)? = null,
    var onStorePair: ((String, String) -> Unit)? = null,
) : SecureTokenStore {
    var clearCalls: Int = 0
    var storePairCalls: Int = 0

    override suspend fun loadAccessToken(): String? {
        onLoadAccess?.invoke()
        return access
    }

    override suspend fun storeAccessToken(token: String) {
        access = token
    }

    override suspend fun loadRefreshToken(): String? {
        onLoadRefresh?.invoke()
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

private class FailingTransport(private val error: AppError) : HamsafarApiTransport {
    override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> =
        AppResult.Failure(error)
}

class SessionManagerRemediationTest {

    @Test
    fun cancellationDuringTokenReadIsRethrownAndNeverPoisonsSessionState() = runBlocking {
        val pastExp = System.currentTimeMillis() / 1000 - 300
        val tokens = FaultyTokenStore(
            access = makeJwt(pastExp),
            refresh = "valid-refresh",
            onLoadAccess = { throw CancellationException("compose recomposed") },
        )
        val server = ScriptedArvanServer()
        val session = SessionManager(
            baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", server.client()),
            tokenStore = tokens,
            deviceIdentityStore = ScriptedDeviceStore(),
            devAuthEnabled = false,
        )

        try {
            session.awaitSession()
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // expected
        }
        assertEquals(SessionState.UNINITIALIZED, session.sessionState.value)
        assertEquals(0, tokens.clearCalls)
        assertNotNull(tokens.refresh)
    }

    @Test
    fun cancellationDuringNotifyAuthenticatedDoesNotWipeJustSavedTokens() = runBlocking {
        val tokens = FaultyTokenStore(
            access = "fresh-access",
            refresh = "fresh-refresh",
            onLoadAccess = { throw CancellationException("cancelled") },
        )
        val session = SessionManager(
            baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", ScriptedArvanServer().client()),
            tokenStore = tokens,
            deviceIdentityStore = ScriptedDeviceStore(),
            devAuthEnabled = false,
        )

        try {
            session.notifyAuthenticated(serverDeviceId = "dev-1")
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // expected
        }
        assertEquals(0, tokens.clearCalls)
        assertEquals("fresh-access", tokens.access)
        assertEquals("fresh-refresh", tokens.refresh)
    }

    @Test
    fun networkOutageDuringRefreshPreservesTokensAndPublishesOfflineRetryable() = runBlocking {
        val pastExp = System.currentTimeMillis() / 1000 - 600
        val tokens = FaultyTokenStore(
            access = makeJwt(pastExp),
            refresh = "still-valid-refresh",
        )
        val transport = FailingTransport(AppError("NETWORK_ERROR", "offline", retryable = true))
        val session = SessionManager(
            baseTransport = transport,
            tokenStore = tokens,
            deviceIdentityStore = ScriptedDeviceStore(),
            devAuthEnabled = false,
        )

        val result = session.awaitSession()
        assertTrue(result is SessionResult.NetworkFailure)
        assertEquals(SessionState.OFFLINE_RETRYABLE, session.sessionState.value)
        assertEquals(0, tokens.clearCalls)
        assertEquals("still-valid-refresh", tokens.refresh)
    }

    @Test
    fun backend5xxAnd429DuringRefreshPreserveTokensAndStayOfflineRetryable() = runBlocking {
        val pastExp = System.currentTimeMillis() / 1000 - 600
        for (status in listOf(429, 500, 503)) {
            val server = ScriptedArvanServer()
            server.enqueueJson(status, """{"error":{"code":"SERVER_ERROR","message":"busy"}}""")
            val tokens = FaultyTokenStore(
                access = makeJwt(pastExp),
                refresh = "refresh-30d",
            )
            val session = SessionManager(
                baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", server.client()),
                tokenStore = tokens,
                deviceIdentityStore = ScriptedDeviceStore(),
                devAuthEnabled = false,
            )

            val result = session.awaitSession()
            assertTrue(result is SessionResult.BackendFailure)
            assertEquals(SessionState.OFFLINE_RETRYABLE, session.sessionState.value)
            assertEquals(0, tokens.clearCalls)
            assertEquals("refresh-30d", tokens.refresh)
        }
    }

    @Test
    fun nonAuth400DuringRefreshDoesNotClearStoredTokens() = runBlocking {
        val pastExp = System.currentTimeMillis() / 1000 - 600
        val server = ScriptedArvanServer()
        server.enqueueJson(400, """{"error":{"code":"VALIDATION_ERROR","message":"bad payload"}}""")
        val tokens = FaultyTokenStore(
            access = makeJwt(pastExp),
            refresh = "refresh-keep",
        )
        val session = SessionManager(
            baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", server.client()),
            tokenStore = tokens,
            deviceIdentityStore = ScriptedDeviceStore(),
            devAuthEnabled = false,
        )

        val result = session.awaitSession()
        assertTrue(result is SessionResult.BackendFailure)
        assertEquals(SessionState.OFFLINE_RETRYABLE, session.sessionState.value)
        assertEquals(0, tokens.clearCalls)
        assertEquals("refresh-keep", tokens.refresh)
    }

    @Test
    fun keystoreInvalidationReportsSafeDiagnosticStageWithoutClearingData() = runBlocking {
        val tokens = FaultyTokenStore(
            onLoadAccess = {
                throw SecureStorageException(
                    SecureStorageErrorReason.KEYSTORE_KEY_INVALIDATED,
                    "invalidated",
                )
            },
        )
        val session = SessionManager(
            baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", ScriptedArvanServer().client()),
            tokenStore = tokens,
            deviceIdentityStore = ScriptedDeviceStore(),
            devAuthEnabled = false,
        )

        val result = session.awaitSession()
        assertTrue(result is SessionResult.StorageFailure)
        assertEquals("access_load:keystore_key_invalidated", (result as SessionResult.StorageFailure).stage)
        assertEquals(SessionState.INITIALIZATION_FAILED, session.sessionState.value)
        assertEquals("access_load:keystore_key_invalidated", session.currentStorageErrorStage)
        assertEquals(0, tokens.clearCalls)
    }

    @Test
    fun atomicStorePairFailureDuringRefreshPreservesExistingTokens() = runBlocking {
        val pastExp = System.currentTimeMillis() / 1000 - 600
        val server = ScriptedArvanServer()
        server.enqueueJson(
            200,
            """{"access_token":"new-access","refresh_token":"new-refresh","user_id":"u1"}""",
        )
        val tokens = FaultyTokenStore(
            access = makeJwt(pastExp),
            refresh = "old-refresh",
            onStorePair = { _, _ ->
                throw SecureStorageException(
                    SecureStorageErrorReason.WRITE_FAILED,
                    "commit failed",
                )
            },
        )
        val session = SessionManager(
            baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", server.client()),
            tokenStore = tokens,
            deviceIdentityStore = ScriptedDeviceStore(),
            devAuthEnabled = false,
        )

        val result = session.awaitSession()
        assertTrue(result is SessionResult.StorageFailure)
        assertEquals(1, tokens.storePairCalls)
        assertEquals(0, tokens.clearCalls)
        assertEquals("old-refresh", tokens.refresh)
        assertEquals(SessionState.INITIALIZATION_FAILED, session.sessionState.value)
    }

    @Test
    fun authenticatedTransportMapsStorageErrorAndTransient503Correctly() = runBlocking {
        val storageTokens = FaultyTokenStore(
            onLoadAccess = {
                throw SecureStorageException(
                    SecureStorageErrorReason.DECRYPT_FAILED,
                    "bad tag",
                )
            },
        )
        val storageSession = SessionManager(
            baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", ScriptedArvanServer().client()),
            tokenStore = storageTokens,
            deviceIdentityStore = ScriptedDeviceStore(),
            devAuthEnabled = false,
        )
        val storageResult = AuthenticatedApiTransport(
            OkHttpHamsafarApiTransport("http://localhost:8000", ScriptedArvanServer().client()),
            storageSession,
        ).execute(ApiRequest("GET", "/api/v1/calendar/connections"))
        assertTrue(storageResult is AppResult.Failure)
        assertEquals("STORAGE_ERROR", (storageResult as AppResult.Failure).error.code)
        assertFalse(storageResult.error.retryable)
        assertTrue(storageResult.error.message.contains("decrypt_failed"))

        val server = ScriptedArvanServer()
        server.enqueueJson(503, """{"error":{"code":"UNAVAILABLE"}}""")
        val pastExp = System.currentTimeMillis() / 1000 - 600
        val offlineTokens = FaultyTokenStore(access = makeJwt(pastExp), refresh = "r1")
        val offlineSession = SessionManager(
            baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", server.client()),
            tokenStore = offlineTokens,
            deviceIdentityStore = ScriptedDeviceStore(),
            devAuthEnabled = false,
        )
        // Confirm refresh failure on 503 preserves credentials.
        assertFalse(offlineSession.refreshAccessToken(offlineTokens.access))
        assertEquals("r1", offlineTokens.refresh)
        assertNull(offlineSession.currentStorageErrorStage)
    }
}
