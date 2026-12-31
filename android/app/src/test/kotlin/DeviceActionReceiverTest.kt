package app.hamsafar.android

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.DeviceAction
import app.hamsafar.android.core.network.HamsafarApiTransport
import app.hamsafar.android.core.permissions.PermissionGateway
import app.hamsafar.android.core.permissions.PermissionState
import app.hamsafar.android.feature.voice.VoiceDeviceActionKind
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import app.hamsafar.android.core.toolruntime.ToolRuntime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        assertEquals(0, runtime.calls)
        assertEquals(1, runtime.approvedCalls)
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
        val store = InMemoryExecutionStore().also { it.markStarted(action()) }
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
    fun localConfirmationAfterBackendDispatchFailsClosed() = runBlocking {
        val transport = RecordingTransport(pendingConfirmationAvailable = false)
        val runtime = RecordingRuntime(result = LocalToolResult.ConfirmationRequired)
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        val pending = receiver.receive(action())

        assertFalse(pending.submitted)
        assertTrue(pending.pending)
        assertEquals(DeviceActionExecutionState.WAITING_CONFIRMATION, store.load("invocation-1")?.state)
        assertEquals(VoiceDeviceActionKind.CONFIRMATION, receiver.pendingDeviceAction.value?.kind)

        // A dispatched action must never create a second local approval path.
        // Because the backend has no pending confirmation for this action,
        // approval is rejected and the executor is not called again.
        val approved = receiver.approveDeviceAction(receiver.pendingDeviceAction.value!!)

        assertFalse(approved)
        assertEquals(1, runtime.approvedCalls)
        assertTrue(store.load("invocation-1")?.state == DeviceActionExecutionState.WAITING_CONFIRMATION)
        assertTrue(transport.requests.any { it.path.endsWith("/pending-confirmation") })
        assertTrue(transport.requests.none { it.path.endsWith("/results") })
    }

    @Test
    fun localConfirmationRejectionFailsClosedWithoutBackendConfirmation() = runBlocking {
        val transport = RecordingTransport(pendingConfirmationAvailable = false)
        val runtime = RecordingRuntime(result = LocalToolResult.ConfirmationRequired)
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        receiver.receive(action())
        val rejected = receiver.rejectDeviceAction(receiver.pendingDeviceAction.value!!)

        assertFalse(rejected)
        assertEquals(1, runtime.approvedCalls)
        assertTrue(transport.requests.none { it.path.endsWith("/reject") })
        assertNotNull(receiver.pendingDeviceAction.value)
    }

    @Test
    fun permissionRequiredIsPendingAndDenialSubmitsPermissionFailure() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime(
            result = LocalToolResult.PermissionRequired,
            permissionIds = setOf("android.permission.READ_CONTACTS"),
        )
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(
            transport = transport,
            identityStore = Identity(),
            runtime = runtime,
            executionStore = store,
            permissionGateway = FakePermissionGateway(PermissionState.Denied),
        )

        receiver.receive(action())
        val pending = receiver.pendingDeviceAction.value
        assertNotNull(pending)
        assertEquals(VoiceDeviceActionKind.PERMISSION, pending?.kind)
        assertEquals("android.permission.READ_CONTACTS", pending?.permissionId)
        assertEquals(DeviceActionExecutionState.WAITING_PERMISSION, store.load("invocation-1")?.state)

        val denied = receiver.resolveDevicePermission(pending!!, granted = false)

        assertTrue(denied)
        assertEquals(1, runtime.approvedCalls)
        assertTrue(transport.requests.first().bodyJson?.contains("PERMISSION_DENIED") == true)
    }

    @Test
    fun permissionGrantExecutesTheSameInvocationWithoutConfirmationBypass() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime(
            result = LocalToolResult.PermissionRequired,
            followUpResult = LocalToolResult.Success("{\"permission_granted\":true}"),
            permissionIds = setOf("android.permission.READ_CONTACTS"),
        )
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(
            transport = transport,
            identityStore = Identity(),
            runtime = runtime,
            executionStore = store,
            permissionGateway = FakePermissionGateway(PermissionState.Granted),
        )

        val initial = receiver.receive(action())
        assertTrue(initial.pending)
        val permissionPending = receiver.pendingDeviceAction.value!!
        assertEquals(VoiceDeviceActionKind.PERMISSION, permissionPending.kind)

        assertTrue(receiver.resolveDevicePermission(permissionPending, granted = true))

        assertEquals(null, receiver.pendingDeviceAction.value)
        assertTrue(store.cleared.contains("invocation-1"))
        assertTrue(transport.requests.any { it.path.endsWith("/results") })
        assertTrue(transport.requests.any { it.path.endsWith("/ack") })
    }

    @Test
    fun pendingActionIsRestoredAfterReceiverRecreation() = runBlocking {
        val transport = RecordingTransport()
        val store = InMemoryExecutionStore()
        val first = DeviceActionReceiver(
            transport, Identity(),
            RecordingRuntime(LocalToolResult.ConfirmationRequired), store,
        )
        first.receive(action())

        val recreated = DeviceActionReceiver(
            transport, Identity(),
            RecordingRuntime(), store,
        )
        recreated.poll()

        assertEquals("invocation-1", recreated.pendingDeviceAction.value?.invocationId)
        assertEquals(VoiceDeviceActionKind.CONFIRMATION, recreated.pendingDeviceAction.value?.kind)
    }

    @Test
    fun redeliveryWithFreshClaimDoesNotExecuteInitialToolTwice() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime(result = LocalToolResult.PermissionRequired)
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        receiver.receive(action(claimId = "claim-1"))
        val redelivered = receiver.receive(action(claimId = "claim-2"))

        assertTrue(redelivered.pending)
        assertEquals(0, runtime.calls)
        assertEquals("claim-2", store.load("invocation-1")?.action?.claimId)

        assertEquals(1, runtime.approvedCalls)
        assertTrue(transport.requests.none { it.path.endsWith("/results") })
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

    private fun action(claimId: String = "claim-1"): DeviceAction = DeviceAction(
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
        claimId = claimId,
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
        private val approvedResult: LocalToolResult? = null,
        private val followUpResult: LocalToolResult? = null,
        private val permissionIds: Set<String> = emptySet(),
    ) : ToolRuntime {
        var calls = 0
        var approvedCalls = 0
        override suspend fun invoke(request: LocalToolRequest): LocalToolResult {
            calls++
            return if (calls > 1) followUpResult ?: result else result
        }
        override suspend fun invokeAuthorized(
            request: LocalToolRequest,
            authorization: app.hamsafar.android.core.toolruntime.ToolExecutionAuthorization,
        ): LocalToolResult {
            approvedCalls++
            return if (approvedCalls == 1) approvedResult ?: result else followUpResult ?: result
        }
        override suspend fun requiredPermissionIds(request: LocalToolRequest): Set<String> = permissionIds
    }

    private class FakePermissionGateway(private val current: PermissionState) : PermissionGateway {
        override suspend fun state(permissionId: String): PermissionState = current
        override suspend fun requestPermission(permissionId: String): PermissionState = current
    }

    private class RecordingTransport(
        private val pendingConfirmationAvailable: Boolean = true,
    ) : HamsafarApiTransport {
        val requests = mutableListOf<ApiRequest>()
        override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
            requests += request
            return when {
                request.method == "GET" && request.path.contains("/pending-confirmation") ->
                    AppResult.Success(
                        ApiResponse(
                            if (pendingConfirmationAvailable) 200 else 404,
                            if (pendingConfirmationAvailable) """{"run_id":"run-1","invocation_id":"invocation-1","confirmation_id":"confirmation-1","status":"pending","bound_input_hash":"${sha256("{\"text\":\"hello\"}")}","token":"token-1","expires_at":"${Instant.now().plusSeconds(60)}"}""" else "{}",
                        ),
                    )
                request.method == "GET" -> AppResult.Success(ApiResponse(200, "{\"items\":[]}"))
                else -> AppResult.Success(ApiResponse(200, "{}"))
            }
        }
    }

    private class InMemoryExecutionStore : DeviceActionExecutionStore {
        private val values = linkedMapOf<String, StoredDeviceExecution>()
        val cleared = mutableListOf<String>()

        override fun load(invocationId: String) = values[invocationId]
        override fun markStarted(action: DeviceAction) {
            values[action.invocationId] = StoredDeviceExecution(null, action = action)
        }
        override fun savePending(action: DeviceAction, state: DeviceActionExecutionState, permissionId: String?) {
            values[action.invocationId] = StoredDeviceExecution(
                result = null,
                state = state,
                action = action,
                permissionId = permissionId,
            )
        }

        override fun saveResult(invocationId: String, result: StoredDeviceResult) {
            val previous = values[invocationId]
            values[invocationId] = StoredDeviceExecution(
                result = result,
                state = DeviceActionExecutionState.RESULT_STORED,
                action = previous?.action,
                permissionId = previous?.permissionId,
            )
        }
        override fun clear(invocationId: String) {
            values.remove(invocationId)
            cleared += invocationId
        }
        override fun pending() = values.mapNotNull { (id, execution) ->
            execution.result?.let { id to it }
        }.toMap()
        override fun pendingActions() = values.values.mapNotNull { execution ->
            if (execution.state == DeviceActionExecutionState.WAITING_CONFIRMATION ||
                execution.state == DeviceActionExecutionState.WAITING_PERMISSION
            ) {
                execution.action?.let { PendingStoredDeviceAction(it, execution.state, execution.permissionId) }
            } else null
        }
    }

    private companion object {
        fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
