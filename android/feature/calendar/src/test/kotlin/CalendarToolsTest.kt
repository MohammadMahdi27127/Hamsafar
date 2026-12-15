package app.hamsafar.android.feature.calendar

import app.hamsafar.android.core.database.CalendarEventDao
import app.hamsafar.android.core.database.CalendarEventEntity
import app.hamsafar.android.core.database.PlannerReminderEntity
import app.hamsafar.android.core.database.PlannerTaskDao
import app.hamsafar.android.core.database.PlannerTaskEntity
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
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

    private val zone: ZoneId = ZoneId.of("Asia/Tehran")
    private val day: Long = LocalDate.of(2025, 3, 21).toEpochDay()

    private fun setup(): Triple<FakeCalendarEventDao, FakePlannerTaskDao, List<app.hamsafar.android.core.toolapi.LocalToolExecutor>> {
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

    private fun tool(
        tools: List<app.hamsafar.android.core.toolapi.LocalToolExecutor>,
        id: String,
    ) = tools.single { it.manifest.toolId == id }

    private fun request(id: String, payload: String) =
        LocalToolRequest(toolId = id, schemaVersion = 1, requestId = "r1", payloadJson = payload)

    @Test
    fun readToolsExecuteImmediately() = runBlocking {
        val (_, _, tools) = setup()
        val result = tool(tools, CalendarToolIds.GET_EVENTS).execute(
            request(CalendarToolIds.GET_EVENTS, """{"epoch_day": $day}""")
        )
        assertTrue(result is LocalToolResult.Success)
        val out = (result as LocalToolResult.Success).outputJson
        assertTrue(out.contains("\"epoch_day\":$day"))
        assertTrue(out.contains("occasions"))
    }

    @Test
    fun writeToolsRequireConfirmation() = runBlocking {
        val (events, _, tools) = setup()
        val payload = """{"title":"جلسه","epoch_day":$day,"all_day":true}"""
        val unconfirmed = tool(tools, CalendarToolIds.CREATE_EVENT).execute(
            request(CalendarToolIds.CREATE_EVENT, payload)
        )
        assertEquals(LocalToolResult.ConfirmationRequired, unconfirmed)
        assertEquals(0, events.rows.size)

        val confirmed = tool(tools, CalendarToolIds.CREATE_EVENT).execute(
            request(CalendarToolIds.CREATE_EVENT, payload.dropLast(1) + ""","confirmed":true}""")
        )
        assertTrue(confirmed is LocalToolResult.Success)
        assertEquals(1, events.rows.size)
    }

    @Test
    fun deleteRequiresConfirmationAndSoftDeletes() = runBlocking {
        val (events, _, tools) = setup()
        val create = tool(tools, CalendarToolIds.CREATE_EVENT).execute(
            request(CalendarToolIds.CREATE_EVENT, """{"title":"رویداد","epoch_day":$day,"all_day":true,"confirmed":true}""")
        )
        assertTrue(create is LocalToolResult.Success)
        val id = events.rows.keys.single()

        val unconfirmed = tool(tools, CalendarToolIds.DELETE_EVENT).execute(
            request(CalendarToolIds.DELETE_EVENT, """{"id":"$id"}""")
        )
        assertEquals(LocalToolResult.ConfirmationRequired, unconfirmed)

        val confirmed = tool(tools, CalendarToolIds.DELETE_EVENT).execute(
            request(CalendarToolIds.DELETE_EVENT, """{"id":"$id","confirmed":true}""")
        )
        assertTrue(confirmed is LocalToolResult.Success)
        assertEquals(0, events.listVisible().size)
    }

    @Test
    fun checkConflictsFindsOverlap() = runBlocking {
        val (events, _, tools) = setup()
        val startMs = LocalDate.ofEpochDay(day).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val endMs = LocalDate.ofEpochDay(day).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val create = tool(tools, CalendarToolIds.CREATE_EVENT).execute(
            request(
                CalendarToolIds.CREATE_EVENT,
                """{"title":"جلسه صبح","epoch_day":$day,"all_day":false,"start_at_epoch_ms":$startMs,"end_at_epoch_ms":$endMs,"confirmed":true}"""
            )
        )
        assertTrue(create is LocalToolResult.Success)

        val result = tool(tools, CalendarToolIds.CHECK_CONFLICTS).execute(
            request(
                CalendarToolIds.CHECK_CONFLICTS,
                """{"title":"جلسه دیگر","epoch_day":$day,"all_day":false,"start_at_epoch_ms":${startMs + 1_800_000L},"end_at_epoch_ms":${endMs + 1_800_000L}}"""
            )
        )
        val failure = result as? LocalToolResult.Failure
        assertEquals(null, failure?.error?.code)
        val out = (result as LocalToolResult.Success).outputJson
        assertTrue(out.contains("جلسه صبح"))
        assertEquals(1, events.rows.size)
    }

    @Test
    fun invalidTimedEventRejected() = runBlocking {
        val (_, _, tools) = setup()
        val result = tool(tools, CalendarToolIds.CREATE_EVENT).execute(
            request(CalendarToolIds.CREATE_EVENT, """{"title":"ناقص","epoch_day":$day,"all_day":false,"confirmed":true}""")
        )
        assertTrue(result is LocalToolResult.Failure)
    }
}
