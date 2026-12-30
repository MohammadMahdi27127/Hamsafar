package app.hamsafar.android.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePhraseMatcherTest {
    @Test fun normalizesPersianKeyboardVariantsAndDigits() {
        assertTrue(WakePhraseMatcher.matches("سلام هم‌سفر", "همسفر"))
        assertTrue(WakePhraseMatcher.matches("سلام هم‌سفر", "هم‌سفر"))
        assertEquals("کافهی12", WakePhraseMatcher.normalize("كافه ي ۱۲"))
    }

    @Test fun rejectsShortOrUnrelatedPhrases() {
        assertFalse(WakePhraseMatcher.matches("سلام", "هم"))
        assertFalse(WakePhraseMatcher.matches("سلام دوست من", "هم‌سفر"))
    }

    @Test fun toleratesSmallRecognitionSlipOnlyForLongPhrase() {
        assertTrue(WakePhraseMatcher.matches("همسفر", "هم‌سفر"))
        assertTrue(WakePhraseMatcher.matches("همسفرر", "هم‌سفر"))
        assertFalse(WakePhraseMatcher.matches("من", "هم"))
    }
}
