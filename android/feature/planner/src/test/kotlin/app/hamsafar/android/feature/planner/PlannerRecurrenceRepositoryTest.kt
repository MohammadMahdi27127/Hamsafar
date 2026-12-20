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
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerRecurrenceRepositoryTest {

    private class FakeTransport(
        var handler: (ApiRequest) -> AppResult<ApiResponse> = { AppResult.Failure(AppError("offline", "offline")) },
    ) : HamsafarApiTransport {
        val requests = mutableListOf<ApiRequest>()
        override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
            requests += request
            return handler(request)
        }
    }

    private val clock = HamsafarClock { 0L }
    private val deviceId = DeviceId("device-test-1")

    private fun newRepo(transport: HamsafarApiTransport?): PlannerRepository {
        return PlannerRepository(
            store = InMemoryPlannerLocalStore(),
            transport = transport,
            clock = clock,
            deviceId = deviceId,
        )
    }

    private val RECURRENCE_RULE_JSON = """
        {
          "id": "rule-1",
          "task_id": "task-1",
          "rrule": "FREQ=DAILY",
          "timezone": "UTC",
          "starts_at": "2026-01-01T00:00:00Z",
          "ends_at": null,
          "exceptions": [],
          "version": 1,
          "created_at": "2026-01-01T00:00:00Z",
          "updated_at": "2026-01-01T00:00:00Z"
        }
    """.trimIndent()

    @Test
    fun createRecurrence_sendsPostWithIdempotencyKey_andParsesRule() = runBlocking {
        val transport = FakeTransport { request ->
            if (request.path.endsWith("/recurrence") && request.method == "POST") {
                AppResult.Success(ApiResponse(201, RECURRENCE_RULE_JSON))
            } else {
                AppResult.Failure(AppError("unexpected", request.path))
            }
        }
        val repo = newRepo(transport)
        val data = mapOf(
            "rrule" to "FREQ=DAILY",
            "starts_at" to "2026-01-01T00:00:00Z",
            "timezone" to "UTC",
        )

        val result = repo.createRecurrence("task-1", data)

        assertTrue(result is AppResult.Success)
        val rule = (result as AppResult.Success).value
        assertEquals("rule-1", rule.id)
        assertEquals("task-1", rule.taskId)
        assertEquals("FREQ=DAILY", rule.rrule)
        assertEquals("UTC", rule.timezone)
        assertEquals(1L, rule.version)

        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/planner/tasks/task-1/recurrence", request.path)
        assertNotNull(request.headers["Idempotency-Key"])
        assertTrue(!request.headers["Idempotency-Key"]!!.startsWith("create:task-1"))
        val body = PlannerJson.readObject(request.bodyJson)!!
        assertEquals("FREQ=DAILY", body["rrule"])
    }

    @Test
    fun createRecurrence_generatesUniqueKeyForEachIndependentCreate() = runBlocking {
        val transport = FakeTransport { request ->
            if (request.path.endsWith("/recurrence") && request.method == "POST") {
                AppResult.Success(ApiResponse(201, RECURRENCE_RULE_JSON))
            } else {
                AppResult.Failure(AppError("unexpected", request.path))
            }
        }
        val repo = newRepo(transport)
        val data = mapOf(
            "rrule" to "FREQ=DAILY",
            "starts_at" to "2026-01-01T00:00:00Z",
            "timezone" to "UTC",
        )

        repo.createRecurrence("task-1", data)
        repo.createRecurrence("task-1", data)

        val keys = transport.requests.map { it.headers["Idempotency-Key"] }
        assertEquals(2, keys.size)
        assertTrue(keys[0] != keys[1])
    }

    @Test
    fun createRecurrence_withExplicitIdempotencyKey_reusesKey() = runBlocking {
        val transport = FakeTransport { request ->
            if (request.path.endsWith("/recurrence") && request.method == "POST") {
                AppResult.Success(ApiResponse(201, RECURRENCE_RULE_JSON))
            } else {
                AppResult.Failure(AppError("unexpected", request.path))
            }
        }
        val repo = newRepo(transport)
        val data = mapOf(
            "rrule" to "FREQ=DAILY",
            "starts_at" to "2026-01-01T00:00:00Z",
            "timezone" to "UTC",
        )

        repo.createRecurrence("task-1", data, "custom-key-1")
        repo.createRecurrence("task-1", data, "custom-key-1")

        val keys = transport.requests.map { it.headers["Idempotency-Key"] }
        assertEquals(listOf("custom-key-1", "custom-key-1"), keys)
    }

    @Test
    fun createRecurrence_networkFailureRetry_reusesSameKey_thenFinalizes() = runBlocking {
        var attempts = 0
        val transport = FakeTransport { request ->
            if (request.path.endsWith("/recurrence") && request.method == "POST") {
                attempts++
                if (attempts == 1) AppResult.Failure(AppError("offline", "offline"))
                else AppResult.Success(ApiResponse(201, RECURRENCE_RULE_JSON))
            } else AppResult.Failure(AppError("unexpected", request.path))
        }
        val store = InMemoryPlannerLocalStore()
        val repo = PlannerRepository(store = store, transport = transport, clock = clock, deviceId = deviceId)
        val data = mapOf("rrule" to "FREQ=DAILY", "starts_at" to "2026-01-01T00:00:00Z", "timezone" to "UTC")

        val first = repo.createRecurrence("task-1", data)
        val second = repo.createRecurrence("task-1", data)

        assertTrue(first is AppResult.Failure)
        assertTrue(second is AppResult.Success)
        val keys = transport.requests.map { it.headers["Idempotency-Key"] }
        assertEquals(keys[0], keys[1])
        // Completed rows leave the pending set: a later create is independent.
        assertTrue(store.pendingOutbox().none { it.operationId == keys[0] })
        repo.createRecurrence("task-1", data)
        assertTrue(transport.requests.last().headers["Idempotency-Key"] != keys[0])
    }

    @Test
    fun createRecurrence_afterRestart_sameStore_reusesPendingKey() = runBlocking {
        val transport = FakeTransport { AppResult.Failure(AppError("offline", "offline")) }
        val store = InMemoryPlannerLocalStore()
        val data = mapOf("rrule" to "FREQ=DAILY", "timezone" to "UTC")

        PlannerRepository(store = store, transport = transport, clock = clock, deviceId = deviceId)
            .createRecurrence("task-1", data)
        // Simulate process restart: a brand-new repository over the same
        // durable store must reuse the pending operation identity.
        PlannerRepository(store = store, transport = transport, clock = clock, deviceId = deviceId)
            .createRecurrence("task-1", data)

        val keys = transport.requests.map { it.headers["Idempotency-Key"] }
        assertEquals(2, keys.size)
        assertEquals(keys[0], keys[1])
    }

    @Test
    fun createRecurrence_changedPayloadAfterFailure_usesDifferentKey() = runBlocking {
        val transport = FakeTransport { AppResult.Failure(AppError("offline", "offline")) }
        val repo = newRepo(transport)

        repo.createRecurrence("task-1", mapOf("rrule" to "FREQ=DAILY", "timezone" to "UTC"))
        repo.createRecurrence("task-1", mapOf("rrule" to "FREQ=WEEKLY", "timezone" to "UTC"))

        val keys = transport.requests.map { it.headers["Idempotency-Key"] }
        assertTrue(keys[0] != keys[1])
    }

    @Test
    fun getRecurrence_sendsGetAndParsesRule() = runBlocking {
        val transport = FakeTransport { request ->
            if (request.path.endsWith("/recurrence") && request.method == "GET") {
                AppResult.Success(ApiResponse(200, RECURRENCE_RULE_JSON))
            } else {
                AppResult.Failure(AppError("unexpected", request.path))
            }
        }
        val repo = newRepo(transport)

        val result = repo.getRecurrence("task-1")

        assertTrue(result is AppResult.Success)
        val rule = (result as AppResult.Success).value
        assertEquals("rule-1", rule.id)
        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/planner/tasks/task-1/recurrence", request.path)
    }

    @Test
    fun updateRecurrence_sendsPatchWithExpectedVersion() = runBlocking {
        val transport = FakeTransport { request ->
            if (request.path.endsWith("/recurrence") && request.method == "PATCH") {
                AppResult.Success(ApiResponse(200, RECURRENCE_RULE_JSON))
            } else {
                AppResult.Failure(AppError("unexpected", request.path))
            }
        }
        val repo = newRepo(transport)
        val data = mapOf("rrule" to "FREQ=WEEKLY")

        val result = repo.updateRecurrence("task-1", 1L, data)

        assertTrue(result is AppResult.Success)
        val request = transport.requests.single()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v1/planner/tasks/task-1/recurrence", request.path)
        val body = PlannerJson.readObject(request.bodyJson)!!
        assertEquals(1L, (body["expected_version"] as Number).toLong())
        assertEquals("FREQ=WEEKLY", body["rrule"])
    }

    @Test
    fun deleteRecurrence_sendsDeleteWithExpectedVersionQuery() = runBlocking {
        val transport = FakeTransport { request ->
            if (request.path.contains("/recurrence") && request.method == "DELETE") {
                AppResult.Success(ApiResponse(204, null))
            } else {
                AppResult.Failure(AppError("unexpected", request.path))
            }
        }
        val repo = newRepo(transport)

        val result = repo.deleteRecurrence("task-1", 1L)

        assertTrue(result is AppResult.Success)
        val request = transport.requests.single()
        assertEquals("DELETE", request.method)
        assertEquals("/api/v1/planner/tasks/task-1/recurrence?expected_version=1", request.path)
    }

    @Test
    fun getOccurrences_sendsGetWithFromAndTo() = runBlocking {
        val transport = FakeTransport { request ->
            if (request.path.contains("/occurrences") && request.method == "GET") {
                AppResult.Success(ApiResponse(200, """{"task_id":"task-1","items":[]}"""))
            } else {
                AppResult.Failure(AppError("unexpected", request.path))
            }
        }
        val repo = newRepo(transport)

        val result = repo.getOccurrences("task-1", 0L, 1000L)

        assertTrue(result is AppResult.Success)
        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertTrue(request.path.contains("/api/v1/planner/tasks/task-1/recurrence/occurrences?"))
        assertTrue(request.path.contains("from="))
        assertTrue(request.path.contains("to="))
    }

    @Test
    fun recurrenceMethods_withoutTransport_failRemoteUnavailable() = runBlocking {
        val repo = newRepo(null)
        val create = repo.createRecurrence("task-1", mapOf("rrule" to "FREQ=DAILY"))
        val get = repo.getRecurrence("task-1")
        val update = repo.updateRecurrence("task-1", 1L, mapOf("rrule" to "FREQ=DAILY"))
        val delete = repo.deleteRecurrence("task-1", 1L)
        val occ = repo.getOccurrences("task-1", 0L, 1L)

        listOf(create, get, update, delete, occ).forEach { result ->
            assertTrue(result is AppResult.Failure)
            assertEquals("remote_unavailable", (result as AppResult.Failure).error.code)
        }
    }
}
