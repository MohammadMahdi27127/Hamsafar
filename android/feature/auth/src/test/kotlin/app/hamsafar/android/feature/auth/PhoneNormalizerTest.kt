package app.hamsafar.android.feature.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNormalizerTest {

    @Test
    fun `national format is valid`() {
        assertTrue(PhoneNormalizer.isValidIranianMobile("09121234567"))
    }

    @Test
    fun `e164 format is valid`() {
        assertTrue(PhoneNormalizer.isValidIranianMobile("+989121234567"))
    }

    @Test
    fun `persian digits are normalized`() {
        val normalized = PhoneNormalizer.normalizeToNational("۰۹۱۲۱۲۳۴۵۶۷")
        assertEquals("09121234567", normalized)
        assertTrue(PhoneNormalizer.isValidIranianMobile(normalized))
    }

    @Test
    fun `arabic digits are normalized`() {
        val normalized = PhoneNormalizer.normalizeToNational("٠٩١٢١٢٣٤٥٦٧")
        assertEquals("09121234567", normalized)
        assertTrue(PhoneNormalizer.isValidIranianMobile(normalized))
    }

    @Test
    fun `national without zero is converted`() {
        val normalized = PhoneNormalizer.normalizeToNational("9121234567")
        assertEquals("09121234567", normalized)
        assertTrue(PhoneNormalizer.isValidIranianMobile(normalized))
    }

    @Test
    fun `e164 is converted to national`() {
        val normalized = PhoneNormalizer.normalizeToNational("+989121234567")
        assertEquals("09121234567", normalized)
    }

    @Test
    fun `idd prefix 0098 is converted`() {
        val normalized = PhoneNormalizer.normalizeToNational("00989121234567")
        assertEquals("09121234567", normalized)
    }

    @Test
    fun `invalid number is not valid`() {
        assertFalse(PhoneNormalizer.isValidIranianMobile("1234"))
    }

    @Test
    fun `too short number is not valid`() {
        assertFalse(PhoneNormalizer.isValidIranianMobile("091212345"))
    }

    @Test
    fun `non-mobile prefix 02 is not valid`() {
        // 02... is a landline, not a mobile.
        assertFalse(PhoneNormalizer.isValidIranianMobile("02112345678"))
    }

    @Test
    fun `mask shows prefix and suffix`() {
        val masked = PhoneNormalizer.maskForDisplay("09121234567")
        assertTrue(masked.contains("0912"))
        assertTrue(masked.contains("4567"))
        assertTrue(masked.contains("***"))
    }

    @Test
    fun `format for display adds spaces`() {
        val formatted = PhoneNormalizer.formatForDisplay("09121234567")
        assertTrue(formatted.contains(" "))
    }
}
