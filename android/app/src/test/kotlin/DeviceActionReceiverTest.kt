package app.hamsafar.android

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.DeviceAction
import app.hamsafar.android.core.network.HamsafarApiTransport
import app.hamsafar.android.core.permissions.PermissionGateway
import app.hamsafar.android.core.permissions.PermissionState
import app.hamsafar.android.feature.voice.VoiceDeviceActionKind
import app.hamsafar.android.core.security.DeviceIdentityStore
import app.hamsafar.android.core.toolapi.LocalToolExecutor
import app.hamsafar.android.core.toolapi.LocalToolManifest
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import app.hamsafar.android.core.toolruntime.DefaultToolRuntime
import app.hamsafar.android.core.toolruntime.ToolRuntime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    fun receiverUsesRealDefaultToolRuntimeAndPreservesApprovedPayload() = runBlocking {
        var executions = 0
        var received: LocalToolRequest? = null
        val executor = object : LocalToolExecutor {
            override val manifest = LocalToolManifest(
                toolId = "scanner.device_info",
                schemaVersion = 1,
                titleKey = "scanner.device_info",
                descriptionKey = "scanner.device_info",
                requiresConfirmation = false,
            )

            override suspend fun execute(request: LocalToolRequest): LocalToolResult {
                executions += 1
                received = request
                return LocalToolResult.Success("{\"text\":\"hello\"}")
            }
        }
        val permissions = object : PermissionGateway {
            override suspend fun state(permissionId: String) = PermissionState.Granted
            override suspend fun requestPermission(permissionId: String) = PermissionState.Granted
        }
        val receiver = DeviceActionReceiver(
            RecordingTransport(), Identity(), DefaultToolRuntime(listOf(executor), permissions),
            InMemoryExecutionStore(),
        )

        val result = receiver.receive(action())

        assertTrue(result.submitted)
        assertEquals(1, executions)
        assertEquals("{\"text\":\"hello\"}", received?.payloadJson)
        assertEquals("invocation-1", received?.requestId)
    }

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
    fun interruptedExecutionWithDifferentImmutableActionIsRejected() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime(result = LocalToolResult.Success("{\"unexpected\":true}"))
        val store = InMemoryExecutionStore().also { it.markStarted(action()) }
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        val mismatched = receiver.receive(action(payloadJson = "{\"text\":\"tampered\"}"))

        assertEquals("action_mismatch", mismatched.errorCode)
        assertEquals(0, runtime.approvedCalls)
        assertTrue(transport.requests.isEmpty())
        assertEquals(DeviceActionExecutionState.STARTED, store.load("invocation-1")?.state)
    }

    @Test
    fun localConfirmationAfterBackendDispatchFailsClosed() = runBlocking {
        val transport = RecordingTransport(pendingConfirmationAvailable = false)
        val runtime = RecordingRuntime(result = LocalToolResult.ConfirmationRequired)
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        val failed = receiver.receive(action())

        assertTrue(failed.submitted)
        assertFalse(failed.pending)
        assertEquals(1, runtime.approvedCalls)
        assertEquals(DeviceActionExecutionState.ACKNOWLEDGED, store.load("invocation-1")?.state)
        assertEquals(null, receiver.pendingDeviceAction.value)
        assertTrue(transport.requests.any { it.path.endsWith("/results") })
        assertTrue(transport.requests.any { it.path.endsWith("/ack") })
        assertTrue(transport.requests.none { it.path.endsWith("/pending-confirmation") })
        assertTrue(transport.requests.first { it.path.endsWith("/results") }.bodyJson?.contains("BACKEND_CONFIRMATION_MISSING") == true)
    }

    @Test
    fun corruptedExecutionStateFailsClosedWithoutReexecution() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime(result = LocalToolResult.Success("{\"unexpected\":true}"))
        val store = InMemoryExecutionStore().also { it.corrupted = true }
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        val failed = receiver.receive(action())

        assertTrue(failed.submitted)
        assertEquals(0, runtime.approvedCalls)
        assertTrue(transport.requests.first { it.path.endsWith("/results") }.bodyJson?.contains("EXECUTION_STATE_CORRUPT") == true)
        assertTrue(transport.requests.any { it.path.endsWith("/ack") })
    }

    @Test
    fun localConfirmationRejectionFailsClosedWithoutBackendConfirmation() = runBlocking {
        val transport = RecordingTransport(pendingConfirmationAvailable = false)
        val runtime = RecordingRuntime(result = LocalToolResult.ConfirmationRequired)
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        val rejected = receiver.receive(action())

        assertTrue(rejected.submitted)
        assertEquals(1, runtime.approvedCalls)
        assertTrue(transport.requests.none { it.path.endsWith("/reject") })
        assertEquals(null, receiver.pendingDeviceAction.value)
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
    fun revokedPermissionDuringExecutionReturnsToPendingWithTheSameInvocation() = runBlocking {
        val transport = RecordingTransport()
        val runtime = QueuedRuntime(
            results = ArrayDeque(
                listOf(
                    LocalToolResult.PermissionRequired,
                    // Revoked between the grant and the resumed execution.
                    LocalToolResult.PermissionRequired,
                    LocalToolResult.Success("{\"ok\":true}"),
                ),
            ),
            permissionIds = setOf("android.permission.READ_SMS"),
        )
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(
            transport = transport,
            identityStore = Identity(),
            runtime = runtime,
            executionStore = store,
            permissionGateway = FakePermissionGateway(PermissionState.Granted),
        )

        assertTrue(receiver.receive(action()).pending)
        val firstPending = receiver.pendingDeviceAction.value!!
        assertEquals("android.permission.READ_SMS", firstPending.permissionId)

        // Grant #1: execution still reports PermissionRequired.
        assertTrue(receiver.resolveDevicePermission(firstPending, granted = true))
        val secondPending = receiver.pendingDeviceAction.value
        assertNotNull(secondPending)
        assertEquals("invocation-1", secondPending?.invocationId)
        assertEquals("run-1", secondPending?.runId)
        assertEquals(DeviceActionExecutionState.WAITING_PERMISSION, store.load("invocation-1")?.state)
        assertFalse(store.cleared.contains("invocation-1"))
        assertTrue(transport.requests.none { it.path.endsWith("/results") })

        // Grant #2: the SAME invocation executes exactly once and completes.
        assertTrue(receiver.resolveDevicePermission(secondPending!!, granted = true))
        assertEquals(3, runtime.approvedCalls)
        assertTrue(transport.requests.any { it.path.endsWith("/results") })
        assertTrue(store.cleared.contains("invocation-1"))
        assertEquals(null, receiver.pendingDeviceAction.value)
    }

    @Test
    fun accountChangeClearsPublishedPendingWithoutTouchingDurableState() = runBlocking {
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
        assertNotNull(receiver.pendingDeviceAction.value)

        receiver.clearPendingForAccountChange()

        assertEquals(null, receiver.pendingDeviceAction.value)
        // The durable record stays in its owner-scoped namespace (resumable by
        // the original account); nothing was submitted or executed again.
        assertEquals(DeviceActionExecutionState.WAITING_PERMISSION, store.load("invocation-1")?.state)
        assertTrue(transport.requests.none { it.path.endsWith("/results") })
    }

    @Test
    fun pendingActionIsRestoredAfterReceiverRecreation() = runBlocking {
        val transport = RecordingTransport()
        val store = InMemoryExecutionStore()
        val first = DeviceActionReceiver(
            transport, Identity(),
            RecordingRuntime(LocalToolResult.PermissionRequired, permissionIds = setOf("android.permission.READ_CONTACTS")), store,
        )
        first.receive(action())

        val recreated = DeviceActionReceiver(
            transport, Identity(),
            RecordingRuntime(), store,
        )
        recreated.poll()

        assertEquals("invocation-1", recreated.pendingDeviceAction.value?.invocationId)
        assertEquals(VoiceDeviceActionKind.PERMISSION, recreated.pendingDeviceAction.value?.kind)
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
    fun invalidDeviceExpiryAndHashFailClosedBeforeRuntime() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, InMemoryExecutionStore())

        assertEquals("device_mismatch", receiver.receive(action(deviceId = "other-device")).errorCode)
        assertEquals("action_expired", receiver.receive(action(claimExpiresAt = Instant.now().minusSeconds(1).toString())).errorCode)
        assertEquals("input_hash_mismatch", receiver.receive(action(inputHash = "0".repeat(64))).errorCode)
        assertEquals(0, runtime.approvedCalls)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun redeliveredActionWithDifferentRunOrPayloadIsRejected() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime(result = LocalToolResult.PermissionRequired)
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        receiver.receive(action())
        val changed = receiver.receive(action(runId = "different-run", payloadJson = "{\"text\":\"changed\"}"))

        assertEquals("action_mismatch", changed.errorCode)
        assertEquals(1, runtime.approvedCalls)
        assertEquals(DeviceActionExecutionState.WAITING_PERMISSION, store.load("invocation-1")?.state)
    }

    @Test
    fun resultSubmissionFailureIsRetriedWithoutExecutingAgain() = runBlocking {
        val transport = RecordingTransport(resultFailures = 1)
        val runtime = RecordingRuntime(result = LocalToolResult.Success("{\"ok\":true}"))
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        val first = receiver.receive(action())
        assertFalse(first.submitted)
        assertEquals(1, runtime.approvedCalls)
        assertEquals(DeviceActionExecutionState.RESULT_STORED, store.load("invocation-1")?.state)

        receiver.poll()
        assertEquals(1, runtime.approvedCalls)
        assertTrue(store.cleared.contains("invocation-1"))
        assertEquals(2, transport.requests.count { it.path.endsWith("/results") })
    }

    @Test
    fun ackFailureRetriesDurableResultWithoutExecutingAgain() = runBlocking {
        val transport = RecordingTransport(ackFailures = 1)
        val runtime = RecordingRuntime(result = LocalToolResult.Success("{\"ok\":true}"))
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        val first = receiver.receive(action())
        assertFalse(first.submitted)
        assertEquals(1, runtime.approvedCalls)
        assertTrue(store.load("invocation-1")?.result != null)

        receiver.poll()
        assertEquals(1, runtime.approvedCalls)
        assertTrue(store.cleared.contains("invocation-1"))
    }

    @Test
    fun concurrentDuplicateDeliveryExecutesAtMostOnce() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime(result = LocalToolResult.Success("{\"ok\":true}"))
        val store = InMemoryExecutionStore()
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        coroutineScope {
            listOf(
                async { receiver.receive(action()) },
                async { receiver.receive(action()) },
            ).awaitAll()
        }
        assertEquals(1, runtime.approvedCalls)
    }

    @Test
    fun legacyWaitingConfirmationBecomesDurableContractFailure() = runBlocking {
        val transport = RecordingTransport()
        val runtime = RecordingRuntime(result = LocalToolResult.Success("{\"unexpected\":true}"))
        val store = InMemoryExecutionStore().also {
            it.savePending(action(), DeviceActionExecutionState.WAITING_CONFIRMATION, null)
        }
        val receiver = DeviceActionReceiver(transport, Identity(), runtime, store)

        val result = receiver.receive(action())
        assertTrue(result.submitted)
        assertEquals(0, runtime.approvedCalls)
        assertTrue(transport.requests.first { it.path.endsWith("/results") }.bodyJson?.contains("BACKEND_CONFIRMATION_MISSING") == true)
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

    private fun action(
        claimId: String = "claim-1",
        invocationId: String = "invocation-1",
        runId: String = "run-1",
        conversationId: String = "conversation-1",
        deviceId: String = "device-1",
        payloadJson: String = "{\"text\":\"hello\"}",
        inputHash: String = sha256(payloadJson),
        claimExpiresAt: String? = Instant.now().plusSeconds(60).toString(),
        expiresAt: String? = Instant.now().plusSeconds(600).toString(),
    ): DeviceAction = DeviceAction(
        invocationId = invocationId,
        runId = runId,
        conversationId = conversationId,
        deviceId = deviceId,
        toolName = "scanner.device_info",
        toolVersion = "1",
        inputSchemaVersion = "1",
        inputHash = inputHash,
        inputPayloadJson = payloadJson,
        riskLevel = "read_only",
        claimId = claimId,
        claimExpiresAt = claimExpiresAt,
        expiresAt = expiresAt,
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

    /** Deterministic runtime: each authorized execution pops the next result. */
    private class QueuedRuntime(
        private val results: ArrayDeque<LocalToolResult>,
        private val permissionIds: Set<String> = emptySet(),
    ) : ToolRuntime {
        var approvedCalls = 0
        override suspend fun invoke(request: LocalToolRequest): LocalToolResult = results.first()
        override suspend fun invokeAuthorized(
            request: LocalToolRequest,
            authorization: app.hamsafar.android.core.toolruntime.ToolExecutionAuthorization,
        ): LocalToolResult {
            approvedCalls += 1
            val next = if (results.size > 1) results.removeFirst() else results.first()
            return next
        }
        override suspend fun requiredPermissionIds(request: LocalToolRequest): Set<String> = permissionIds
    }

    private class RecordingTransport(
        private val pendingConfirmationAvailable: Boolean = true,
        private var resultFailures: Int = 0,
        private var ackFailures: Int = 0,
    ) : HamsafarApiTransport {
        val requests = mutableListOf<ApiRequest>()
        override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
            requests += request
            if (request.path.endsWith("/results") && resultFailures > 0) {
                resultFailures -= 1
                return AppResult.Failure(AppError("network", "temporary network failure", retryable = true))
            }
            if (request.path.endsWith("/ack") && ackFailures > 0) {
                ackFailures -= 1
                return AppResult.Failure(AppError("network", "temporary network failure", retryable = true))
            }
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
        var corrupted = false
        val cleared = mutableListOf<String>()

        override fun load(invocationId: String) = values[invocationId]
        override fun isCorrupted(invocationId: String) = corrupted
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
        override fun markAcknowledged(action: DeviceAction) {
            val previous = values[action.invocationId]
            if (previous != null) {
                values[action.invocationId] = previous.copy(state = DeviceActionExecutionState.ACKNOWLEDGED)
            }
            cleared += action.invocationId
        }
        override fun clear(invocationId: String) {
            values.remove(invocationId)
            cleared += invocationId
        }
        override fun pending() = values.mapNotNull { (id, execution) ->
            if (execution.state == DeviceActionExecutionState.RESULT_STORED) execution.result?.let { id to it } else null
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
