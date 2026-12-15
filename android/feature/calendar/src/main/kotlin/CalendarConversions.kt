package app.hamsafar.android.feature.calendar

/**
 * Three-system calendar conversion engine (Smart Calendar Phase 1).
 *
 * Canonical instants/dates are NEVER stored in a display system: timed
 * events keep epoch-ms and all-day events keep an epoch day. This
 * object only converts between systems for presentation, month
 * navigation and catalog generation. Conversions delegate to Time4J
 * (PersianCalendar) and java.time (Gregorian) — no hand-written
 * conversion approximations. Hijri uses the Iranian official
 * calendar table ([IranianHijriCalendar]) inside its supported
 * range, because Iranian Hijri months differ from Saudi Umalqura
 * by up to a day (e.g. 1448-07-10 = 2026-12-20). The bridge between
 * systems is the shared epoch day (days since 1970-01-01), verified
 * against known anchors (1403-01-01 = 2024-03-20).
 *
 * Switching the display system only changes rendering; stored events
 * are untouched.
 */

import net.time4j.calendar.HijriCalendar
import net.time4j.calendar.PersianCalendar
import net.time4j.engine.CalendarSystem
import java.time.LocalDate
import java.time.ZoneId

enum class CalendarSystemId(val wire: String, val displayNameFa: String) {
    PERSIAN("persian", "خورشیدی"),
    HIJRI("hijri", "قمری"),
    GREGORIAN("gregorian", "میلادی");

    companion object {
        fun fromWire(wire: String?): CalendarSystemId =
            entries.firstOrNull { it.wire == wire } ?: PERSIAN
    }
}

/** A date in one calendar system, anchored to a canonical epoch day. */
data class CalendarDate(
    val system: CalendarSystemId,
    val year: Int,
    val month: Int,
    val day: Int,
    /** Days since 1970-01-01 (java.time epoch day == Time4J epoch days). */
    val epochDay: Long,
)

object CalendarConversions {

    /**
     * Time4J's internal epoch is 1972-01-01 (verified empirically:
     * PlainDate(1970-01-01).daysSinceEpochUTC == -730), while
     * java.time epoch days count from 1970-01-01. All Time4J calls
     * below bridge through this constant — never mix the two epochs.
     */
    private const val TIME4J_EPOCH_OFFSET = 730L // java epoch day of 1972-01-01

    // Must run before the Time4J properties below initialize: time4j-base
    // <clinit> instantiates the loader named by this system property and
    // its standard loader hard-fails on Android. Literal strings only —
    // touching ResourceLoader constants here would trigger <clinit> early.
    init {
        if (System.getProperty("net.time4j.base.ResourceLoader") == null) {
            System.setProperty(
                "net.time4j.base.ResourceLoader",
                "app.hamsafar.android.feature.calendar.AndroidTime4JResourceLoader",
            )
        }
    }

    private val persianSystem: CalendarSystem<PersianCalendar> =
        PersianCalendar.axis().getCalendarSystem()
    private val hijriSystem: CalendarSystem<HijriCalendar> =
        HijriCalendar.family().getCalendarSystem(HijriCalendar.VARIANT_UMALQURA)

    fun fromEpochDay(epochDay: Long, system: CalendarSystemId): CalendarDate = when (system) {
        CalendarSystemId.GREGORIAN -> {
            val d = LocalDate.ofEpochDay(epochDay)
            CalendarDate(system, d.year, d.monthValue, d.dayOfMonth, epochDay)
        }
        CalendarSystemId.PERSIAN -> {
            val p = persianSystem.transform(epochDay - TIME4J_EPOCH_OFFSET)
            CalendarDate(system, p.year, p.month.value, p.dayOfMonth, epochDay)
        }
        CalendarSystemId.HIJRI -> {
            // Iranian official Hijri months differ from Saudi Umalqura by
            // up to a day; use the Iranian table inside its supported
            // range (1264..1449 AH) and Umalqura only as a far-range fallback.
            val ir = IranianHijriCalendar.fromEpochDay(epochDay)
            if (ir != null) {
                CalendarDate(system, ir.first, ir.second, ir.third, epochDay)
            } else {
                val h = hijriSystem.transform(epochDay - TIME4J_EPOCH_OFFSET)
                CalendarDate(system, h.year, h.month.value, h.dayOfMonth, epochDay)
            }
        }
    }

    /** Gregorian epoch day for a system date; throws on invalid dates. */
    fun toEpochDay(system: CalendarSystemId, year: Int, month: Int, day: Int): Long = when (system) {
        CalendarSystemId.GREGORIAN -> LocalDate.of(year, month, day).toEpochDay()
        CalendarSystemId.PERSIAN -> {
            require(PersianCalendar.isValid(year, month, day)) {
                "Invalid Persian date: $year-$month-$day"
            }
            PersianCalendar.of(year, month, day).daysSinceEpochUTC + TIME4J_EPOCH_OFFSET
        }
        CalendarSystemId.HIJRI -> {
            if (IranianHijriCalendar.isSupportedYear(year)) {
                require(IranianHijriCalendar.isValid(year, month, day)) {
                    "Invalid Hijri date: $year-$month-$day"
                }
                IranianHijriCalendar.toEpochDay(year, month, day)
            } else {
                require(HijriCalendar.isValid(HijriCalendar.VARIANT_UMALQURA, year, month, day)) {
                    "Invalid Hijri date: $year-$month-$day"
                }
                HijriCalendar.ofUmalqura(year, month, day).daysSinceEpochUTC + TIME4J_EPOCH_OFFSET
            }
        }
    }

    fun isValid(system: CalendarSystemId, year: Int, month: Int, day: Int): Boolean = when (system) {
        CalendarSystemId.GREGORIAN -> runCatching { LocalDate.of(year, month, day) }.isSuccess
        CalendarSystemId.PERSIAN -> PersianCalendar.isValid(year, month, day)
        CalendarSystemId.HIJRI -> if (IranianHijriCalendar.isSupportedYear(year)) {
            IranianHijriCalendar.isValid(year, month, day)
        } else {
            HijriCalendar.isValid(HijriCalendar.VARIANT_UMALQURA, year, month, day)
        }
    }

    fun lengthOfMonth(system: CalendarSystemId, year: Int, month: Int): Int = when (system) {
        CalendarSystemId.GREGORIAN -> LocalDate.of(year, month, 1).lengthOfMonth()
        CalendarSystemId.PERSIAN -> PersianCalendar.of(year, month, 1).lengthOfMonth()
        CalendarSystemId.HIJRI -> if (IranianHijriCalendar.isSupportedYear(year)) {
            IranianHijriCalendar.lengthOfMonth(year, month)
        } else {
            HijriCalendar.ofUmalqura(year, month, 1).lengthOfMonth()
        }
    }

    fun lengthOfYear(system: CalendarSystemId, year: Int): Int = when (system) {
        CalendarSystemId.GREGORIAN -> LocalDate.of(year, 1, 1).lengthOfYear()
        CalendarSystemId.PERSIAN -> PersianCalendar.of(year, 1, 1).lengthOfYear()
        CalendarSystemId.HIJRI -> if (IranianHijriCalendar.isSupportedYear(year)) {
            IranianHijriCalendar.lengthOfYear(year)
        } else {
            HijriCalendar.ofUmalqura(year, 1, 1).lengthOfYear()
        }
    }

    fun isLeapYear(system: CalendarSystemId, year: Int): Boolean = when (system) {
        CalendarSystemId.GREGORIAN -> LocalDate.of(year, 1, 1).isLeapYear
        CalendarSystemId.PERSIAN -> PersianCalendar.of(year, 1, 1).isLeapYear
        CalendarSystemId.HIJRI -> lengthOfYear(system, year) > 354
    }

    fun today(system: CalendarSystemId, zone: ZoneId = ZoneId.systemDefault()): CalendarDate =
        fromEpochDay(LocalDate.now(zone).toEpochDay(), system)

    /** Epoch day of the first day of the given system month. */
    fun firstEpochDayOfMonth(system: CalendarSystemId, year: Int, month: Int): Long =
        toEpochDay(system, year, month, 1)

    fun monthNamesFa(system: CalendarSystemId): List<String> = when (system) {
        CalendarSystemId.PERSIAN -> listOf(
            "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
            "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند",
        )
        CalendarSystemId.HIJRI -> listOf(
            "محرم", "صفر", "ربیع‌الاول", "ربیع‌الثانی", "جمادی‌الاول", "جمادی‌الثانی",
            "رجب", "شعبان", "رمضان", "شوال", "ذی‌القعده", "ذی‌الحجه",
        )
        CalendarSystemId.GREGORIAN -> listOf(
            "ژانویه", "فوریه", "مارس", "آوریل", "مه", "ژوئن",
            "ژوئیه", "اوت", "سپتامبر", "اکتبر", "نوامبر", "دسامبر",
        )
    }

    fun monthNameFa(system: CalendarSystemId, month: Int): String =
        monthNamesFa(system).getOrElse(month - 1) { month.toString() }

    /**
     * Saturday-first week offset (0=Saturday … 6=Friday) of an epoch
     * day — the Iranian week layout used by all three display systems.
     */
    fun saturdayFirstOffset(epochDay: Long): Int {
        // java.time: MONDAY=1..SUNDAY=7 for epoch day 0 (Thursday=4).
        val isoDayOfWeek = LocalDate.ofEpochDay(epochDay).dayOfWeek.value
        // Map ISO Mon=1..Sun=7 to Sat=0,Sun=1,Mon=2..Fri=6.
        return when (isoDayOfWeek) {
            6 -> 0 // Saturday
            7 -> 1 // Sunday
            else -> isoDayOfWeek + 1 // Mon..Fri -> 2..6
        }
    }

    /** Full Persian-digit rendering, e.g. 1403 -> «۱۴۰۳». */
    fun toFaDigits(value: Number): String {
        val digits = "۰۱۲۳۴۵۶۷۸۹"
        return value.toString().map { c -> if (c in '0'..'9') digits[c - '0'] else c }.joinToString("")
    }

    /** «۱۴۰۳ فروردین ۱»-style label for a system date. */
    fun formatFa(date: CalendarDate): String =
        "${toFaDigits(date.day)} ${monthNameFa(date.system, date.month)} ${toFaDigits(date.year)}"
}

/** A month grid cell: a concrete day or leading blank (null date). */
data class MonthGridCell(val date: CalendarDate?)

/**
 * Builds the Saturday-first month grid for [system]/[year]/[month]:
 * leading blanks for the weekday offset, then every day of the month.
 * Trailing blanks are NOT padded here; the UI right-aligns rows.
 */
fun monthGrid(system: CalendarSystemId, year: Int, month: Int): List<MonthGridCell> {
    val first = CalendarConversions.firstEpochDayOfMonth(system, year, month)
    val offset = CalendarConversions.saturdayFirstOffset(first)
    val length = CalendarConversions.lengthOfMonth(system, year, month)
    val cells = ArrayList<MonthGridCell>(offset + length)
    repeat(offset) { cells.add(MonthGridCell(null)) }
    for (i in 0 until length) {
        cells.add(MonthGridCell(CalendarConversions.fromEpochDay(first + i, system)))
    }
    return cells
}

/** Moves a (year, month) pair by [deltaMonths] within [system] years. */
fun shiftMonth(year: Int, month: Int, deltaMonths: Int): Pair<Int, Int> {
    val total = year * 12 + (month - 1) + deltaMonths
    val newYear = Math.floorDiv(total, 12)
    val newMonth = Math.floorMod(total, 12) + 1
    return newYear to newMonth
}
