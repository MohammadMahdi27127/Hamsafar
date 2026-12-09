package com.hamsafar.app.feature.calendar

import android.icu.util.Calendar
import android.icu.util.ULocale
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class PersianDateParts(val year: Int, val month: Int, val day: Int)
data class HijriDateParts(val year: Int, val month: Int, val day: Int)
data class CalendarCell(val date: LocalDate, val inDisplayedMonth: Boolean)
data class PersianMonth(val year: Int, val month: Int, val title: String, val cells: List<CalendarCell>)
data class CalendarHoliday(val title: String, val category: String = "مناسبت")

object CalendarEngine {
    private val persianLocale = ULocale("fa_IR@calendar=persian")
    private val hijriLocale = ULocale("ar_SA@calendar=islamic-umalqura")
    private val zone: ZoneId get() = ZoneId.systemDefault()

    val persianMonths = listOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )
    val hijriMonths = listOf(
        "محرم", "صفر", "ربیع‌الاول", "ربیع‌الثانی", "جمادی‌الاول", "جمادی‌الثانی",
        "رجب", "شعبان", "رمضان", "شوال", "ذیقعده", "ذیحجه"
    )
    val weekdays = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")
    val weekdayShort = listOf("ش", "ی", "د", "س", "چ", "پ", "ج")

    fun persianParts(date: LocalDate): PersianDateParts {
        val cal = calendar(date, persianLocale)
        return PersianDateParts(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
    }

    fun hijriParts(date: LocalDate): HijriDateParts {
        val cal = calendar(date, hijriLocale)
        return HijriDateParts(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
    }

    fun monthFor(anchor: LocalDate): PersianMonth {
        val cal = calendar(anchor, persianLocale)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.setFirstDayOfWeek(Calendar.SATURDAY)
        cal.setMinimalDaysInFirstWeek(1)
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val monthLength = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val firstDayOffset = (cal.get(Calendar.DAY_OF_WEEK) - Calendar.SATURDAY + 7) % 7
        cal.add(Calendar.DAY_OF_MONTH, -firstDayOffset)
        val cells = (0 until 42).map {
            val cellDate = Instant.ofEpochMilli(cal.timeInMillis).atZone(zone).toLocalDate()
            val inMonth = cal.get(Calendar.YEAR) == year && cal.get(Calendar.MONTH) + 1 == month
            cal.add(Calendar.DAY_OF_MONTH, 1)
            CalendarCell(cellDate, inMonth)
        }
        return PersianMonth(year, month, "${persianMonths[month - 1]} ${digits(year)}", cells)
    }

    fun addPersianMonths(anchor: LocalDate, amount: Int): LocalDate {
        val cal = calendar(anchor, persianLocale)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.add(Calendar.MONTH, amount)
        return Instant.ofEpochMilli(cal.timeInMillis).atZone(zone).toLocalDate()
    }

    fun fullDate(date: LocalDate): String {
        val p = persianParts(date)
        return "${digits(p.day)} ${persianMonths[p.month - 1]} ${digits(p.year)}"
    }

    fun dateTriplet(date: LocalDate): Triple<String, String, String> {
        val p = persianParts(date)
        val h = hijriParts(date)
        val g = date.format(DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US))
        val persian = "${digits(p.day)} ${persianMonths[p.month - 1]} ${digits(p.year)}"
        val hijri = "${digits(h.day)} ${hijriMonths[(h.month - 1).coerceIn(0, 11)]} ${digits(h.year)}"
        return Triple(persian, digits(g), hijri)
    }

    fun weekday(date: LocalDate): String = weekdays[(date.dayOfWeek.value + 1) % 7]

    fun holidays(date: LocalDate): List<CalendarHoliday> {
        val p = persianParts(date)
        val solar = when (p.month to p.day) {
            1 to 1 -> listOf(CalendarHoliday("نوروز", "تعطیل رسمی"))
            1 to 2 -> listOf(CalendarHoliday("تعطیلات نوروز", "تعطیل رسمی"))
            1 to 3 -> listOf(CalendarHoliday("تعطیلات نوروز", "تعطیل رسمی"))
            1 to 4 -> listOf(CalendarHoliday("تعطیلات نوروز", "تعطیل رسمی"))
            1 to 12 -> listOf(CalendarHoliday("روز جمهوری اسلامی ایران", "مناسبت ملی"))
            1 to 13 -> listOf(CalendarHoliday("روز طبیعت", "تعطیل رسمی"))
            3 to 14 -> listOf(CalendarHoliday("رحلت امام خمینی", "تعطیل رسمی"))
            3 to 15 -> listOf(CalendarHoliday("قیام ۱۵ خرداد", "تعطیل رسمی"))
            11 to 22 -> listOf(CalendarHoliday("پیروزی انقلاب اسلامی", "تعطیل رسمی"))
            12 to 29 -> listOf(CalendarHoliday("روز ملی شدن صنعت نفت", "تعطیل رسمی"))
            else -> emptyList()
        }
        val h = hijriParts(date)
        val lunar = when (h.month to h.day) {
            1 to 1 -> listOf(CalendarHoliday("آغاز سال هجری قمری", "مناسبت قمری"))
            1 to 10 -> listOf(CalendarHoliday("عاشورای حسینی", "تعطیل رسمی"))
            2 to 20 -> listOf(CalendarHoliday("اربعین حسینی", "تعطیل رسمی"))
            3 to 17 -> listOf(CalendarHoliday("میلاد پیامبر اکرم و امام جعفر صادق", "تعطیل رسمی"))
            7 to 13 -> listOf(CalendarHoliday("ولادت امام علی (ع)", "مناسبت قمری"))
            7 to 27 -> listOf(CalendarHoliday("مبعث پیامبر اکرم", "تعطیل رسمی"))
            8 to 15 -> listOf(CalendarHoliday("ولادت امام زمان (عج)", "تعطیل رسمی"))
            9 to 21 -> listOf(CalendarHoliday("شهادت امام علی (ع)", "تعطیل رسمی"))
            10 to 1 -> listOf(CalendarHoliday("عید سعید فطر", "تعطیل رسمی"))
            12 to 10 -> listOf(CalendarHoliday("عید سعید قربان", "تعطیل رسمی"))
            else -> emptyList()
        }
        return solar + lunar
    }

    fun digits(value: Int): String = digits(value.toString())

    fun digits(value: String): String = value.map { ch ->
        if (ch in '0'..'9') ('۰'.code + (ch.code - '0'.code)).toChar() else ch
    }.joinToString("")

    private fun calendar(date: LocalDate, locale: ULocale): Calendar =
        Calendar.getInstance(locale).apply {
            timeInMillis = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        }
}
