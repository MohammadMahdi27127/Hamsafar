package app.hamsafar.android.feature.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OccurrenceAndCatalogTest {

    private fun epoch(system: CalendarSystemId, y: Int, m: Int, d: Int): Long =
        CalendarConversions.toEpochDay(system, y, m, d)

    private fun event(
        anchorDay: Long,
        recurrence: EventRecurrence,
        allDay: Boolean = true,
    ) = LocalCalendarEvent(
        id = "e1",
        title = "رویداد آزمایشی",
        allDay = allDay,
        dateEpochDay = anchorDay,
        startAtEpochMs = if (allDay) null else anchorDay * 86_400_000L + 9 * 3_600_000L,
        endAtEpochMs = if (allDay) null else anchorDay * 86_400_000L + 10 * 3_600_000L,
        timezone = "UTC",
        recurrence = recurrence,
    )

    @Test
    fun weeklyExpansionStaysOnSameWeekday() {
        val anchor = epoch(CalendarSystemId.GREGORIAN, 2025, 1, 6) // Monday
        val occs = OccurrenceExpander.expand(
            event(anchor, EventRecurrence.WEEKLY),
            epoch(CalendarSystemId.GREGORIAN, 2025, 1, 1),
            epoch(CalendarSystemId.GREGORIAN, 2025, 1, 31),
        )
        assertEquals(listOf(6L, 13L, 20L, 27L).map { epoch(CalendarSystemId.GREGORIAN, 2025, 1, it.toInt()) }, occs.map { it.epochDay })
    }

    @Test
    fun persianYearlyEsfand30SkipsNonLeapYears() {
        val anchor = epoch(CalendarSystemId.PERSIAN, 1403, 12, 30) // leap year only
        val occs = OccurrenceExpander.expand(
            event(anchor, EventRecurrence.YEARLY_PERSIAN),
            epoch(CalendarSystemId.PERSIAN, 1403, 1, 1),
            epoch(CalendarSystemId.PERSIAN, 1409, 1, 1) - 1,
        )
        // Next Esfand-30-capable year after 1403 within range: 1408 is leap.
        assertEquals(
            listOf(
                epoch(CalendarSystemId.PERSIAN, 1403, 12, 30),
                epoch(CalendarSystemId.PERSIAN, 1408, 12, 30),
            ),
            occs.map { it.epochDay },
        )
    }

    @Test
    fun hijriYearlyRamadanBirthday() {
        val anchor = epoch(CalendarSystemId.HIJRI, 1445, 9, 10)
        val occs = OccurrenceExpander.expand(
            event(anchor, EventRecurrence.YEARLY_HIJRI),
            epoch(CalendarSystemId.HIJRI, 1445, 1, 1),
            epoch(CalendarSystemId.HIJRI, 1447, 12, 29),
        )
        assertEquals(3, occs.size)
        assertTrue(occs.all { CalendarConversions.fromEpochDay(it.epochDay, CalendarSystemId.HIJRI).month == 9 })
    }

    @Test
    fun timedOverlapDetection() {
        val day = epoch(CalendarSystemId.GREGORIAN, 2025, 6, 1)
        val a = OccurrenceExpander.expand(event(day, EventRecurrence.NONE, allDay = false), day, day).single()
        val overlapStart = day * 86_400_000L + 9 * 3_600_000L + 1_800_000L
        val b = EventOccurrence(
            event(day, EventRecurrence.NONE, allDay = false).copy(id = "e2"),
            day, overlapStart, overlapStart + 3_600_000L,
        )
        assertTrue(OccurrenceExpander.overlaps(a, b))
    }

    @Test
    fun catalogNowruzIsOfficialFixed() {
        val occs = OccasionsCatalog.occurrencesBetween(
            epoch(CalendarSystemId.GREGORIAN, 2025, 3, 19),
            epoch(CalendarSystemId.GREGORIAN, 2025, 3, 23),
        )
        val nowruz = occs.firstOrNull { it.template.id == "nowruz-1" }
        assertEquals(epoch(CalendarSystemId.GREGORIAN, 2025, 3, 21), nowruz?.epochDay)
        assertEquals(OccasionConfidence.OFFICIAL_FIXED, nowruz?.template?.confidence)
        assertTrue(nowruz!!.template.officialHoliday)
    }

    @Test
    fun catalogRamadanStartIsEstimatedInformational() {
        val occs = OccasionsCatalog.occurrencesBetween(
            epoch(CalendarSystemId.GREGORIAN, 2025, 2, 27),
            epoch(CalendarSystemId.GREGORIAN, 2025, 3, 4),
        )
        val ramadan = occs.firstOrNull { it.template.id == "ramadan-start" }
        assertEquals(OccasionConfidence.INFORMATIONAL, ramadan?.template?.confidence)
    }

    @Test
    fun catalogHolidaysCarryEstimatedTier() {
        val holidays = OccasionsCatalog.holidaysBetween(
            epoch(CalendarSystemId.GREGORIAN, 2024, 1, 1),
            epoch(CalendarSystemId.GREGORIAN, 2024, 12, 31),
        )
        assertTrue(holidays.isNotEmpty())
        assertTrue(holidays.any { it.template.confidence == OccasionConfidence.OFFICIAL_LUNAR_ESTIMATED })
        assertTrue(holidays.any { it.template.confidence == OccasionConfidence.OFFICIAL_FIXED })
        assertTrue(holidays.all { it.template.officialHoliday })
    }

    @Test
    fun catalogUpcomingIsSortedAndBounded() {
        val from = epoch(CalendarSystemId.GREGORIAN, 2025, 1, 1)
        val upcoming = OccasionsCatalog.upcoming(from, limit = 5)
        assertEquals(5, upcoming.size)
        assertTrue(upcoming.zipWithNext().all { (a, b) -> a.epochDay <= b.epochDay })
        assertTrue(upcoming.all { it.epochDay >= from })
    }
}
