package app.hamsafar.android

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.DeviceAction
import app.hamsafar.android.core.network.HamsafarApiTransport
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import app.hamsafar.android.core.toolruntime.ToolRuntime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.time.Instant

class DeviceActionReceiverTest {
    @Test
    fun executionSubmitsResultBeforeAcknowledgement() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime(LocalToolResult.Success("{\"ok\":true}"))
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        val result = receiver.receive(action())

        assertTrue(result.submitted)
        assertEquals(1, runtime.calls)
        assertEquals(
            listOf(
                "POST /api/v1/agent/devices/device-1/results",
                "POST /api/v1/agent/devices/device-1/actions/invocation-1/ack",
            ),
            transport.requests.map { "${it.method} ${it.path}" },
        )
        assertTrue(store.cleared.contains("invocation-1"))
    }

    @Test
    fun interruptedExecutionIsNotExecutedAgain() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime(LocalToolResult.Success("{\"unexpected\":true}"))
        val store = InMemoryExecutionStore().also { it.markStarted("invocation-1") }
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        val result = receiver.receive(action())

        assertTrue(result.submitted)
        assertEquals(0, runtime.calls)
        assertTrue(transport.requests.first().bodyJson?.contains("EXECUTION_INTERRUPTED") == true)
        assertEquals(
            listOf("/api/v1/agent/devices/device-1/results", "/api/v1/agent/devices/device-1/actions/invocation-1/ack"),
            transport.requests.map { it.path },
        )
    }

    @Test
    fun storedResultRetriesResultAndAckBeforePollingNewActions() = runBlocking {
        val transport = RecordingTransport()
        val store = InMemoryExecutionStore().also {
            it.saveResult("invocation-1", StoredDeviceResult("succeeded", "claim-1", "{\"ok\":true}"))
        }
        val receiver = DeviceActionReceiver(transport, Identity(), RecordingRuntime(), store)

        val polled = receiver.poll()

        assertTrue(polled is AppResult.Success)
        assertEquals(
            listOf(
                "POST /api/v1/agent/devices/device-1/results",
                "POST /api/v1/agent/devices/device-1/actions/invocation-1/ack",
                "GET /api/v1/agent/devices/device-1/actions",
            ),
            transport.requests.map { "${it.method} ${it.path}" },
        )
        assertTrue(store.cleared.contains("invocation-1"))
    }

    private fun action(): DeviceAction = DeviceAction(
        invocationId = "invocation-1",
        runId = "run-1",
        conversationId = "conversation-1",
        deviceId = "device-1",
        toolName = "scanner.device_info",
        toolVersion = "1",
        inputSchemaVersion = "1",
        inputHash = sha256("{\"text\":\"hello\"}"),
        inputPayloadJson = "{\"text\":\"hello\"}",
        riskLevel = "read_only",
        claimId = "claim-1",
        claimExpiresAt = Instant.now().plusSeconds(60).toString(),
        expiresAt = Instant.now().plusSeconds(600).toString(),
    )

    private class Identity : DeviceIdentityStore {
        override fun installationId() = "installation-1"
        override fun serverDeviceId() = "device-1"
        override fun storeServerDeviceId(deviceId: String) = Unit
    }

    private class RecordingRuntime(
        private val result: LocalToolResult = LocalToolResult.Success("{}"),
    ) : ToolRuntime {
        var calls = 0
        override suspend fun invoke(request: LocalToolRequest): LocalToolResult {
            calls++
            return result
        }
    }

    private class RecordingTransport : HamsafarApiTransport {
        val requests = mutableListOf<ApiRequest>()
        override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
            requests += request
            return AppResult.Success(ApiResponse(200, "{\"items\":[]}"))
        }
    }

    private class InMemoryExecutionStore : DeviceActionExecutionStore {
        private val values = linkedMapOf<String, StoredDeviceExecution>()
        val cleared = mutableListOf<String>()

        override fun load(invocationId: String) = values[invocationId]
        override fun markStarted(invocationId: String) {
            values[invocationId] = StoredDeviceExecution(null)
        }
        override fun saveResult(invocationId: String, result: StoredDeviceResult) {
            values[invocationId] = StoredDeviceExecution(result)
        }
        override fun clear(invocationId: String) {
            values.remove(invocationId)
            cleared += invocationId
        }
        override fun pending() = values.mapNotNull { (id, execution) ->
            execution.result?.let { id to it }
        }.toMap()
    }

    private companion object {
        fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}