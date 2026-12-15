package app.hamsafar.android.feature.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CalendarConversionsTest {

    private fun gregEpoch(y: Int, m: Int, d: Int): Long =
        CalendarConversions.toEpochDay(CalendarSystemId.GREGORIAN, y, m, d)

    @Test
    fun persianNowruzAnchors() {
        // Official anchors: 1403-01-01 = 2024-03-20, 1404-01-01 = 2025-03-21
        // (1403 is a leap year; the 2025 equinox fell after noon in Tehran).
        assertEquals(gregEpoch(2024, 3, 20), CalendarConversions.toEpochDay(CalendarSystemId.PERSIAN, 1403, 1, 1))
        assertEquals(gregEpoch(2025, 3, 21), CalendarConversions.toEpochDay(CalendarSystemId.PERSIAN, 1404, 1, 1))
        val d = CalendarConversions.fromEpochDay(gregEpoch(2024, 3, 20), CalendarSystemId.PERSIAN)
        assertEquals(Triple(1403, 1, 1), Triple(d.year, d.month, d.day))
    }

    @Test
    fun persianLeapYearsAndMonthLengths() {
        assertTrue(CalendarConversions.isLeapYear(CalendarSystemId.PERSIAN, 1403))
        assertFalse(CalendarConversions.isLeapYear(CalendarSystemId.PERSIAN, 1404))
        assertEquals(31, CalendarConversions.lengthOfMonth(CalendarSystemId.PERSIAN, 1403, 1))
        assertEquals(30, CalendarConversions.lengthOfMonth(CalendarSystemId.PERSIAN, 1403, 12))
        assertEquals(29, CalendarConversions.lengthOfMonth(CalendarSystemId.PERSIAN, 1404, 12))
        assertEquals(366, CalendarConversions.lengthOfYear(CalendarSystemId.PERSIAN, 1403))
        assertFalse(CalendarConversions.isValid(CalendarSystemId.PERSIAN, 1404, 12, 30))
        assertTrue(CalendarConversions.isValid(CalendarSystemId.PERSIAN, 1403, 12, 30))
    }

    @Test
    fun hijriAnchors() {
        // Iranian official Hijri months (not Saudi Umalqura):
        // 1445-09-01 (Ramadan) = 2024-03-12 (29-day Ramadan);
        // 1446-01-01 = 2024-07-07; 1448-07-10 = 2026-12-20.
        assertEquals(gregEpoch(2024, 3, 12), CalendarConversions.toEpochDay(CalendarSystemId.HIJRI, 1445, 9, 1))
        assertEquals(gregEpoch(2024, 7, 7), CalendarConversions.toEpochDay(CalendarSystemId.HIJRI, 1446, 1, 1))
        assertEquals(gregEpoch(2026, 12, 20), CalendarConversions.toEpochDay(CalendarSystemId.HIJRI, 1448, 7, 10))
        assertEquals(29, CalendarConversions.lengthOfMonth(CalendarSystemId.HIJRI, 1445, 9))
        assertFalse(CalendarConversions.isValid(CalendarSystemId.HIJRI, 1445, 9, 30))
        assertFalse(CalendarConversions.isValid(CalendarSystemId.HIJRI, 1445, 9, 31))
        val d = CalendarConversions.fromEpochDay(gregEpoch(2024, 3, 12), CalendarSystemId.HIJRI)
        assertEquals(Triple(1445, 9, 1), Triple(d.year, d.month, d.day))
        val r = CalendarConversions.fromEpochDay(gregEpoch(2026, 12, 20), CalendarSystemId.HIJRI)
        assertEquals(Triple(1448, 7, 10), Triple(r.year, r.month, r.day))
    }

    @Test
    fun gregorianLeapHandling() {
        assertTrue(CalendarConversions.isValid(CalendarSystemId.GREGORIAN, 2024, 2, 29))
        assertFalse(CalendarConversions.isValid(CalendarSystemId.GREGORIAN, 2025, 2, 29))
    }

    @Test
    fun weekdayOffsetAndMonthGrid() {
        // 2024-03-20 was a Wednesday -> Saturday-first offset 4.
        assertEquals(4, CalendarConversions.saturdayFirstOffset(gregEpoch(2024, 3, 20)))
        val grid = monthGrid(CalendarSystemId.PERSIAN, 1403, 1)
        assertEquals(35, grid.size)
        assertEquals(null, grid[0].date)
        assertEquals(1, grid[4].date?.day)
        assertEquals(31, grid[34].date?.day)
        // Crossing into Farvardin 1404 (2025-03-21)
        val next = monthGrid(CalendarSystemId.PERSIAN, 1404, 1)
        val first = next.first { it.date != null }.date!!
        assertEquals(gregEpoch(2025, 3, 21), first.epochDay)
    }

    @Test
    fun roundTripAcrossSystemsAndYears() {
        val start = LocalDate.of(2019, 1, 1).toEpochDay()
        val end = LocalDate.of(2030, 12, 31).toEpochDay()
        var day = start
        while (day <= end) {
            for (system in CalendarSystemId.entries) {
                val d = CalendarConversions.fromEpochDay(day, system)
                assertEquals(day, CalendarConversions.toEpochDay(system, d.year, d.month, d.day))
            }
            day += 37
        }
    }

    @Test
    fun shiftMonthAcrossYearBoundary() {
        assertEquals(1404 to 1, shiftMonth(1403, 12, 1))
        assertEquals(1402 to 12, shiftMonth(1403, 1, -1))
        assertEquals(1405 to 6, shiftMonth(1403, 6, 24))
    }

    @Test
    fun faDigitsRendering() {
        assertEquals("۱۴۰۳", CalendarConversions.toFaDigits(1403))
        val label = CalendarConversions.formatFa(
            CalendarConversions.fromEpochDay(gregEpoch(2024, 3, 20), CalendarSystemId.PERSIAN)
        )
        assertEquals("۱ فروردین ۱۴۰۳", label)
    }
}
