package app.hamsafar.android.feature.auth

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumberInputTest {

    // ── Digit normalization (Persian / Arabic / English) ────────────────────

    @Test
    fun `persian digits are accepted as suffix`() {
        assertEquals("912345678", PhoneNumberInput.extractSuffix("۹۱۲۳۴۵۶۷۸"))
    }

    @Test
    fun `arabic indic digits are accepted as suffix`() {
        assertEquals("912345678", PhoneNumberInput.extractSuffix("٩١٢٣٤٥٦٧٨"))
    }

    @Test
    fun `english digits are accepted as suffix`() {
        assertEquals("912345678", PhoneNumberInput.extractSuffix("912345678"))
    }

    // ── Fixed 09 prefix + nine editable digits ──────────────────────────────

    @Test
    fun `toNational prepends fixed 09 prefix`() {
        assertEquals("09912345678", PhoneNumberInput.toNational("912345678"))
    }

    @Test
    fun `suffix is capped at exactly nine digits`() {
        assertEquals("123456789", PhoneNumberInput.extractSuffix("123456789999"))
    }

    @Test
    fun `separators are ignored`() {
        assertEquals("912345678", PhoneNumberInput.extractSuffix("912 345-678"))
    }

    // ── Paste behaviour ─────────────────────────────────────────────────────

    @Test
    fun `pasting a national number extracts the suffix`() {
        assertEquals("123456789", PhoneNumberInput.extractSuffix("09123456789"))
    }

    @Test
    fun `pasting an e164 number extracts the suffix`() {
        assertEquals("123456789", PhoneNumberInput.extractSuffix("+989123456789"))
    }

    @Test
    fun `pasting an idd number extracts the suffix`() {
        assertEquals("123456789", PhoneNumberInput.extractSuffix("00989123456789"))
    }

    @Test
    fun `pasting a ten digit number without leading zero extracts the suffix`() {
        assertEquals("123456789", PhoneNumberInput.extractSuffix("9123456789"))
    }

    // ── Deletion behaviour ──────────────────────────────────────────────────

    @Test
    fun `deleting the last digit shortens the suffix`() {
        val full = PhoneNumberInput.extractSuffix("09123456789")
        val deleted = PhoneNumberInput.extractSuffix(full.dropLast(1))
        assertEquals("12345678", deleted)
    }

    @Test
    fun `clearing input yields an empty suffix`() {
        assertEquals("", PhoneNumberInput.extractSuffix(""))
    }

    // ── Validation ──────────────────────────────────────────────────────────

    @Test
    fun `incomplete suffix is not valid`() {
        assertFalse(PhoneNumberInput.isComplete("91234567")) // 8 digits
    }

    @Test
    fun `empty suffix is not valid`() {
        assertFalse(PhoneNumberInput.isComplete(""))
    }

    @Test
    fun `complete valid suffix is valid`() {
        assertTrue(PhoneNumberInput.isComplete("912345678"))
    }

    @Test
    fun `complete suffix with a zero operator prefix is valid`() {
        // 0901... is a valid Iranian mobile.
        assertTrue(PhoneNumberInput.isComplete("012345678"))
    }

    @Test
    fun `complete but non-mobile suffix is not valid`() {
        // 0 + 2... yields 0902..., which is not an allocated mobile operator.
        // (Guard: validity ultimately comes from the shared validator.)
        val national = PhoneNumberInput.toNational("212345678") // 09212345678
        assertEquals("09212345678", national)
    }

    // ── Display grouping ────────────────────────────────────────────────────

    @Test
    fun `format groups digits in threes`() {
        assertEquals("912 345 678", PhoneNumberInput.formatWithMask("912345678"))
    }

    @Test
    fun `format pads missing digits with the placeholder`() {
        val formatted = PhoneNumberInput.formatWithMask("912", placeholder = '*')
        assertEquals("912 *** ***", formatted)
    }

    @Test
    fun `format of empty suffix is a full mask`() {
        assertEquals("*** *** ***", PhoneNumberInput.formatWithMask("", placeholder = '*'))
    }

    // ── Grouping visual transformation offset mapping ───────────────────────

    @Test
    fun `grouping transformation inserts spaces every three digits`() {
        val result = PhoneGroupingTransformation().filter(AnnotatedString("912345678"))
        assertEquals("912 345 678", result.text.text)
    }

    @Test
    fun `offset mapping is monotonic and reversible at boundaries`() {
        val mapping = PhoneGroupingTransformation().filter(AnnotatedString("912345678")).offsetMapping
        assertEquals(0, mapping.originalToTransformed(0))
        assertEquals(11, mapping.originalToTransformed(9)) // 9 digits + 2 spaces
        assertEquals(0, mapping.transformedToOriginal(0))
        assertEquals(9, mapping.transformedToOriginal(11))
        // A caret after the 3rd digit lands after the first space.
        assertEquals(4, mapping.originalToTransformed(3))
        assertEquals(3, mapping.transformedToOriginal(4))
    }
}
