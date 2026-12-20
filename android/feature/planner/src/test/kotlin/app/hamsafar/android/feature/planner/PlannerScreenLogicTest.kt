package app.hamsafar.android.feature.planner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime

class PlannerScreenLogicTest {

    private fun taskAt(iso: String, tz: String, status: TaskStatus = TaskStatus.PENDING) = PlannerTask(
        id = "t1", title = "t", status = status, timezone = tz,
        dueAtEpochMs = java.time.Instant.parse(iso).toEpochMilli(),
    )

    @Test
    fun isTaskForLocalDay_usesTaskTimezoneNotUtc() {
        // 2026-03-09T02:00Z is still 2026-03-08 in New York (DST spring-forward day).
        val task = taskAt("2026-03-09T02:00:00Z", "America/New_York")
        val now = ZonedDateTime.parse("2026-03-09T12:00:00-04:00[America/New_York]")
        assertTrue(isTaskForLocalDay(task, LocalDate.of(2026, 3, 8), now))
        assertFalse(isTaskForLocalDay(task, LocalDate.of(2026, 3, 9), now))
    }

    @Test
    fun isOverdue_pendingPastDue_only() {
        val now = ZonedDateTime.parse("2026-01-10T09:00:00+03:30[Asia/Tehran]")
        assertTrue(isOverdue(taskAt("2026-01-09T10:00:00Z", "Asia/Tehran"), now))
        assertFalse(isOverdue(taskAt("2026-01-12T10:00:00Z", "Asia/Tehran"), now))
        assertFalse(isOverdue(taskAt("2026-01-09T10:00:00Z", "Asia/Tehran", TaskStatus.COMPLETED), now))
    }

    @Test
    fun weekStartDate_respectsFirstDay() {
        val wed = LocalDate.of(2026, 1, 7) // Wednesday
        assertEquals(LocalDate.of(2026, 1, 5), weekStartDate(wed, DayOfWeek.MONDAY))
        assertEquals(LocalDate.of(2026, 1, 4), weekStartDate(wed, DayOfWeek.SUNDAY))
        assertEquals(LocalDate.of(2026, 1, 3), weekStartDate(wed, DayOfWeek.SATURDAY))
        // Already on first day stays put.
        assertEquals(LocalDate.of(2026, 1, 5), weekStartDate(LocalDate.of(2026, 1, 5), DayOfWeek.MONDAY))
    }
}
