package app.hamsafar.android.feature.planner

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.common.HamsafarClock
import app.hamsafar.android.core.model.DeviceId
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.HamsafarApiTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for [PlannerRepository] against [InMemoryPlannerLocalStore]
 * and a fake transport (Phase 5 / Planner Phase 1 reliability):
 * local-first writes + outbox, exact proposal wire contracts
 * (method/path/headers/body), deterministic idempotency keys,
 * deferred-sync behavior without a transport, and conflict handling.
 */
class PlannerRepositoryTest {

    private class FakeTransport(
        var handler: (ApiRequest) -> AppResult<ApiResponse> =
            { AppResult.Failure(AppError(code = "offline", message = "offline")) },
    ) : HamsafarApiTransport {
        val requests = mutableListOf<ApiRequest>()

        override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
            requests += request
            return handler(request)
        }
    }

    private val clock = HamsafarClock { NOW_MS }
    private val deviceId = DeviceId("device-test-1")

    private fun newRepo(
        store: InMemoryPlannerLocalStore,
        transport: HamsafarApiTransport?,
        idFactory: () -> String = { "op-${++opCounter}" },
    ): PlannerRepository = PlannerRepository(
        store = store,
        transport = transport,
        clock = clock,
        deviceId = deviceId,
        idFactory = idFactory,
    )

    private var opCounter = 0

    private fun task(
        id: String = "task-1",
        title: String = "Write report",
        version: Long = 0L,
        status: TaskStatus = TaskStatus.PENDING,
    ) = PlannerTask(
        id = id,
        title = title,
        status = status,
        timezone = "Europe/Berlin",
        version = version,
    )

    private fun proposal(
        id: String = "prop-1",
        status: ProposalStatus = ProposalStatus.PENDING_APPROVAL,
        version: Long = 2L,
    ) = PlanningProposal(
        id = id,
        status = status,
        summary = "Plan",
        version = version,
        items = listOf(
            ProposalItem(
                id = "item-1",
                itemType = ProposalItemType.TASK,
                payload = ProposalItemPayload(title = "Task A", timezone = "Europe/Berlin"),
                schemaVersion = "1.0",
                position = 0,
                validationStatus = ValidationStatus.VALID,
            ),
        ),
    )

    // ---- local-first writes (no transport: B-12 deferred sync) ------------

    @Test
    fun createTask_persistsLocallyAndQueuesCreateOp_withoutTransport() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val repo = newRepo(store, transport = null)
        val draft = task()

        val result = repo.createTask(draft)

        assertTrue(result is AppResult.Success)
        assertEquals(draft, store.task("task-1"))
        val pending = store.pendingOutbox()
        assertEquals(1, pending.size)
        assertEquals("create", pending[0].operation)
        assertEquals("task-1", pending[0].entityId)
        assertEquals(OutboxState.PENDING, pending[0].state)
        assertEquals("Write report", pending[0].payload["title"])
        assertEquals(deviceId, pending[0].deviceId)
    }

    @Test
    fun updateTask_neverSynced_foldsIntoPendingCreate() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val repo = newRepo(store, transport = null)
        repo.createTask(task())

        val result = repo.updateTask(task(title = "Renamed"))

        assertTrue(result is AppResult.Success)
        val pending = store.pendingOutbox()
        assertEquals(1, pending.size)
        assertEquals("create", pending[0].operation)
        assertEquals("Renamed", pending[0].payload["title"])
        assertEquals("Renamed", store.task("task-1")?.title)
    }

    @Test
    fun completeTask_marksCompletedWithClockTimestamp_andQueuesUpdate() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val repo = newRepo(store, transport = null)
        repo.createTask(task())
        // Simulate a previously-synced task (version > 0) so completion
        // enqueues an update op instead of folding into the create.
        store.putTaskWithOutbox(task(version = 4L), null)

        val result = repo.completeTask("task-1")

        assertTrue(result is AppResult.Success)
        val stored = store.task("task-1")!!
        assertEquals(TaskStatus.COMPLETED, stored.status)
        assertEquals(NOW_MS, stored.completedAtEpochMs)
        val update = store.pendingOutbox().single { it.operation == "update" }
        assertEquals(4L, update.baseVersion)
    }

    @Test
    fun deleteTask_neverSynced_cancelsPendingCreateAndTombstonesLocally() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val repo = newRepo(store, transport = null)
        repo.createTask(task())

        val result = repo.deleteTask("task-1")

        assertTrue(result is AppResult.Success)
        assertTrue(store.tasks().isEmpty())
        assertTrue(store.pendingOutbox().isEmpty())
    }

    @Test
    fun syncNow_withoutTransport_failsRemoteUnavailableAndKeepsOutbox() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val repo = newRepo(store, transport = null)
        repo.createTask(task())
        val before = store.pendingOutbox()

        val result = repo.syncNow()

        assertTrue(result is AppResult.Failure)
        assertEquals("remote_unavailable", (result as AppResult.Failure).error.code)
        assertEquals(before, store.pendingOutbox())
        assertEquals(OutboxState.PENDING, before.single().state)
    }

    @Test
    fun proposalLifecycle_withoutTransport_failsRemoteUnavailableAndDoesNotMutateLocally() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val repo = newRepo(store, transport = null)
        val pending = proposal()
        store.putProposal(pending)

        val approve = repo.approveProposal(pending)
        val reject = repo.rejectProposal(pending, reason = "no")
        val revise = repo.reviseProposal(pending, pending.items)

        listOf(approve, reject, revise).forEach { result ->
            assertTrue(result is AppResult.Failure)
            assertEquals("remote_unavailable", (result as AppResult.Failure).error.code)
        }
        // No false success: the local proposal is untouched.
        assertEquals(pending, store.proposal("prop-1"))
    }

    // ---- proposal wire contracts -------------------------------------------

    @Test
    fun approve_sendsPostWithIdempotencyKey_expectedVersion_andAppliesNestedResult() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val transport = FakeTransport { request ->
            if (request.path.endsWith("/approve")) {
                AppResult.Success(ApiResponse(200, APPROVE_RESPONSE))
            } else {
                AppResult.Failure(AppError(code = "unexpected", message = request.path))
            }
        }
        val repo = newRepo(store, transport)
        store.putProposal(proposal())

        val result = repo.approveProposal(proposal())

        assertTrue(result is AppResult.Success)
        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/planner/proposals/prop-1/approve", request.path)
        assertEquals("approve:prop-1:2", request.headers["Idempotency-Key"])
        val body = PlannerJson.readObject(request.bodyJson)!!
        assertEquals(2L, (body["expected_version"] as Number).toLong())

        val approved = store.proposal("prop-1")!!
        assertEquals(ProposalStatus.APPROVED, approved.status)
        assertEquals(3L, approved.version)
        // Created entities from the nested result are applied locally.
        assertNotNull(store.task("task-created-1"))
        assertEquals(1, store.remindersFor("task-created-1").size)
    }

    @Test
    fun approve_idempotencyKey_isDeterministicForSameProposalVersion() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val transport = FakeTransport {
            AppResult.Success(ApiResponse(200, APPROVE_RESPONSE))
        }
        val repo = newRepo(store, transport)
        val pending = proposal()
        store.putProposal(pending)

        repo.approveProposal(pending)
        repo.approveProposal(pending)

        val keys = transport.requests.map { it.headers["Idempotency-Key"] }
        assertEquals(listOf("approve:prop-1:2", "approve:prop-1:2"), keys)
    }

    @Test
    fun reject_sendsPostWithIdempotencyKey_expectedVersionAndReason() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val transport = FakeTransport {
            AppResult.Success(ApiResponse(200, REJECT_RESPONSE))
        }
        val repo = newRepo(store, transport)
        store.putProposal(proposal())

        val result = repo.rejectProposal(proposal(), reason = "Not now")

        assertTrue(result is AppResult.Success)
        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/planner/proposals/prop-1/reject", request.path)
        assertEquals("reject:prop-1:2", request.headers["Idempotency-Key"])
        val body = PlannerJson.readObject(request.bodyJson)!!
        assertEquals(2L, (body["expected_version"] as Number).toLong())
        assertEquals("Not now", body["reason"])
        assertEquals(ProposalStatus.REJECTED, store.proposal("prop-1")?.status)
    }

    @Test
    fun revise_sendsPostToRevisePathWithIdempotencyKey_andItemsBody() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val transport = FakeTransport {
            AppResult.Success(ApiResponse(200, REVISE_RESPONSE))
        }
        val repo = newRepo(store, transport)
        val pending = proposal()
        store.putProposal(pending)

        val result = repo.reviseProposal(pending, pending.items)

        assertTrue(result is AppResult.Success)
        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/planner/proposals/prop-1/revise", request.path)
        assertEquals("revise:prop-1:2", request.headers["Idempotency-Key"])
        val body = PlannerJson.readObject(request.bodyJson)!!
        assertEquals(2L, (body["expected_version"] as Number).toLong())
        @Suppress("UNCHECKED_CAST")
        val items = body["items"] as List<Map<String, Any?>>
        assertEquals(1, items.size)
        assertEquals("task", items[0]["item_type"])
        @Suppress("UNCHECKED_CAST")
        val payload = items[0]["payload"] as Map<String, Any?>
        assertEquals("Task A", payload["title"])
        // Revised proposal (version bumped, still pending) is stored.
        assertEquals(3L, store.proposal("prop-1")?.version)
        assertEquals(ProposalStatus.PENDING_APPROVAL, store.proposal("prop-1")?.status)
    }

    // ---- conflicts ------------------------------------------------------------

    @Test
    fun resolveConflict_keepServer_callsBackendAndAppliesResolvedSnapshot() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val transport = FakeTransport { request ->
            if (request.path == "/api/v1/sync/conflicts/conflict-1/resolve") {
                AppResult.Success(
                    ApiResponse(
                        200,
                        """{"entity_type":"task","entity_id":"task-1","entity_version":8,""" +
                            """"payload":${taskWireJson(id = "task-1", title = "Server title", version = 8L)}}""",
                    ),
                )
            } else {
                AppResult.Success(ApiResponse(200, """{"changes":[],"next_cursor":"cA","has_more":false}"""))
            }
        }
        val repo = newRepo(store, transport)
        val blockedOp = SyncOutboxOperation(
            operationId = "op-blocked",
            deviceId = deviceId,
            entityType = "task",
            entityId = "task-1",
            operation = "update",
            baseVersion = 5L,
            payload = mapOf("title" to "Local title"),
            state = OutboxState.BLOCKED_CONFLICT,
        )
        store.putTaskWithOutbox(task(title = "Local title", version = 5L), blockedOp)
        val serverTask = taskWireMap(id = "task-1", title = "Server title", version = 7L)
        store.putConflict(
            PlannerConflict(
                id = "conflict-1",
                entityType = "task",
                entityId = "task-1",
                baseVersion = 5L,
                serverVersion = 7L,
                conflictingFields = listOf("title"),
            ),
            serverTask,
        )

        val result = repo.resolveConflict("conflict-1", keepClient = false)

        assertTrue(result is AppResult.Success)
        val request = transport.requests.first()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/sync/conflicts/conflict-1/resolve", request.path)
        assertEquals("resolve:conflict-1:7:keep_server", request.headers["Idempotency-Key"])
        val body = PlannerJson.readObject(request.bodyJson)!!
        assertEquals("keep_server", body["resolution"])
        assertEquals(7L, (body["expected_server_version"] as Number).toLong())
        assertEquals("Server title", store.task("task-1")?.title)
        assertEquals(8L, store.task("task-1")?.version)
        assertTrue(store.pendingOutbox().isEmpty())
        assertTrue(store.conflicts().isEmpty())
    }

    @Test
    fun resolveConflict_keepClient_sendsBackendResolutionAndAppliesResult() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val transport = FakeTransport { request ->
            if (request.path == "/api/v1/sync/conflicts/conflict-1/resolve") {
                AppResult.Success(
                    ApiResponse(
                        200,
                        """{"entity_type":"task","entity_id":"task-1","entity_version":8,""" +
                            """"payload":${taskWireJson(id = "task-1", title = "Local title", version = 8L)}}""",
                    ),
                )
            } else {
                AppResult.Success(ApiResponse(200, """{"changes":[],"next_cursor":"cA","has_more":false}"""))
            }
        }
        val repo = newRepo(store, transport)
        val blockedOp = SyncOutboxOperation(
            operationId = "op-blocked",
            deviceId = deviceId,
            entityType = "task",
            entityId = "task-1",
            operation = "update",
            baseVersion = 5L,
            payload = mapOf("title" to "Local title"),
            state = OutboxState.BLOCKED_CONFLICT,
        )
        store.putTaskWithOutbox(task(title = "Local title", version = 5L), blockedOp)
        store.putConflict(
            PlannerConflict(
                id = "conflict-1",
                entityType = "task",
                entityId = "task-1",
                baseVersion = 5L,
                serverVersion = 7L,
                conflictingFields = listOf("title"),
            ),
            taskWireMap(id = "task-1", title = "Server title", version = 7L),
        )

        val result = repo.resolveConflict("conflict-1", keepClient = true)

        assertTrue(result is AppResult.Success)
        val request = transport.requests.first()
        val body = PlannerJson.readObject(request.bodyJson)!!
        assertEquals("keep_client", body["resolution"])
        assertEquals("resolve:conflict-1:7:keep_client", request.headers["Idempotency-Key"])
        assertEquals("Local title", store.task("task-1")?.title)
        assertEquals(8L, store.task("task-1")?.version)
        assertTrue(store.pendingOutbox().isEmpty())
        assertTrue(store.conflicts().isEmpty())
    }

    @Test
    fun resolveConflict_withoutTransport_failsAndKeepsConflict() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val repo = newRepo(store, transport = null)
        store.putConflict(
            PlannerConflict("conflict-1", "task", "task-1", 5L, 7L, listOf("title")),
            taskWireMap(id = "task-1", title = "Server title", version = 7L),
        )

        val result = repo.resolveConflict("conflict-1", keepClient = false)

        assertTrue(result is AppResult.Failure)
        assertEquals("remote_unavailable", (result as AppResult.Failure).error.code)
        assertTrue(store.conflicts().isNotEmpty())
    }

    @Test
    fun syncNow_pushConflict_storesConflictForUserDecision() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val transport = FakeTransport { request ->
            when {
                request.path == "/api/v1/sync/push" -> AppResult.Success(
                    ApiResponse(
                        200,
                        """{"results":[{"operation_id":"op-1","status":"conflict",""" +
                            """"conflict_id":"conflict-1","conflicting_fields":["title"],"server_version":7,""" +
                            """"server_payload":${taskWireJson(id = "task-1", title = "Server title", version = 7L)}}]}""",
                    ),
                )
                request.path == "/api/v1/sync/pull" -> AppResult.Success(
                    ApiResponse(200, """{"changes":[],"next_cursor":"cA","has_more":false}"""),
                )
                else -> AppResult.Failure(AppError(code = "unexpected", message = request.path))
            }
        }
        val repo = newRepo(store, transport, idFactory = { "op-1" })
        repo.createTask(task())
        // createTask already attempted a best-effort sync (push -> conflict
        // stored, pull -> empty). The stored conflict must be present and
        // the local task must NOT have been silently overwritten.
        val push = transport.requests.first()
        val pushBody = PlannerJson.readObject(push.bodyJson)!!
        assertEquals(deviceId.value, pushBody["device_id"])
        @Suppress("UNCHECKED_CAST")
        val operations = pushBody["operations"] as List<Map<String, Any?>>
        assertEquals(1, operations.size)
        assertNull(operations.single()["device_id"])
        val pull = transport.requests[1]
        assertEquals("/api/v1/sync/pull", pull.path)
        val pullBody = PlannerJson.readObject(pull.bodyJson)!!
        assertNull(pullBody["cursor"])
        assertEquals(200L, (pullBody["limit"] as Number).toLong())
        assertEquals("cA", store.pullCursor().value)

        val conflict = store.conflicts().single()
        assertEquals("conflict-1", conflict.id)
        assertEquals("task", conflict.entityType)
        assertEquals(7L, conflict.serverVersion)
        assertEquals(listOf("title"), conflict.conflictingFields)
        assertEquals("Write report", store.task("task-1")?.title)
        assertEquals(OutboxState.BLOCKED_CONFLICT, store.pendingOutbox().single().state)
    }

    @Test
    fun syncNow_pushRejected_marksOutboxPermanentlyFailed() = runBlocking {
        val store = InMemoryPlannerLocalStore()
        val transport = FakeTransport { request ->
            when (request.path) {
                "/api/v1/sync/push" -> AppResult.Success(
                    ApiResponse(
                        200,
                        """{"results":[{"operation_id":"op-1","status":"rejected",""" +
                            """"entity_version":null,"conflict_id":null,"error_code":"FORBIDDEN"}]}""",
                    ),
                )
                "/api/v1/sync/pull" -> AppResult.Success(
                    ApiResponse(200, """{"changes":[],"next_cursor":"cA","has_more":false}"""),
                )
                else -> AppResult.Failure(AppError(code = "unexpected", message = request.path))
            }
        }
        val repo = newRepo(store, transport, idFactory = { "op-1" })

        repo.createTask(task())

        assertEquals(OutboxState.PERMANENTLY_FAILED, store.pendingOutbox().single().state)
        assertTrue(store.conflicts().isEmpty())
        // A permanently failed operation is never retried by a later sync.
        val before = transport.requests.size
        repo.syncNow()
        assertEquals(before + 1, transport.requests.size) // pull only
        assertEquals("/api/v1/sync/pull", transport.requests.last().path)
    }

    private fun taskWireMap(id: String, title: String, version: Long): Map<String, Any?> = mapOf(
        "id" to id,
        "title" to title,
        "description" to null,
        "status" to "pending",
        "priority" to 3,
        "start_at" to null,
        "due_at" to null,
        "timezone" to "Europe/Berlin",
        "all_day" to false,
        "version" to version.toDouble(),
        "completed_at" to null,
        "deleted_at" to null,
    )

    private fun taskWireJson(id: String, title: String, version: Long): String =
        PlannerJson.write(taskWireMap(id, title, version))

    companion object {
        private const val NOW_MS = 1_700_000_000_000L

        private const val APPROVE_RESPONSE = """{"proposal":{"id":"prop-1","status":"approved",""" +
            """"summary":"Plan","version":3,"expires_at":null,"items":[]},""" +
            """"tasks":[{"id":"task-created-1","title":"Task A","description":null,"status":"pending",""" +
            """"priority":3,"start_at":null,"due_at":null,"timezone":"Europe/Berlin","all_day":false,""" +
            """"source_type":"agent_proposal","version":1,"completed_at":null,""" +
            """"created_at":"2023-11-14T22:13:20Z","updated_at":"2023-11-14T22:13:20Z"}],""" +
            """"reminders":[{"id":"rem-1","task_id":"task-created-1","remind_at":"2023-11-14T22:13:20Z",""" +
            """"timezone":"Europe/Berlin","status":"scheduled","delivery_channel":"android_local",""" +
            """"reminder_type":"custom","version":1,"created_at":"2023-11-14T22:13:20Z",""" +
            """"updated_at":"2023-11-14T22:13:20Z"}]}"""

        private const val REJECT_RESPONSE = """{"id":"prop-1","status":"rejected","summary":"Plan",""" +
            """"version":3,"expires_at":null,"approved_at":null,"rejected_at":"2023-11-14T22:13:20Z",""" +
            """"created_at":"2023-11-14T22:13:20Z","updated_at":"2023-11-14T22:13:20Z","items":[]}"""

        private const val REVISE_RESPONSE = """{"id":"prop-1","status":"pending_approval","summary":"Plan",""" +
            """"version":3,"expires_at":null,"approved_at":null,"rejected_at":null,""" +
            """"created_at":"2023-11-14T22:13:20Z","updated_at":"2023-11-14T22:13:20Z",""" +
            """"items":[{"id":"item-2","item_type":"task","payload":{"title":"Task A","timezone":"Europe/Berlin"},""" +
            """"schema_version":"1.0","position":0,"validation_status":"valid"}]}"""
    }
}
