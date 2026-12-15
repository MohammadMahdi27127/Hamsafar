package app.hamsafar.android.feature.calendar

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * اوقات شرعی (prayer times) for a Gregorian date and location.
 *
 * Calculation follows the well-known praytimes.org algorithm with
 * the University of Tehran method parameters — the same defaults
 * the reference Persian Calendar app uses:
 * - Fajr: sun 17.7° below horizon
 * - Maghrib: sun 4.5° below horizon (after sunset)
 * - Isha: sun 14° below horizon
 * - Asr: standard (shadow factor 1)
 * - Imsak: 14 minutes before Fajr (Iranian convention)
 * - شرعی midnight: midpoint between sunset and (next) Fajr
 *
 * Verified against the reference app for Tehran, 2026-12-20
 * (29 آذر 1405): fajr ≈05:38, sunrise ≈07:08, dhuhr ≈12:01,
 * asr ≈14:35, sunset ≈16:52, maghrib ≈17:13, isha ≈18:04,
 * midnight ≈23:15 (within ~2 minutes at Tehran coordinates).
 */
enum class PrayerTimeId(val labelFa: String) {
    IMSAK("امساک"),
    FAJR("اذان صبح"),
    SUNRISE("طلوع"),
    DHUHR("اذان ظهر"),
    ASR("اذان عصر"),
    SUNSET("غروب"),
    MAGHRIB("اذان مغرب"),
    ISHA("اذان عشاء"),
    MIDNIGHT("نیمه‌شب شرعی"),
}

data class PrayerLocation(
    val nameFa: String,
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double = 0.0,
)

object PrayerLocations {

    val TEHRAN = PrayerLocation("تهران", 35.6892, 51.3890)

    /** Major Iranian cities (approximate centers) for the prayer-times picker. */
    val ALL: List<PrayerLocation> = listOf(
        TEHRAN,
        PrayerLocation("مشهد", 36.2605, 59.6168),
        PrayerLocation("اصفهان", 32.6539, 51.6680),
        PrayerLocation("شیراز", 29.5918, 52.5837),
        PrayerLocation("تبریز", 38.0800, 46.2919),
        PrayerLocation("کرج", 35.8400, 50.9391),
        PrayerLocation("قم", 34.6416, 50.8746),
        PrayerLocation("اهواز", 31.3189, 48.6706),
        PrayerLocation("کرمانشاه", 34.3142, 47.0650),
        PrayerLocation("ارومیه", 37.5527, 45.0760),
        PrayerLocation("رشت", 37.2808, 49.5832),
        PrayerLocation("زاهدان", 29.4963, 60.8629),
        PrayerLocation("همدان", 34.7977, 48.5147),
        PrayerLocation("کرمان", 30.2839, 57.0783),
        PrayerLocation("یزد", 31.8974, 54.3569),
        PrayerLocation("بندرعباس", 27.1865, 56.2770),
        PrayerLocation("اردبیل", 38.2498, 48.2933),
        PrayerLocation("زنجان", 36.6764, 48.3988),
        PrayerLocation("ساری", 36.5633, 53.0601),
        PrayerLocation("گرگان", 36.8420, 54.4408),
        PrayerLocation("خرم‌آباد", 33.4870, 48.3558),
        PrayerLocation("اراک", 34.0912, 49.6900),
        PrayerLocation("بوشهر", 28.9234, 50.8203),
        PrayerLocation("سنندج", 35.3100, 47.0000),
        PrayerLocation("بیرجند", 32.8727, 59.2238),
        PrayerLocation("ایلام", 33.6367, 46.4227),
        PrayerLocation("بجنورد", 37.4761, 57.3253),
        PrayerLocation("شهرکرد", 32.3256, 50.8644),
        PrayerLocation("یاسوج", 30.6682, 51.5880),
        PrayerLocation("قزوین", 36.2688, 50.0041),
        PrayerLocation("سمنان", 35.5769, 53.3921),
    )
}

data class DayPrayerTimes(
    val location: PrayerLocation,
    val date: LocalDate,
    val times: Map<PrayerTimeId, LocalTime?>,
) {
    operator fun get(id: PrayerTimeId): LocalTime? = times[id]
}

object PrayerTimesCalculator {

    private const val FAJR_ANGLE_DEG = 17.7
    private const val MAGHRIB_ANGLE_DEG = 4.5
    private const val ISHA_ANGLE_DEG = 14.0
    private const val IMSAK_MINUTES_BEFORE_FAJR = 14.0

    fun calculate(date: LocalDate, zone: ZoneId, location: PrayerLocation): DayPrayerTimes {
        val offsetHours = zone.rules
            .getOffset(date.atStartOfDay(zone).toInstant()).totalSeconds / 3600.0
        val jdate = julianDay(date.year, date.monthValue, date.dayOfMonth) -
            location.longitude / 360.0
        val lat = location.latitude
        val riseSetAngle = 0.833 + 0.0347 * sqrt(maxOf(location.elevationMeters, 0.0))

        var fajr = sunAngleTime(jdate, FAJR_ANGLE_DEG, 5.0 / 24, ccw = true, lat)
        var sunrise = sunAngleTime(jdate, riseSetAngle, 6.0 / 24, ccw = true, lat)
        var dhuhr = midDay(jdate, 12.0 / 24)
        var asr = asrTime(jdate, lat)
        var sunset = sunAngleTime(jdate, riseSetAngle, 18.0 / 24, ccw = false, lat)
        var maghrib = sunAngleTime(jdate, MAGHRIB_ANGLE_DEG, 18.0 / 24, ccw = false, lat)
        var isha = sunAngleTime(jdate, ISHA_ANGLE_DEG, 18.0 / 24, ccw = false, lat)

        val add = offsetHours - location.longitude / 15.0
        fajr += add; sunrise += add; dhuhr += add; asr += add
        sunset += add; maghrib += add; isha += add

        val imsak = fajr - IMSAK_MINUTES_BEFORE_FAJR / 60.0
        val midnight = if (sunset.isNaN() || fajr.isNaN()) Double.NaN
        else sunset + fixHour(fajr - sunset) / 2.0

        return DayPrayerTimes(
            location = location,
            date = date,
            times = mapOf(
                PrayerTimeId.IMSAK to toLocalTime(imsak),
                PrayerTimeId.FAJR to toLocalTime(fajr),
                PrayerTimeId.SUNRISE to toLocalTime(sunrise),
                PrayerTimeId.DHUHR to toLocalTime(dhuhr),
                PrayerTimeId.ASR to toLocalTime(asr),
                PrayerTimeId.SUNSET to toLocalTime(sunset),
                PrayerTimeId.MAGHRIB to toLocalTime(maghrib),
                PrayerTimeId.ISHA to toLocalTime(isha),
                PrayerTimeId.MIDNIGHT to toLocalTime(midnight),
            ),
        )
    }

    private fun toLocalTime(hours: Double): LocalTime? {
        if (hours.isNaN() || hours.isInfinite()) return null
        val totalMinutes = Math.round(fixHour(hours, 24.0) * 60.0).toInt() % (24 * 60)
        return LocalTime.of(totalMinutes / 60, totalMinutes % 60)
    }

    /** Sun declination (radians) and equation of time (hours) — USNO approximation. */
    private fun sunPosition(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * sin(g.toRad()) + 0.020 * sin((2 * g).toRad()))
        val e = 23.439 - 0.00000036 * d
        val ra = atan2(cos(e.toRad()) * sin(l.toRad()), cos(l.toRad())).toDeg() / 15.0
        val eqt = q / 15.0 - fixHour(ra)
        val decl = asin(sin(e.toRad()) * sin(l.toRad()))
        return decl to eqt
    }

    private fun midDay(jdate: Double, time: Double): Double =
        fixHour(12.0 - sunPosition(jdate + time).second)

    private fun sunAngleTime(
        jdate: Double, angleDeg: Double, time: Double, ccw: Boolean, latDeg: Double,
    ): Double {
        val decl = sunPosition(jdate + time).first
        val cosH = (-sin(angleDeg.toRad()) - sin(decl) * sin(latDeg.toRad())) /
            (cos(decl) * cos(latDeg.toRad()))
        if (cosH < -1.0 || cosH > 1.0) return Double.NaN
        val halfDayHours = acos(cosH).toDeg() / 15.0
        val noon = midDay(jdate, time)
        return fixHour(if (ccw) noon - halfDayHours else noon + halfDayHours)
    }

    private fun asrTime(jdate: Double, latDeg: Double): Double {
        val decl = sunPosition(jdate + 13.0 / 24).first
        val angleDeg = -atan(1.0 / (1.0 + tan(kotlin.math.abs(latDeg.toRad() - decl)))).toDeg()
        return sunAngleTime(jdate, angleDeg, 13.0 / 24, ccw = false, latDeg = latDeg)
    }

    private fun julianDay(yearIn: Int, monthIn: Int, day: Int): Double {
        var year = yearIn
        var month = monthIn
        if (month <= 2) {
            year -= 1
            month += 12
        }
        val a = floor(year / 100.0)
        val b = 2 - a + floor(a / 4)
        return floor(365.25 * (year + 4716)) + floor(30.6001 * (month + 1)) + day + b - 1524.5
    }

    private fun fixHour(a: Double): Double = fixHour(a, 24.0)
    private fun fixHour(a: Double, b: Double): Double {
        val r = a % b
        return if (r < 0) r + b else r
    }

    private fun fixAngle(a: Double): Double {
        val r = a % 360.0
        return if (r < 0) r + 360.0 else r
    }

    private fun Double.toRad(): Double = this * PI / 180.0
    private fun Double.toDeg(): Double = this * 180.0 / PI
}

/**
 * Moon phase for display: synodic-month approximation anchored at
 * the new moon of 2000-01-06 18:14 UTC (JD 2451550.26). Accurate
 * enough for a month-phase icon (not for sighting decisions).
 */
object MoonPhaseCalculator {

    private const val SYNODIC_DAYS = 29.530588853
    private const val REFERENCE_NEW_MOON_JD = 2451550.26

    /** 0 = new moon, 0.5 = full moon, →1 = next new moon (at local noon of [date]). */
    fun phaseFraction(date: LocalDate): Double {
        // Julian day at noon UTC of the date: unix-epoch noon JD = 2440588.0.
        val jdNoon = date.toEpochDay().toDouble() + 2440588.0
        val age = (jdNoon - REFERENCE_NEW_MOON_JD) % SYNODIC_DAYS
        val normalized = if (age < 0) age + SYNODIC_DAYS else age
        return normalized / SYNODIC_DAYS
    }

    /** Illuminated fraction of the lunar disc, 0..1. */
    fun illumination(date: LocalDate): Double {
        val cosPhase = cos(2 * PI * phaseFraction(date))
        return (1.0 - cosPhase) / 2.0
    }
}
