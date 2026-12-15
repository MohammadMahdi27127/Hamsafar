package app.hamsafar.android.feature.calendar

/**
 * Iranian official Hijri (Qamari) calendar conversion.
 *
 * The Hijri months adopted in Iran are not the Saudi Umalqura months:
 * they follow the official Iranian calendar computed by the Calendar
 * Center of the University of Tehran, which regularly differs by one
 * day from Umalqura. Month lengths per Hijri year are factual data
 * (30/29-day sequence per year, consolidated from the official
 * calendar tables maintained by the qamari project from University
 * of Tehran data). Supported range: Hijri years 1264..1449
 * (Gregorian ~1847..2031). Outside that range callers fall back to
 * Time4J Umalqura.
 *
 * Bit packing: for each year an 12-bit value, bit 11 = month 1 …
 * bit 0 = month 12; 1 means a 30-day month, 0 means 29 days.
 * Anchor check: 1448-07-10 = 2026-12-20 (29 آذر 1405), matching the
 * official Iranian calendar and the Persian Calendar reference app.
 */
object IranianHijriCalendar {

    const val FIRST_YEAR = 1264
    const val LAST_YEAR = 1449

    /** Julian Day Number of 1 Muharram [FIRST_YEAR]. */
    private const val START_JDN = 2_396_005L

    /** Julian Day Number of the Unix epoch (1970-01-01). */
    private const val UNIX_EPOCH_JDN = 2_440_588L

    private val MONTH_BITS = intArrayOf(
        0b101010010111, 0b101010101010, 0b101011010101, 0b010110010100, 0b101110101010, 0b010110110101, 0b010010110110, 0b101001010111, 0b010100101011, 0b011010100011,
        0b011011010001, 0b101011101001, 0b010101101010, 0b101001101101, 0b010100101101, 0b110010010101, 0b111001001010, 0b111010100101, 0b011010110100, 0b100110111010,
        0b010100111011, 0b001001011011, 0b010100101011, 0b101001010101, 0b101010101010, 0b101101011001, 0b010101110100, 0b100101111010, 0b010010111010, 0b101001011010,
        0b110100110100, 0b111010110001, 0b011011011000, 0b101011101100, 0b010101011100, 0b101001101110, 0b010100110110, 0b101010100110, 0b101101010010, 0b101110101001,
        0b001110110100, 0b100111011010, 0b010101011010, 0b101010101010, 0b110101001010, 0b111010100101, 0b011101010010, 0b101101101001, 0b010110110100, 0b101010101101,
        0b011001010110, 0b110100100110, 0b111010010010, 0b111101001001, 0b011101010100, 0b101101011010, 0b100110011011, 0b010010011011, 0b100101001011, 0b101100100101,
        0b110101010010, 0b110101101010, 0b010101101101, 0b001010110110, 0b101000110111, 0b010010011011, 0b011001001101, 0b011010101010, 0b101101010101, 0b001101011100,
        0b100101101110, 0b010010101111, 0b001001010111, 0b001100101011, 0b010110010101, 0b001110101010, 0b010111011001, 0b001011011010, 0b100101011101, 0b001010101011,
        0b010101010101, 0b011011001001, 0b011011100100, 0b101101101010, 0b010110110101, 0b001010110110, 0b100110010110, 0b110101001010, 0b110111000101, 0b011101010010,
        0b011110100101, 0b001101101010, 0b100110101101, 0b010101001101, 0b101010010101, 0b110101001001, 0b110110100101, 0b010110110010, 0b101011010101, 0b010101010110,
        0b101001010111, 0b010100101011, 0b011010010101, 0b101101001010, 0b101101100101, 0b010101101011, 0b001010101101, 0b010101001110, 0b110010010111, 0b010101001011,
        0b011010100101, 0b011011010010, 0b101011011001, 0b010011011101, 0b001001010111, 0b100100101101, 0b101010010101, 0b101010101010, 0b101101101001, 0b001101110100,
        0b100101110110, 0b010010110111, 0b001001010111, 0b010101001011, 0b011010100101, 0b011011010010, 0b101011101010, 0b010011101101, 0b001001101101, 0b100100110101,
        0b110100100101, 0b110101010001, 0b101110101001, 0b010111010100, 0b101010110101, 0b010100110110, 0b101010010111, 0b011001001010, 0b111010100101, 0b011101010010,
        0b101110101001, 0b010110110101, 0b001010110101, 0b101001010110, 0b110100100110, 0b111001010011, 0b011010101001, 0b110101010100, 0b110101010110, 0b101001010111,
        0b010010100111, 0b110001000111, 0b110100100110, 0b111001010100, 0b110110100110, 0b010101100111, 0b001010110110, 0b100100110111, 0b010010010111, 0b011001010101,
        0b101010101010, 0b101101100101, 0b001011101100, 0b100101110101, 0b010001101110, 0b101000110110, 0b110010100110, 0b110101010010, 0b110111010010, 0b010111010101,
        0b001011011010, 0b010101011101, 0b010010101011, 0b011010010011, 0b011101001001, 0b011110100100, 0b101110110010, 0b010110110101, 0b001010110110, 0b011001011010,
        0b110100101010, 0b111010010100, 0b111011010001, 0b011011101000, 0b101011101010, 0b100101011100,
    )

    private val monthStartOffsets: IntArray = IntArray(MONTH_BITS.size * 12).also { offsets ->
        var acc = 0
        for (index in MONTH_BITS.indices) {
            for (month in 0 until 12) {
                offsets[index * 12 + month] = acc
                acc += if (MONTH_BITS[index] shr (11 - month) and 1 == 1) 30 else 29
            }
        }
    }

    private val totalDays: Int = monthStartOffsets.last() +
        lengthOfMonthUnchecked(LAST_YEAR, 12)

    /** First supported epoch day (1 Muharram [FIRST_YEAR], java epoch-day scale). */
    val firstEpochDay: Long = START_JDN - UNIX_EPOCH_JDN

    /** Epoch day just after the last supported day. */
    val lastEpochDayExclusive: Long = firstEpochDay + totalDays

    fun isSupportedYear(year: Int): Boolean = year in FIRST_YEAR..LAST_YEAR

    fun isSupportedEpochDay(epochDay: Long): Boolean =
        epochDay in firstEpochDay until lastEpochDayExclusive

    private fun lengthOfMonthUnchecked(year: Int, month: Int): Int {
        val bits = MONTH_BITS[year - FIRST_YEAR]
        return if (bits shr (11 - (month - 1)) and 1 == 1) 30 else 29
    }

    fun lengthOfMonth(year: Int, month: Int): Int {
        require(isSupportedYear(year) && month in 1..12) {
            "Unsupported Hijri year/month: $year/$month"
        }
        return lengthOfMonthUnchecked(year, month)
    }

    fun lengthOfYear(year: Int): Int {
        require(isSupportedYear(year)) { "Unsupported Hijri year: $year" }
        var sum = 0
        repeat(12) { sum += lengthOfMonthUnchecked(year, it + 1) }
        return sum
    }

    fun isValid(year: Int, month: Int, day: Int): Boolean =
        isSupportedYear(year) && month in 1..12 &&
            day in 1..lengthOfMonthUnchecked(year, month)

    /** Epoch day (java.time scale) for a supported, valid Hijri date. */
    fun toEpochDay(year: Int, month: Int, day: Int): Long {
        require(isValid(year, month, day)) { "Invalid Iranian Hijri date: $year-$month-$day" }
        val index = (year - FIRST_YEAR) * 12 + (month - 1)
        return firstEpochDay + monthStartOffsets[index] + (day - 1)
    }

    /** Triple(year, month, day) for a supported epoch day, or null if out of range. */
    fun fromEpochDay(epochDay: Long): Triple<Int, Int, Int>? {
        if (!isSupportedEpochDay(epochDay)) return null
        val days = (epochDay - firstEpochDay).toInt()
        var lo = 0
        var hi = monthStartOffsets.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (monthStartOffsets[mid] <= days) lo = mid else hi = mid - 1
        }
        val yearIndex = lo / 12
        return Triple(
            FIRST_YEAR + yearIndex,
            lo % 12 + 1,
            days - monthStartOffsets[lo] + 1,
        )
    }
}
