package app.hamsafar.android.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechEngineCoreTest {
    @Test fun persianNormalizationUnifiesKeyboardVariantsAndKeepsSeparatorsAndDigits() {
        assertEquals("می‌خواهم کافهٔ ۱۲ را ببینم", PersianTextNormalizer.normalize("مي‌خواهم كافهٔ ۱۲ را ببینم"))
        assertEquals("Chrome و دیوار", PersianTextNormalizer.normalize("Chrome  و   دیوار  "))
    }

    @Test fun audioLevelUsesRealSamplesAndDistinguishesSilence() {
        assertEquals(0f, SpeechAudioLevel.from(floatArrayOf(0f, 0f, 0f)), 0f)
        assertEquals(1f, SpeechAudioLevel.from(floatArrayOf(1f, -1f)), 0f)
        val quiet = SpeechAudioLevel.from(floatArrayOf(0.05f, -0.05f))
        val loud = SpeechAudioLevel.from(floatArrayOf(0.5f, -0.5f))
        assertTrue(quiet > 0f)
        assertTrue(loud > quiet)
    }

    @Test fun markdownSpeechRemovesCodeAndLinkMarkupButKeepsPersianText() {
        assertEquals("سلام دنیا", MarkdownSpeech.clean("**سلام** [دنیا](https://example.com)\n```kotlin\nprivate\n```"))
    }
}
