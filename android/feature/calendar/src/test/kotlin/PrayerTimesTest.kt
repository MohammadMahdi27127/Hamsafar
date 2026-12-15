package app.hamsafar.android.feature.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PrayerTimesTest {

    private fun minutes(t: java.time.LocalTime?) = t!!.hour * 60 + t.minute

    @Test
    fun tehranPrayerTimesMatchReferenceApp() {
        val day = PrayerTimesCalculator.calculate(
            LocalDate.of(2026, 12, 20),
            java.time.ZoneId.of("Asia/Tehran"),
            PrayerLocations.TEHRAN
        )
        // Reference (Persian Calendar app, Tehran, 29 Azar 1405):
        // imsak 5:24, fajr 5:38, sunrise 7:08, dhuhr 12:01, asr 14:35,
        // sunset 16:52, maghrib 17:13, isha 18:04, midnight 23:15
        val expected = mapOf(
            PrayerTimeId.FAJR to 5 * 60 + 38,
            PrayerTimeId.SUNRISE to 7 * 60 + 8,
            PrayerTimeId.DHUHR to 12 * 60 + 1,
            PrayerTimeId.ASR to 14 * 60 + 35,
            PrayerTimeId.SUNSET to 16 * 60 + 52,
            PrayerTimeId.MAGHRIB to 17 * 60 + 13,
            PrayerTimeId.ISHA to 18 * 60 + 4
        )
        for ((id, exp) in expected) {
            val actual = minutes(day[id])
            assertTrue("$id expected ~$exp got $actual", kotlin.math.abs(actual - exp) <= 4)
        }
        // Imsak is 14 minutes before fajr in the official Iranian convention.
        assertEquals(minutes(day[PrayerTimeId.FAJR]) - 14, minutes(day[PrayerTimeId.IMSAK]))
        // Chronological order.
        val order = listOf(
            PrayerTimeId.IMSAK, PrayerTimeId.FAJR, PrayerTimeId.SUNRISE, PrayerTimeId.DHUHR,
            PrayerTimeId.ASR, PrayerTimeId.SUNSET, PrayerTimeId.MAGHRIB, PrayerTimeId.ISHA
        )
        val times = order.map { minutes(day[it]) }
        assertEquals(times.sorted(), times)
    }

    @Test
    fun moonPhaseAtKnownNewMoon() {
        // 2000-01-06 ~14:14 UTC was a new moon (phase fraction ~0).
        val phase = MoonPhaseCalculator.phaseFraction(LocalDate.of(2000, 1, 6))
        assertTrue("phase=$phase", phase < 0.03 || phase > 0.97)
        val illum = MoonPhaseCalculator.illumination(LocalDate.of(2000, 1, 6))
        assertTrue("illumination=$illum", illum < 0.02)
        // ~7.4 days later: first quarter, ~50% illuminated.
        val fq = MoonPhaseCalculator.illumination(LocalDate.of(2000, 1, 14))
        assertTrue("fq=$fq", fq in 0.3..0.7)
    }

    @Test
    fun cityListDefaultsToTehran() {
        assertEquals("تهران", PrayerLocations.TEHRAN.nameFa)
        assertTrue(PrayerLocations.ALL.size >= 30)
        assertTrue(PrayerLocations.ALL.all { it.latitude in 24.0..40.0 && it.longitude in 44.0..64.0 })
    }
}
