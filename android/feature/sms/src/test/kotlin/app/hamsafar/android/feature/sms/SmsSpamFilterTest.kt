package app.hamsafar.android.feature.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Receiver-side pre-filter: cheap, deterministic, offline. Verifies that only
 * high-confidence spam is excluded before WorkManager, that legitimate
 * promotional messages are NOT discarded, and that uncertain messages are kept
 * (conservatively handled downstream) rather than silently dropped.
 */
class SmsSpamFilterTest {

    @Test
    fun highConfidenceSpamIsExcludedForEnglishAndPersian() {
        assertEquals(
            SmsSpamFilter.Decision.HighConfidenceSpam,
            SmsSpamFilter.classify("برنده شدی! جایزه نقدی خود را دریافت کن", "unknown"),
        )
        assertEquals(
            SmsSpamFilter.Decision.HighConfidenceSpam,
            SmsSpamFilter.classify("Congratulations, you won a crypto investment!", "unknown"),
        )
    }

    @Test
    fun legitimatePromotionalMessagesStayEligible() {
        // A known brand's ordinary discount must not be treated as spam.
        assertEquals(
            SmsSpamFilter.Decision.Eligible,
            SmsSpamFilter.classify("Snap discount 20% off today only", "Snap"),
        )
        assertEquals(
            SmsSpamFilter.Decision.Eligible,
            SmsSpamFilter.classify("تخفیف ویژه ۳۰ درصد تا پایان هفته", "Snap"),
        )
    }

    @Test
    fun linkPlusMarketingIsUncertainNotDiscarded() {
        val decision = SmsSpamFilter.classify("Big sale today! http://shop.example/promo", "unknown")
        assertEquals(SmsSpamFilter.Decision.Uncertain, decision)
        assertNotEquals(SmsSpamFilter.Decision.HighConfidenceSpam, decision)
    }

    @Test
    fun blankOrEmptyTextIsUncertain() {
        assertEquals(SmsSpamFilter.Decision.Uncertain, SmsSpamFilter.classify("   ", "unknown"))
        assertEquals(SmsSpamFilter.Decision.Uncertain, SmsSpamFilter.classify("", "unknown"))
    }

    @Test
    fun normalizeFoldsDigitsCaseWhitespaceAndArabicVariants() {
        // Persian/Arabic-Indic digits become ASCII.
        assertEquals("30 20", SmsText.normalize("۳۰ ۲۰"))
        // Lowercasing and whitespace collapsing.
        assertEquals("snap deals", SmsText.normalize("SNAP   Deals"))
        // Arabic yeh/kaf fold to their Persian forms.
        assertEquals("کتاب", SmsText.normalize("كتاب"))
        assertEquals("تخفیق", SmsText.normalize("تخفيق"))
        // ZWNJ is treated as a space.
        assertEquals("کتاب ها", SmsText.normalize("کتاب\u200cها"))
    }
}
