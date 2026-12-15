package app.hamsafar.android.feature.calendar

/**
 * AI local tools for the Smart Calendar (Phase 5).
 *
 * Provider-neutral executors over [LocalCalendarRepository] only —
 * the AI never touches Room/SQL directly. Read tools execute
 * immediately; create/update/delete return
 * [app.hamsafar.android.core.toolapi.LocalToolResult.ConfirmationRequired]
 * until the payload carries `"confirmed": true` (the runtime/UX
 * confirmation step owned by :core:tool-runtime / chat). There is no
 * ToolRuntime implementation in the app yet, so these executors are
 * the contract surface the future runtime/registry will call; no
 * chat wiring is faked.
 *
 * Payloads use canonical storage coordinates (epoch_day / epoch-ms);
 * converting a user's words ("فردا", "عید نوروز") into epoch days is
 * the deterministic job of [CalendarConversions] + [OccasionsCatalog]
 * upstream, never a guess inside a tool.
 */

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.toolapi.LocalToolExecutor
import app.hamsafar.android.core.toolapi.LocalToolManifest
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import java.time.LocalDate
import java.time.ZoneId

object CalendarToolIds {
    const val GET_TODAY = "calendar.get_today"
    const val GET_EVENTS = "calendar.get_events"
    const val GET_UPCOMING = "calendar.get_upcoming"
    const val GET_EVENTS_BY_RANGE = "calendar.get_events_by_range"
    const val SEARCH_EVENTS = "calendar.search_events"
    const val GET_HOLIDAYS = "calendar.get_holidays"
    const val CHECK_CONFLICTS = "calendar.check_conflicts"
    const val CREATE_EVENT = "calendar.create_event"
    const val UPDATE_EVENT = "calendar.update_event"
    const val DELETE_EVENT = "calendar.delete_event"
}

private fun manifest(id: String, confirmation: Boolean) = LocalToolManifest(
    toolId = id,
    schemaVersion = 1,
    titleKey = "tool.$id.title",
    descriptionKey = "tool.$id.description",
    requiresConfirmation = confirmation,
)

private class CalendarTool(
    override val manifest: LocalToolManifest,
    private val handler: suspend (Map<String, Any?>) -> LocalToolResult,
) : LocalToolExecutor {
    override suspend fun execute(request: LocalToolRequest): LocalToolResult {
        if (request.toolId != manifest.toolId || request.schemaVersion != manifest.schemaVersion) {
            return LocalToolResult.Failure(
                AppError("tool_contract_mismatch", "Tool contract mismatch for ${request.toolId}.")
            )
        }
        val payload = request.payloadJson.takeIf { it.isNotBlank() }
            ?.let { CalendarJson.readObject(it) }
            ?: if (request.payloadJson.isBlank()) emptyMap() else null
            ?: return LocalToolResult.Failure(
                AppError("invalid_payload", "Tool payload is not a JSON object.")
            )
        return handler(payload)
    }
}

private fun failure(code: String, message: String): LocalToolResult =
    LocalToolResult.Failure(AppError(code, message))

private fun success(output: Map<String, Any?>): LocalToolResult =
    LocalToolResult.Success(CalendarJson.write(output))

/**
 * Builds all calendar tool executors bound to [repository].
 * [zoneSupplier] resolves the default timezone (device zone in prod).
 */
fun calendarToolExecutors(
    repository: LocalCalendarRepository,
    zoneSupplier: () -> ZoneId = { ZoneId.systemDefault() },
    clock: () -> Long = { System.currentTimeMillis() },
): List<LocalToolExecutor> {
    fun zoneOf(p: Map<String, Any?>): ZoneId =
        (p["timezone"] as? String)?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: zoneSupplier()

    fun dayOf(p: Map<String, Any?>, zone: ZoneId, defaultToday: Boolean = false): Long? {
        (p["epoch_day"] as? Number)?.let { return it.toLong() }
        (p["date_epoch_day"] as? Number)?.let { return it.toLong() }
        (p["date"] as? String)?.let { iso ->
            runCatching { LocalDate.parse(iso).toEpochDay() }.getOrNull()?.let { return it }
        }
        return if (defaultToday) LocalDate.now(zone).toEpochDay() else null
    }

    fun eventToMap(event: LocalCalendarEvent): Map<String, Any?> = mapOf(
        "id" to event.id,
        "title" to event.title,
        "description" to event.description,
        "location" to event.location,
        "all_day" to event.allDay,
        "date_epoch_day" to event.dateEpochDay,
        "start_at_epoch_ms" to event.startAtEpochMs,
        "end_at_epoch_ms" to event.endAtEpochMs,
        "timezone" to event.timezone,
        "recurrence" to event.recurrence.wire,
        "reminder_offset_minutes" to event.reminderOffsetMinutes,
        "category" to event.category,
    )

    fun taskToMap(task: CalendarTaskRef): Map<String, Any?> = mapOf(
        "task_id" to task.taskId,
        "title" to task.title,
        "status" to task.statusWire,
        "priority" to task.priority,
        "date_epoch_day" to task.epochDay,
        "at_epoch_ms" to task.atEpochMs,
        "all_day" to task.allDay,
        "completed" to task.completed,
    )

    fun occasionToMap(occ: OccasionOccurrence): Map<String, Any?> = mapOf(
        "id" to occ.template.id,
        "title" to occ.template.title,
        "date_epoch_day" to occ.epochDay,
        "category" to occ.template.category.name,
        "official_holiday" to occ.template.officialHoliday,
        "confidence" to occ.template.confidence.name,
        "dataset_version" to OccasionsCatalog.DATASET_VERSION,
    )

    suspend fun dayBundle(day: Long): Map<String, Any?> {
        val events = repository.occurrencesBetween(day, day)
            .map { eventToMap(it.event) + ("occurrence_epoch_day" to it.epochDay) }
        val tasks = repository.tasksBetween(day, day).map { taskToMap(it) }
        val occasions = OccasionsCatalog.occurrencesBetween(day, day).map { occasionToMap(it) }
        return mapOf(
            "epoch_day" to day,
            "dates" to mapOf(
                "persian" to CalendarConversions.fromEpochDay(day, CalendarSystemId.PERSIAN).let {
                    mapOf("year" to it.year, "month" to it.month, "day" to it.day)
                },
                "hijri" to CalendarConversions.fromEpochDay(day, CalendarSystemId.HIJRI).let {
                    mapOf("year" to it.year, "month" to it.month, "day" to it.day)
                },
                "gregorian" to CalendarConversions.fromEpochDay(day, CalendarSystemId.GREGORIAN).let {
                    mapOf("year" to it.year, "month" to it.month, "day" to it.day)
                },
            ),
            "events" to events,
            "tasks" to tasks,
            "occasions" to occasions,
        )
    }

    fun parseDraft(p: Map<String, Any?>, zone: ZoneId, id: String = ""): LocalCalendarEvent? {
        val title = (p["title"] as? String)?.trim().orEmpty()
        if (title.isBlank()) return null
        val day = dayOf(p, zone) ?: return null
        val allDay = p["all_day"] as? Boolean ?: false
        val startMs = (p["start_at_epoch_ms"] as? Number)?.toLong()
        val endMs = (p["end_at_epoch_ms"] as? Number)?.toLong()
        if (!allDay && startMs == null) return null
        val now = clock()
        return LocalCalendarEvent(
            id = id,
            title = title,
            description = p["description"] as? String,
            location = p["location"] as? String,
            category = p["category"] as? String ?: "personal",
            allDay = allDay,
            dateEpochDay = day,
            startAtEpochMs = if (allDay) null else startMs,
            endAtEpochMs = if (allDay) null else endMs,
            timezone = zone.id,
            recurrence = EventRecurrence.fromWire(p["recurrence"] as? String),
            reminderOffsetMinutes = (p["reminder_offset_minutes"] as? Number)?.toLong(),
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
    }

    fun confirmed(p: Map<String, Any?>): Boolean = p["confirmed"] == true

    return listOf(
        CalendarTool(manifest(CalendarToolIds.GET_TODAY, confirmation = false)) { p ->
            val zone = zoneOf(p)
            success(dayBundle(LocalDate.now(zone).toEpochDay()))
        },
        CalendarTool(manifest(CalendarToolIds.GET_EVENTS, confirmation = false)) { p ->
            val zone = zoneOf(p)
            val day = dayOf(p, zone, defaultToday = true)
                ?: return@CalendarTool failure("missing_epoch_day", "epoch_day (or ISO date) is required.")
            success(dayBundle(day))
        },
        CalendarTool(manifest(CalendarToolIds.GET_UPCOMING, confirmation = false)) { p ->
            val zone = zoneOf(p)
            val days = ((p["days"] as? Number)?.toInt() ?: 30).coerceIn(1, 366)
            val from = dayOf(p, zone) ?: LocalDate.now(zone).toEpochDay()
            val to = from + days - 1
            success(
                mapOf(
                    "from_epoch_day" to from,
                    "to_epoch_day" to to,
                    "events" to repository.occurrencesBetween(from, to)
                        .map { eventToMap(it.event) + ("occurrence_epoch_day" to it.epochDay) },
                    "tasks" to repository.tasksBetween(from, to).map { taskToMap(it) },
                    "occasions" to OccasionsCatalog.occurrencesBetween(from, to).map { occasionToMap(it) },
                )
            )
        },
        CalendarTool(manifest(CalendarToolIds.GET_EVENTS_BY_RANGE, confirmation = false)) { p ->
            val from = (p["from_epoch_day"] as? Number)?.toLong()
            val to = (p["to_epoch_day"] as? Number)?.toLong()
            if (from == null || to == null || to < from) {
                return@CalendarTool failure("invalid_range", "from_epoch_day/to_epoch_day range is required.")
            }
            success(
                mapOf(
                    "from_epoch_day" to from,
                    "to_epoch_day" to to,
                    "events" to repository.occurrencesBetween(from, to)
                        .map { eventToMap(it.event) + ("occurrence_epoch_day" to it.epochDay) },
                    "tasks" to repository.tasksBetween(from, to).map { taskToMap(it) },
                    "occasions" to OccasionsCatalog.occurrencesBetween(from, to).map { occasionToMap(it) },
                )
            )
        },
        CalendarTool(manifest(CalendarToolIds.SEARCH_EVENTS, confirmation = false)) { p ->
            val query = (p["query"] as? String).orEmpty()
            if (query.isBlank()) return@CalendarTool failure("missing_query", "query is required.")
            success(mapOf("events" to repository.searchEvents(query).map { eventToMap(it) }))
        },
        CalendarTool(manifest(CalendarToolIds.GET_HOLIDAYS, confirmation = false)) { p ->
            val zone = zoneOf(p)
            val from = (p["from_epoch_day"] as? Number)?.toLong()
                ?: dayOf(p, zone)
                ?: LocalDate.now(zone).toEpochDay()
            val days = ((p["days"] as? Number)?.toInt() ?: 366).coerceIn(1, 800)
            val to = (p["to_epoch_day"] as? Number)?.toLong() ?: (from + days - 1)
            success(
                mapOf(
                    "from_epoch_day" to from,
                    "to_epoch_day" to to,
                    "dataset_version" to OccasionsCatalog.DATASET_VERSION,
                    "holidays" to OccasionsCatalog.holidaysBetween(from, to).map { occasionToMap(it) },
                )
            )
        },
        CalendarTool(manifest(CalendarToolIds.CHECK_CONFLICTS, confirmation = false)) { p ->
            val zone = zoneOf(p)
            val candidate = parseDraft(p, zone)
                ?: return@CalendarTool failure("invalid_event", "Candidate event is incomplete or invalid.")
            val conflicts = repository.checkConflicts(candidate)
            success(mapOf("conflicts" to conflicts.map { eventToMap(it) }))
        },
        CalendarTool(manifest(CalendarToolIds.CREATE_EVENT, confirmation = true)) { p ->
            if (!confirmed(p)) return@CalendarTool LocalToolResult.ConfirmationRequired
            val zone = zoneOf(p)
            val draft = parseDraft(p, zone)
                ?: return@CalendarTool failure("invalid_event", "Event payload is incomplete or invalid.")
            val saved = repository.createEvent(draft)
            success(mapOf("event" to eventToMap(saved)))
        },
        CalendarTool(manifest(CalendarToolIds.UPDATE_EVENT, confirmation = true)) { p ->
            if (!confirmed(p)) return@CalendarTool LocalToolResult.ConfirmationRequired
            val id = (p["id"] as? String).orEmpty()
            if (id.isBlank()) return@CalendarTool failure("missing_id", "Event id is required.")
            val zone = zoneOf(p)
            val existing = repository.event(id)
                ?: return@CalendarTool failure("event_not_found", "Event not found.")
            val draft = parseDraft(p, zone, id = id)
                ?: return@CalendarTool failure("invalid_event", "Event payload is incomplete or invalid.")
            val merged = draft.copy(createdAtEpochMs = existing.createdAtEpochMs)
            val saved = repository.updateEvent(merged)
                ?: return@CalendarTool failure("event_not_found", "Event not found.")
            success(mapOf("event" to eventToMap(saved)))
        },
        CalendarTool(manifest(CalendarToolIds.DELETE_EVENT, confirmation = true)) { p ->
            if (!confirmed(p)) return@CalendarTool LocalToolResult.ConfirmationRequired
            val id = (p["id"] as? String).orEmpty()
            if (id.isBlank()) return@CalendarTool failure("missing_id", "Event id is required.")
            val deleted = repository.deleteEvent(id)
            if (!deleted) return@CalendarTool failure("event_not_found", "Event not found.")
            success(mapOf("deleted" to true, "id" to id))
        },
    )
}
