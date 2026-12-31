package app.hamsafar.android

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.HamsafarApiTransport
import app.hamsafar.android.core.permissions.DeviceCapabilitySource
import app.hamsafar.android.core.permissions.DeviceCapabilityStates
import app.hamsafar.android.core.security.DeviceIdentityStore
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the authenticated capability reporter. The transport and the
 * capability source are faked; the backend endpoint behaviour is covered by
 * the backend capability tests.
 */
class DeviceCapabilityReporterTest {

    private val fixedInstant: Instant = Instant.parse("2027-01-01T00:00:00Z")

    private class Identity(private val deviceId: String?) : DeviceIdentityStore {
        override fun installationId(): String = "installation-1"
        override fun serverDeviceId(): String? = deviceId
        override fun storeServerDeviceId(deviceId: String) = Unit
    }

    private class RecordingTransport(
        private val statusCode: Int = 200,
        private val failure: Boolean = false,
    ) : HamsafarApiTransport {
        val requests = mutableListOf<ApiRequest>()
        var concurrentCalls = 0
        var maxConcurrentCalls = 0
        override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
            concurrentCalls += 1
            maxConcurrentCalls = maxOf(maxConcurrentCalls, concurrentCalls)
            try {
                requests += request
                if (failure) {
                    return AppResult.Failure(AppError("network", "offline", retryable = true))
                }
                return AppResult.Success(ApiResponse(statusCode, "{}"))
            } finally {
                concurrentCalls -= 1
            }
        }
    }

    private fun source(states: Map<String, String>) = DeviceCapabilitySource { states }

    private fun reporter(
        transport: HamsafarApiTransport,
        deviceId: String? = "device-1",
        capabilities: DeviceCapabilitySource = source(
            mapOf(
                "android.permission.READ_SMS" to DeviceCapabilityStates.NOT_DETERMINED,
                "hamsafar.permission.MEDIA_READ" to DeviceCapabilityStates.UNSUPPORTED,
            ),
        ),
    ) = DeviceCapabilityReporter(
        transport = transport,
        identityStore = Identity(deviceId),
        capabilities = capabilities,
        now = { fixedInstant },
    )

    @Test
    fun reportsCatalogStatesToTheAuthenticatedDeviceEndpoint() = runBlocking {
        val transport = RecordingTransport()
        assertTrue(reporter(transport).report())

        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/devices/device-1/capabilities", request.path)
        val body = JSONObject(request.bodyJson)
        assertEquals(
            "not_determined",
            body.getJSONObject("capabilities").getString("android.permission.READ_SMS"),
        )
        assertEquals("2027-01-01T00:00:00Z", body.getString("observed_at"))
        // No personal data is part of a capability report.
        assertEquals(
            setOf("capabilities", "observed_at"),
            body.keys().asSequence().toSet(),
        )
    }

    @Test
    fun doesNothingWithoutARegisteredServerDevice() = runBlocking {
        val transport = RecordingTransport()
        assertFalse(reporter(transport, deviceId = null).report())
        assertFalse(reporter(transport, deviceId = "  ").report())
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun transportFailureOrRejectionIsReportedAsNotSynced() = runBlocking {
        assertFalse(reporter(RecordingTransport(statusCode = 409)).report())
        assertFalse(reporter(RecordingTransport(statusCode = 500)).report())
        assertFalse(reporter(RecordingTransport(failure = true)).report())
    }

    @Test
    fun failingCapabilitySourceNeverBreaksTheCaller() = runBlocking {
        val transport = RecordingTransport()
        val throwing = DeviceCapabilitySource { throw IllegalStateException("permission provider died") }
        assertFalse(reporter(transport, capabilities = throwing).report())
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun reportsAreSingleFlight() = runBlocking {
        val transport = RecordingTransport()
        val shared = reporter(transport)
        coroutineScope {
            (1..4).map { async { shared.report() } }.awaitAll()
        }
        assertEquals(4, transport.requests.size)
        assertEquals(1, transport.maxConcurrentCalls)
    }
}
