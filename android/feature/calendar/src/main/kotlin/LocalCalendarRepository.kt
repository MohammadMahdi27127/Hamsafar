package app.hamsafar.android.feature.calendar

/**
 * Local calendar repository (Smart Calendar Phases 2–3, 5).
 *
 * Owns personal events (Room `calendar_events` via
 * [app.hamsafar.android.core.database.CalendarEventDao]) and projects
 * Planner tasks read-only from `planner_tasks`
 * ([app.hamsafar.android.core.database.PlannerTaskDao]). Tasks keep
 * their existing ids as the relationship key: completing, editing,
 * rescheduling or deleting a task in Planner necessarily changes its
 * projection here — no second task system exists, and the calendar
 * never writes task rows (completion is routed back through
 * PlannerRepository by the app host).
 *
 * The layer is local-first and offline: no network calls anywhere.
 * The pre-existing backend-mediated Google client
 * ([CalendarRepository]) remains untouched as the Phase-9 sync
 * extension point.
 */

import app.hamsafar.android.core.database.CalendarEventDao
import app.hamsafar.android.core.database.CalendarEventEntity
import app.hamsafar.android.core.database.PlannerTaskDao
import app.hamsafar.android.core.database.PlannerTaskEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** A planner task as projected onto a calendar day (relationship = task id). */
data class CalendarTaskRef(
    val taskId: String,
    val title: String,
    val statusWire: String,
    val priority: Int,
    val epochDay: Long,
    val atEpochMs: Long?,
    val allDay: Boolean,
    val completed: Boolean,
)

class LocalCalendarRepository(
    private val eventDao: CalendarEventDao,
    private val taskDao: PlannerTaskDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
) {
    // ---- personal events ----------------------------------------------------

    suspend fun event(id: String): LocalCalendarEvent? =
        withContext(Dispatchers.IO) { eventDao.getById(id)?.takeUnless { it.deletedAtEpochMs != null }?.toDomain() }

    suspend fun allEvents(): List<LocalCalendarEvent> =
        withContext(Dispatchers.IO) { eventDao.listVisible().map { it.toDomain() } }

    /**
     * Occurrences (recurrence-expanded) for an epoch-day range. Timed
     * recurring occurrences are re-anchored in the event timezone so
     * DST transitions keep the local wall-clock time.
     */
    suspend fun occurrencesBetween(fromEpochDay: Long, toEpochDay: Long): List<EventOccurrence> =
        withContext(Dispatchers.IO) {
            occurrencesBetweenBlocking(fromEpochDay, toEpochDay)
        }

    private fun occurrencesBetweenBlocking(fromEpochDay: Long, toEpochDay: Long): List<EventOccurrence> {
        // Candidate anchors: events starting up to the range end. Daily
        // and weekly series anchored before the range still expand in.
        val candidates = eventDao.listVisible().filter { it.dateEpochDay <= toEpochDay }
        val out = ArrayList<EventOccurrence>()
        for (entity in candidates) {
            val event = entity.toDomain()
            for (occ in OccurrenceExpander.expand(event, fromEpochDay, toEpochDay)) {
                out.add(reanchor(occ))
            }
        }
        return out.sortedWith(compareBy({ it.epochDay }, { it.startAtEpochMs ?: Long.MIN_VALUE }))
    }

    private fun reanchor(occ: EventOccurrence): EventOccurrence {
        val event = occ.event
        val startMs = event.startAtEpochMs ?: return occ
        if (occ.epochDay == event.dateEpochDay) return occ
        val zone = runCatching { ZoneId.of(event.timezone) }.getOrDefault(ZoneId.systemDefault())
        val startLocal = java.time.Instant.ofEpochMilli(startMs).atZone(zone)
        val newStart = LocalDate.ofEpochDay(occ.epochDay).atTime(startLocal.toLocalTime())
            .atZone(zone).toInstant().toEpochMilli()
        val duration = (event.endAtEpochMs ?: startMs) - startMs
        return occ.copy(startAtEpochMs = newStart, endAtEpochMs = newStart + duration)
    }

    suspend fun createEvent(draft: LocalCalendarEvent): LocalCalendarEvent = withContext(Dispatchers.IO) {
        val now = clock()
        val stored = draft.copy(
            id = draft.id.ifBlank { idFactory() },
            createdAtEpochMs = if (draft.createdAtEpochMs == 0L) now else draft.createdAtEpochMs,
            updatedAtEpochMs = now,
            deletedAtEpochMs = null,
        )
        eventDao.upsert(stored.toEntity())
        stored
    }

    suspend fun updateEvent(updated: LocalCalendarEvent): LocalCalendarEvent? = withContext(Dispatchers.IO) {
        val existing = eventDao.getById(updated.id)?.takeUnless { it.deletedAtEpochMs != null }
            ?: return@withContext null
        val stored = updated.copy(
            createdAtEpochMs = existing.createdAtEpochMs,
            updatedAtEpochMs = clock(),
            deletedAtEpochMs = null,
        )
        eventDao.upsert(stored.toEntity())
        stored
    }

    suspend fun deleteEvent(id: String): Boolean = withContext(Dispatchers.IO) {
        val existing = eventDao.getById(id)?.takeUnless { it.deletedAtEpochMs != null }
            ?: return@withContext false
        eventDao.softDelete(id, clock())
        true
    }

    suspend fun searchEvents(query: String): List<LocalCalendarEvent> = withContext(Dispatchers.IO) {
        if (query.isBlank()) emptyList()
        else eventDao.search(query.trim()).map { it.toDomain() }
    }

    /**
     * Timed conflicts of [candidate] against stored events in the
     * candidate's occurrence range. All-day and non-overlapping timed
     * events never conflict. [excludeId] skips the event being edited.
     */
    suspend fun checkConflicts(candidate: LocalCalendarEvent, excludeId: String? = null): List<LocalCalendarEvent> =
        withContext(Dispatchers.IO) {
            if (candidate.allDay || candidate.startAtEpochMs == null) return@withContext emptyList()
            val occurrences = OccurrenceExpander.expand(candidate, candidate.dateEpochDay, candidate.dateEpochDay + 400)
            val conflicts = LinkedHashSet<String>()
            val stored = eventDao.listVisible().filter { it.id != (excludeId ?: candidate.id) && it.id != candidate.id }
            for (entity in stored) {
                val other = entity.toDomain()
                if (other.allDay || other.startAtEpochMs == null) continue
                val otherOccs = OccurrenceExpander.expand(other, candidate.dateEpochDay, candidate.dateEpochDay + 400)
                val clash = occurrences.any { occ -> otherOccs.any { OccurrenceExpander.overlaps(occ, it) } }
                if (clash) conflicts.add(other.id)
            }
            stored.filter { it.id in conflicts }.map { it.toDomain() }
        }

    // ---- planner task projection (read-only) --------------------------------

    /**
     * Tasks whose local day (due date, else start date, in the task's
     * own timezone) falls in the range. Deleted tasks are excluded by
     * the DAO query; completed/cancelled tasks stay visible (styling
     * is a UI concern) so finishing a task is reflected immediately.
     */
    suspend fun tasksBetween(fromEpochDay: Long, toEpochDay: Long): List<CalendarTaskRef> =
        withContext(Dispatchers.IO) {
            taskDao.listVisible().mapNotNull { entity -> entity.toTaskRef() }
                .filter { it.epochDay in fromEpochDay..toEpochDay }
                .sortedBy { it.atEpochMs ?: Long.MAX_VALUE }
        }

    suspend fun taskOn(id: String): CalendarTaskRef? = withContext(Dispatchers.IO) {
        taskDao.getById(id)?.takeUnless { it.deletedAtEpochMs != null }?.toTaskRef()
    }

    private fun PlannerTaskEntity.toTaskRef(): CalendarTaskRef? {
        val at = dueAtEpochMs ?: startAtEpochMs ?: return null
        val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.systemDefault())
        val day = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toEpochDay()
        return CalendarTaskRef(
            taskId = id,
            title = title,
            statusWire = status,
            priority = priority,
            epochDay = day,
            atEpochMs = at,
            allDay = allDay,
            completed = status == "completed",
        )
    }

    // ---- mapping ------------------------------------------------------------

    private fun CalendarEventEntity.toDomain(): LocalCalendarEvent = LocalCalendarEvent(
        id = id,
        title = title,
        description = description,
        category = category,
        location = location,
        allDay = allDay,
        dateEpochDay = dateEpochDay,
        startAtEpochMs = startAtEpochMs,
        endAtEpochMs = endAtEpochMs,
        timezone = timezone,
        recurrence = EventRecurrence.fromWire(recurrence),
        reminderOffsetMinutes = reminderOffsetMinutes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        deletedAtEpochMs = deletedAtEpochMs,
    )

    private fun LocalCalendarEvent.toEntity(): CalendarEventEntity = CalendarEventEntity(
        id = id,
        title = title,
        description = description,
        category = category,
        location = location,
        allDay = allDay,
        dateEpochDay = dateEpochDay,
        startAtEpochMs = startAtEpochMs,
        endAtEpochMs = endAtEpochMs,
        timezone = timezone,
        recurrence = recurrence.wire,
        reminderOffsetMinutes = reminderOffsetMinutes,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
        deletedAtEpochMs = deletedAtEpochMs,
    )
}
