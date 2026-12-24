package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.security.SecureTokenStore
import kotlinx.coroutines.runBlocking
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeTokenStore : SecureTokenStore {
    var access: String? = null
    var refresh: String? = null
    override suspend fun loadAccessToken(): String? = access
    override suspend fun storeAccessToken(token: String) { access = token }
    override suspend fun loadRefreshToken(): String? = refresh
    override suspend fun storeRefreshToken(token: String) { refresh = token }
    override suspend fun clearAll() { access = null; refresh = null }
}

private class FakeDeviceIdentityStore(
    private val installationId: String = "11111111-1111-1111-1111-111111111111",
) : DeviceIdentityStore {
    var deviceId: String? = null
    override fun installationId(): String = installationId
    override fun serverDeviceId(): String? = deviceId
    override fun storeServerDeviceId(deviceId: String) { this.deviceId = deviceId }
}

private fun ScriptedArvanServer.Recorded.header(name: String): String? =
    headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

class SessionManagerTest {

    @Test
    fun bootstrapAuthenticatedRequestAndSingleRetryRefresh() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(
            200,
            """{"access_token":"access-1","refresh_token":"refresh-1","token_type":"Bearer","expires_in":900,"session_id":"s1","user_id":"u1","device_id":"device-1"}""",
        )
        server.enqueueJson(401, """{"error":{"code":"UNAUTHENTICATED","message":"expired"}}""")
        server.enqueueJson(
            200,
            """{"access_token":"access-2","refresh_token":"refresh-2","token_type":"Bearer","expires_in":900,"session_id":"s1","user_id":"u1","device_id":"device-1"}""",
        )
        server.enqueueJson(200, """{"items":[],"next_cursor":null}""")

        val tokenStore = FakeTokenStore()
        val deviceStore = FakeDeviceIdentityStore()
        val baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", server.client())
        val session = SessionManager(baseTransport, tokenStore, deviceStore, devAuthEnabled = true)

        assertTrue(session.ensureSession())
        assertEquals("access-1", tokenStore.access)
        assertEquals("refresh-1", tokenStore.refresh)
        assertEquals("device-1", deviceStore.deviceId)

        val authenticated = AuthenticatedApiTransport(baseTransport, session)
        val result = authenticated.execute(ApiRequest("GET", "/api/v1/planner/tasks"))

        assertTrue(result is AppResult.Success)
        assertEquals(200, (result as AppResult.Success).value.statusCode)
        assertEquals(4, server.requests.size)
        assertTrue(server.requests[0].url.endsWith("/api/v1/auth/dev/session"))
        assertEquals("Bearer access-1", server.requests[1].header("Authorization"))
        assertTrue(server.requests[2].url.endsWith("/api/v1/auth/token/refresh"))
        assertTrue(server.requests[2].body.contains("refresh-1"))
        assertEquals("Bearer access-2", server.requests[3].header("Authorization"))
        assertEquals("access-2", tokenStore.access)
        assertEquals("refresh-2", tokenStore.refresh)
    }

    @Test
    fun noSessionSendsNothingAndFailsClosed() = runBlocking {
        val server = ScriptedArvanServer()
        val baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", server.client())
        val session = SessionManager(
            baseTransport,
            FakeTokenStore(),
            FakeDeviceIdentityStore(),
            devAuthEnabled = false,
        )
        assertFalse(session.ensureSession())

        val result = AuthenticatedApiTransport(baseTransport, session)
            .execute(ApiRequest("GET", "/api/v1/planner/tasks"))
        assertTrue(result is AppResult.Failure)
        assertEquals("UNAUTHENTICATED", (result as AppResult.Failure).error.code)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun failedRefreshClearsTokensAndReturnsOriginalUnauthorized() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(401, """{"error":{"code":"UNAUTHENTICATED"}}""")
        server.enqueueJson(401, """{"error":{"code":"UNAUTHENTICATED"}}""")

        val tokenStore = FakeTokenStore().apply {
            access = "stale-access"
            refresh = "stale-refresh"
        }
        val deviceStore = FakeDeviceIdentityStore()
        val baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", server.client())
        val session = SessionManager(
            baseTransport,
            tokenStore,
            deviceStore,
            devAuthEnabled = false,
        )

        val result = AuthenticatedApiTransport(baseTransport, session)
            .execute(ApiRequest("GET", "/api/v1/planner/tasks"))
        assertTrue(result is AppResult.Success)
        assertEquals(401, (result as AppResult.Success).value.statusCode)
        assertNull(tokenStore.access)
        assertNull(tokenStore.refresh)
    }

    @Test
    fun accountScopeTracksBootstrapRefreshSwitchAndLogout() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(
            200,
            """{"access_token":"access-1","refresh_token":"refresh-1","user_id":"u1"}""",
        )
        server.enqueueJson(
            200,
            """{"access_token":"access-2","refresh_token":"refresh-2","user_id":"u2"}""",
        )
        server.enqueueJson(200, """{"ok":true}""")

        val session = SessionManager(
            OkHttpHamsafarApiTransport("http://localhost:8000", server.client()),
            FakeTokenStore(),
            FakeDeviceIdentityStore(),
            devAuthEnabled = true,
        )
        val events = mutableListOf<Pair<String?, String?>>()
        session.addAccountScopeListener { previous, current -> events += previous to current }

        assertNull(session.currentAccountOwnerKey)
        assertTrue(session.ensureSession())
        assertEquals("account:u1", session.currentAccountOwnerKey)

        assertTrue(session.refreshAccessToken())
        assertEquals("account:u2", session.currentAccountOwnerKey)

        assertTrue(session.logout())
        assertNull(session.currentAccountOwnerKey)
        val expected: List<Pair<String?, String?>> = listOf(
            null to "account:u1",
            "account:u1" to "account:u2",
            "account:u2" to null,
        )
        assertEquals(expected, events)
        assertTrue(server.requests[1].body.contains("refresh-1"))
        assertEquals("Bearer access-2", server.requests[2].header("Authorization"))
    }

    @Test
    fun accountScopeFallsBackToTokenUidAndClearsOnRefreshRevocation() = runBlocking {
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"v":1,"uid":"token-user"}""".toByteArray())
        val server = ScriptedArvanServer()
        server.enqueueJson(
            200,
            """{"access_token":"hsa1.$payload.sig","refresh_token":"refresh-1"}""",
        )
        server.enqueueJson(401, """{"error":{"code":"UNAUTHENTICATED"}}""")
        val tokens = FakeTokenStore()
        val session = SessionManager(
            OkHttpHamsafarApiTransport("http://localhost:8000", server.client()),
            tokens,
            FakeDeviceIdentityStore(),
            devAuthEnabled = true,
        )

        assertTrue(session.ensureSession())
        assertEquals("account:token-user", session.currentAccountOwnerKey)
        assertFalse(session.refreshAccessToken())
        assertNull(tokens.access)
        assertNull(tokens.refresh)
        assertNull(session.currentAccountOwnerKey)
    }

    @Test
    fun deviceRegistrationStoresServerDeviceId() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(201, """{"id":"server-device-9","installation_id":"i1"}""")
        val tokenStore = FakeTokenStore().apply { access = "access-1" }
        val deviceStore = FakeDeviceIdentityStore()
        val baseTransport = OkHttpHamsafarApiTransport("http://localhost:8000", server.client())
        val session = SessionManager(baseTransport, tokenStore, deviceStore, devAuthEnabled = false)

        assertTrue(session.registerDevice(appVersion = "0.1.0", deviceLabel = "Pixel"))
        assertEquals("Bearer access-1", server.requests.single().header("Authorization"))
        assertEquals("server-device-9", deviceStore.deviceId)
    }
}
