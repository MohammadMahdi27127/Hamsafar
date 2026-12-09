package com.hamsafar.app.engine.rules

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LocalPlannerParserTest {
    private val fixedNow = LocalDateTime.of(2026, 11, 27, 9, 0)

    @Test
    fun parsesPersianTomorrowAndTime() {
        val task = LocalPlannerParser.suggestTask("فردا ساعت ۱۰:۳۰ جلسه با تیم", fixedNow)
        assertNotNull(task)
        val parsed = requireNotNull(task)
        assertEquals("جلسه با تیم", parsed.title)
        assertNotNull(parsed.dueAtMillis)
        assertEquals(parsed.dueAtMillis!! - 10 * 60 * 1000L, parsed.reminderAtMillis)
    }

    @Test
    fun extractsTwoTasksFromOnePersianMessage() {
        val tasks = LocalPlannerParser.suggestTasks(
            "فردا ساعت ۱۰ جلسه با تیم دارم و ساعت ۱۲ باید گزارش را ارسال کنم",
            fixedNow
        )
        assertEquals(2, tasks.size)
        assertEquals("جلسه با تیم", tasks[0].title)
        assertEquals("گزارش را ارسال کنم", tasks[1].title)
    }

    @Test
    fun parsesArabicIndicDigitsAndTimeWithoutDateAsToday() {
        val task = LocalPlannerParser.suggestTask("ساعت ١٤:٣٠ تماس با پشتیبانی", fixedNow)
        assertNotNull(task?.dueAtMillis)
        val local = java.time.Instant.ofEpochMilli(task!!.dueAtMillis!!).atZone(ZoneId.systemDefault())
        assertEquals(27, local.dayOfMonth)
        assertEquals(14, local.hour)
        assertEquals(30, local.minute)
    }

    @Test
    fun keepsTaskWithoutScheduleAsUntimed() {
        val task = LocalPlannerParser.suggestTask("خرید نان", fixedNow)
        assertNotNull(task)
        assertEquals("خرید نان", task?.title)
        assertNull(task?.dueAtMillis)
    }

    @Test
    fun recognizesNextPersianWeekday() {
        val task = LocalPlannerParser.suggestTask("سه‌شنبه ساعت ۱۱ تماس با مشتری", fixedNow)
        assertNotNull(task?.dueAtMillis)
        val local = java.time.Instant.ofEpochMilli(task!!.dueAtMillis!!).atZone(ZoneId.systemDefault())
        assertEquals(2, local.dayOfWeek.value) // Tuesday in ISO day numbering
    }


    @Test
    fun parsesAfternoonAndHalfHour() {
        val task = LocalPlannerParser.suggestTask("فردا ساعت ۳ و نیم عصر تماس با علی", fixedNow)
        assertNotNull(task?.dueAtMillis)
        val local = java.time.Instant.ofEpochMilli(task!!.dueAtMillis!!).atZone(ZoneId.systemDefault())
        assertEquals(15, local.hour)
        assertEquals(30, local.minute)
    }

    @Test
    fun keepsReferenceNumbersInTaskTitles() {
        val task = LocalPlannerParser.suggestTask("فردا گزارش شماره ۱۲ را بررسی کن", fixedNow)
        assertNotNull(task)
        assertEquals("گزارش شماره 12 را بررسی کن", task?.title)
        assertNull(task?.dueAtMillis)
    }

    @Test
    fun ignoresBlankMessage() {
        assertEquals(0, LocalPlannerParser.suggestTasks("   ", fixedNow).size)
    }
}
