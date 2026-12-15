package app.hamsafar.android.feature.calendar

/**
 * Local Smart Calendar domain models (Phase 2/5).
 *
 * One event, one canonical placement: timed events carry epoch-ms
 * instants; all-day events carry a date-only epoch day. [dateEpochDay]
 * (in the event [timezone]) always records the local day so display
 * in any of the three systems is a pure conversion away.
 *
 * Recurrence is deliberately narrow: none|daily|weekly plus yearly
 * anniversaries anchored in each calendar system (birthdays and
 * personal anniversaries in Persian/Hijri/Gregorian terms). Yearly
 * occurrences that do not exist in a given year (e.g. Esfand 30 in a
 * non-leap year, Feb 29) are skipped, never clamped to a wrong day.
 */

enum class EventRecurrence(val wire: String) {
    NONE("none"), DAILY("daily"), WEEKLY("weekly"),
    YEARLY_PERSIAN("yearly_persian"), YEARLY_HIJRI("yearly_hijri"),
    YEARLY_GREGORIAN("yearly_gregorian");

    fun system(): CalendarSystemId? = when (this) {
        YEARLY_PERSIAN -> CalendarSystemId.PERSIAN
        YEARLY_HIJRI -> CalendarSystemId.HIJRI
        YEARLY_GREGORIAN -> CalendarSystemId.GREGORIAN
        else -> null
    }

    companion object {
        fun fromWire(wire: String?): EventRecurrence =
            entries.firstOrNull { it.wire == wire } ?: NONE
    }
}

data class LocalCalendarEvent(
    val id: String,
    val title: String,
    val description: String? = null,
    /** Wire category; local events are personal (tasks/occasions project separately). */
    val category: String = "personal",
    val location: String? = null,
    val allDay: Boolean = false,
    /** Local day (epoch day in [timezone]); always set. */
    val dateEpochDay: Long,
    val startAtEpochMs: Long? = null,
    val endAtEpochMs: Long? = null,
    val timezone: String,
    val recurrence: EventRecurrence = EventRecurrence.NONE,
    val reminderOffsetMinutes: Long? = null,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    val deletedAtEpochMs: Long? = null,
) {
    val isDeleted: Boolean get() = deletedAtEpochMs != null
}

/** One expanded occurrence of an event on a concrete epoch day. */
data class EventOccurrence(
    val event: LocalCalendarEvent,
    val epochDay: Long,
    /** Timed occurrence start (epoch ms); null for all-day events. */
    val startAtEpochMs: Long?,
    val endAtEpochMs: Long?,
)

object OccurrenceExpander {

    private const val MAX_OCCURRENCES = 400

    /**
     * Expands [event] over [fromEpochDay]..[toEpochDay] (inclusive).
     * The anchor day itself is only included when inside the range.
     */
    fun expand(
        event: LocalCalendarEvent,
        fromEpochDay: Long,
        toEpochDay: Long,
    ): List<EventOccurrence> {
        if (toEpochDay < fromEpochDay || event.isDeleted) return emptyList()
        val anchor = event.dateEpochDay
        val days = when (event.recurrence) {
            EventRecurrence.NONE -> listOf(anchor).filter { it in fromEpochDay..toEpochDay }
            EventRecurrence.DAILY -> daily(anchor, fromEpochDay, toEpochDay, step = 1L)
            EventRecurrence.WEEKLY -> daily(anchor, fromEpochDay, toEpochDay, step = 7L)
            else -> yearly(event, fromEpochDay, toEpochDay)
        }
        return days.take(MAX_OCCURRENCES).map { day ->
            occurrenceOn(event, day)
        }
    }

    private fun daily(anchor: Long, from: Long, to: Long, step: Long): List<Long> {
        if (to < anchor) return emptyList()
        var first = anchor
        if (first < from) {
            val missed = (from - anchor + step - 1) / step
            first = anchor + missed * step
        }
        val out = ArrayList<Long>()
        var day = first
        while (day <= to && out.size < MAX_OCCURRENCES) {
            out.add(day)
            day += step
        }
        return out
    }

    private fun yearly(event: LocalCalendarEvent, from: Long, to: Long): List<Long> {
        val system = event.recurrence.system() ?: return emptyList()
        val anchorDate = CalendarConversions.fromEpochDay(event.dateEpochDay, system)
        val fromDate = CalendarConversions.fromEpochDay(from, system)
        val toDate = CalendarConversions.fromEpochDay(to, system)
        val out = ArrayList<Long>()
        var year = anchorDate.year
        while (year <= toDate.year && out.size < MAX_OCCURRENCES) {
            if (year >= fromDate.year &&
                CalendarConversions.isValid(system, year, anchorDate.month, anchorDate.day)
            ) {
                val day = CalendarConversions.toEpochDay(system, year, anchorDate.month, anchorDate.day)
                if (day in from..to) out.add(day)
            }
            year++
        }
        return out
    }

    private fun occurrenceOn(event: LocalCalendarEvent, epochDay: Long): EventOccurrence {
        if (event.allDay || event.startAtEpochMs == null) {
            return EventOccurrence(event, epochDay, null, event.endAtEpochMs?.let {
                // All-day end is date-based; keep null instants for all-day.
                null
            })
        }
        val dayShiftMs = (epochDay - event.dateEpochDay) * 86_400_000L
        // NOTE: UTC-day shift is exact for the anchor-relative placement
        // the repository stores (startAt decomposed in event timezone
        // at creation); DST-zone drift beyond ±1h is corrected by the
        // repository re-anchoring timed occurrences in its timezone.
        return EventOccurrence(
            event = event,
            epochDay = epochDay,
            startAtEpochMs = event.startAtEpochMs + dayShiftMs,
            endAtEpochMs = event.endAtEpochMs?.let { it + dayShiftMs },
        )
    }

    /** True when two timed occurrences on the same epoch day overlap in time. */
    fun overlaps(a: EventOccurrence, b: EventOccurrence): Boolean {
        val aStart = a.startAtEpochMs ?: return false
        val bStart = b.startAtEpochMs ?: return false
        val aEnd = a.endAtEpochMs ?: (aStart + 60 * 60_000L)
        val bEnd = b.endAtEpochMs ?: (bStart + 60 * 60_000L)
        return aStart < bEnd && bStart < aEnd
    }
}
