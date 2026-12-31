package app.hamsafar.android.feature.calendar

import app.hamsafar.android.core.database.CalendarEventDao
import app.hamsafar.android.core.database.CalendarEventEntity
import app.hamsafar.android.core.database.PlannerReminderEntity
import app.hamsafar.android.core.database.PlannerTaskDao
import app.hamsafar.android.core.database.PlannerTaskEntity
import app.hamsafar.android.core.permissions.PermissionGateway
import app.hamsafar.android.core.permissions.PermissionState
import app.hamsafar.android.core.toolapi.LocalToolExecutor
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import app.hamsafar.android.core.toolruntime.DefaultToolRuntime
import app.hamsafar.android.core.toolruntime.ToolExecutionAuthorization
import app.hamsafar.android.core.toolruntime.canonicalToolInputHash
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

private class FakeCalendarEventDao : CalendarEventDao {
    val rows = linkedMapOf<String, CalendarEventEntity>()
    override fun getById(id: String) = rows[id]
    override fun listVisible() = rows.values.filter { it.deletedAtEpochMs == null }
        .sortedWith(compareBy({ it.dateEpochDay }, { it.startAtEpochMs ?: Long.MIN_VALUE }))
    override fun listBetween(fromEpochDay: Long, toEpochDay: Long) =
        listVisible().filter { it.dateEpochDay in fromEpochDay..toEpochDay }
    override fun search(query: String) = listVisible().filter {
        it.title.contains(query) || (it.description?.contains(query) == true)
    }
    override fun upsert(event: CalendarEventEntity) { rows[event.id] = event }
    override fun softDelete(id: String, atEpochMs: Long) {
        rows[id]?.let { rows[id] = it.copy(deletedAtEpochMs = atEpochMs, updatedAtEpochMs = atEpochMs) }
    }
}

private class FakePlannerTaskDao : PlannerTaskDao {
    val rows = linkedMapOf<String, PlannerTaskEntity>()
    override fun getById(id: String) = rows[id]
    override fun listVisible() = rows.values.filter { it.deletedAtEpochMs == null }
    override fun upsert(task: PlannerTaskEntity) { rows[task.id] = task }
    override fun remindersFor(taskId: String): List<PlannerReminderEntity> = emptyList()
    override fun upsertReminder(reminder: PlannerReminderEntity) = Unit
}

class CalendarToolsTest {

    private object GrantedPermissions : PermissionGateway {
        override suspend fun state(permissionId: String) = PermissionState.Granted
        override suspend fun requestPermission(permissionId: String) = PermissionState.Granted
    }

    private val zone: ZoneId = ZoneId.of("Asia/Tehran")
    private val day: Long = LocalDate.of(2025, 3, 21).toEpochDay()

    private fun setup(): Triple<FakeCalendarEventDao, FakePlannerTaskDao, List<LocalToolExecutor>> {
        val events = FakeCalendarEventDao()
        val tasks = FakePlannerTaskDao()
        val repo = LocalCalendarRepository(
            eventDao = events,
            taskDao = tasks,
            clock = { 1_000L },
            idFactory = { "generated-id" },
        )
        return Triple(events, tasks, calendarToolExecutors(repo, zoneSupplier = { zone }, clock = { 1_000L }))
    }

    private fun tool(tools: List<LocalToolExecutor>, id: String) =
        tools.single { it.manifest.toolId == id }

    private fun request(id: String, payload: String) =
        LocalToolRequest(toolId = id, schemaVersion = 1, requestId = "r1", payloadJson = payload)

    private fun runtime(tools: List<LocalToolExecutor>) = DefaultToolRuntime(tools, GrantedPermissions)

    private suspend fun authorized(runtime: DefaultToolRuntime, request: LocalToolRequest): LocalToolResult =
        runtime.invokeAuthorized(
            request,
            requireNotNull(
                ToolExecutionAuthorization.fromValidatedDeviceAction(
                    request, request.requestId, canonicalToolInputHash(request.payloadJson),
                ),
            ),
        )

    @Test
    fun readToolsExecuteThroughTheSharedRuntime() = runBlocking {
        val (_, _, tools) = setup()
        val result = runtime(tools).invoke(
            request(CalendarToolIds.GET_EVENTS, """{"epoch_day":$day}"""),
        )
        assertTrue(result is LocalToolResult.Success)
        val out = (result as LocalToolResult.Success).outputJson
        assertTrue(out.contains("\"epoch_day\":$day"))
        assertTrue(out.contains("occasions"))
    }

    @Test
    fun writeToolsRequireConfirmationAndAuthorizedExecutionWrites() = runBlocking {
        val (events, _, tools) = setup()
        val runtime = runtime(tools)
        val payload = """{"title":"جلسه","epoch_day":$day,"all_day":true}"""
        assertTrue(tool(tools, CalendarToolIds.CREATE_EVENT).manifest.requiresConfirmation)

        assertEquals(
            LocalToolResult.ConfirmationRequired,
            runtime.invoke(request(CalendarToolIds.CREATE_EVENT, payload)),
        )
        assertEquals(0, events.rows.size)

        assertTrue(authorized(runtime, request(CalendarToolIds.CREATE_EVENT, payload)) is LocalToolResult.Success)
        assertEquals(1, events.rows.size)
    }

    @Test
    fun modelControlledConfirmedFieldDoesNotBypassTheRuntimeGate() = runBlocking {
        val (events, _, tools) = setup()
        val runtime = runtime(tools)
        val payload = """{"title":"جلسه","epoch_day":$day,"all_day":true,"confirmed":true}"""

        assertEquals(
            LocalToolResult.ConfirmationRequired,
            runtime.invoke(request(CalendarToolIds.CREATE_EVENT, payload)),
        )
        assertEquals(0, events.rows.size)
    }

    @Test
    fun modelControlledFalseFieldDoesNotChangeConfirmationSemantics() = runBlocking {
        val (events, _, tools) = setup()
        val runtime = runtime(tools)
        val payload = """{"title":"????","epoch_day":$day,"all_day":true,"confirmed":false}"""

        assertEquals(
            LocalToolResult.ConfirmationRequired,
            runtime.invoke(request(CalendarToolIds.CREATE_EVENT, payload)),
        )
        assertEquals(0, events.rows.size)
    }

    @Test
    fun updateCannotWriteWithoutTrustedAuthorization() = runBlocking {
        val (events, _, tools) = setup()
        val runtime = runtime(tools)
        val create = authorized(
            runtime,
            request(CalendarToolIds.CREATE_EVENT, """{"title":"?????","epoch_day":$day,"all_day":true}"""),
        )
        assertTrue(create is LocalToolResult.Success)
        val id = events.rows.keys.single()
        val before = events.rows.getValue(id)
        val updateRequest = request(
            CalendarToolIds.UPDATE_EVENT,
            """{"id":"$id","title":"????","epoch_day":$day,"all_day":true}""",
        )

        assertEquals(LocalToolResult.ConfirmationRequired, runtime.invoke(updateRequest))
        assertEquals(before, events.rows.getValue(id))
    }

    @Test
    fun deleteRequiresConfirmationAndAuthorizedExecutionSoftDeletes() = runBlocking {
        val (events, _, tools) = setup()
        val runtime = runtime(tools)
        val createRequest = request(
            CalendarToolIds.CREATE_EVENT,
            """{"title":"رویداد","epoch_day":$day,"all_day":true}""",
        )
        assertTrue(authorized(runtime, createRequest) is LocalToolResult.Success)
        val id = events.rows.keys.single()

        val executor = tool(tools, CalendarToolIds.DELETE_EVENT)
        assertTrue(executor.manifest.requiresConfirmation)
        val deleteRequest = request(CalendarToolIds.DELETE_EVENT, """{"id":"$id"}""")
        assertEquals(LocalToolResult.ConfirmationRequired, runtime.invoke(deleteRequest))
        assertTrue(authorized(runtime, deleteRequest) is LocalToolResult.Success)
        assertEquals(0, events.listVisible().size)
    }

    @Test
    fun checkConflictsFindsOverlapThroughTheSharedRuntime() = runBlocking {
        val (events, _, tools) = setup()
        val runtime = runtime(tools)
        val startMs = LocalDate.ofEpochDay(day).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val endMs = LocalDate.ofEpochDay(day).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val create = authorized(
            runtime,
            request(
                CalendarToolIds.CREATE_EVENT,
                """{"title":"جلسه صبح","epoch_day":$day,"all_day":false,"start_at_epoch_ms":$startMs,"end_at_epoch_ms":$endMs}""",
            ),
        )
        assertTrue(create is LocalToolResult.Success)

        val result = runtime.invoke(
            request(
                CalendarToolIds.CHECK_CONFLICTS,
                """{"title":"جلسه دیگر","epoch_day":$day,"all_day":false,"start_at_epoch_ms":${startMs + 1_800_000L},"end_at_epoch_ms":${endMs + 1_800_000L}}""",
            ),
        )
        val failure = result as? LocalToolResult.Failure
        assertEquals(null, failure?.error?.code)
        val out = (result as LocalToolResult.Success).outputJson
        assertTrue(out.contains("جلسه صبح"))
        assertEquals(1, events.rows.size)
    }

    @Test
    fun invalidTimedEventRejectedAfterAuthorizedGate() = runBlocking {
        val (_, _, tools) = setup()
        val runtime = runtime(tools)
        val invalidRequest = request(
            CalendarToolIds.CREATE_EVENT,
            """{"title":"ناقص","epoch_day":$day,"all_day":false}""",
        )
        assertEquals(LocalToolResult.ConfirmationRequired, runtime.invoke(invalidRequest))
        val result = authorized(runtime, invalidRequest)
        assertTrue(result is LocalToolResult.Failure)
    }
}
