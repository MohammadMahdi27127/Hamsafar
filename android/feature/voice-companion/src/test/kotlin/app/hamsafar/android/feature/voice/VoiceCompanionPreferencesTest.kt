package app.hamsafar.android.feature.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCompanionPreferencesTest {
    @Test
    fun normalizesAndAcceptsWakePhrase() {
        assertEquals("Computer Wake", VoiceCompanionPreferences.normalizeWakePhrase("  Computer   Wake  "))
    }

    @Test
    fun rejectsBlankOrOutOfRangeWakePhrase() {
        assertNull(VoiceCompanionPreferences.normalizeWakePhrase(" "))
        assertNull(VoiceCompanionPreferences.normalizeWakePhrase("a"))
        assertNull(VoiceCompanionPreferences.normalizeWakePhrase("x".repeat(41)))
    }
}
