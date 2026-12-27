package app.hamsafar.android.feature.auth

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/**
 * Pure, testable phone-number input logic for the Iranian mobile field.
 *
 * The visible field shows a fixed ``+98`` country prefix and a fixed ``09``
 * national prefix; the user edits only the remaining **nine** digits (the
 * "suffix").  The canonical value submitted to the backend is always
 * ``09XXXXXXXXX`` (11 digits, ASCII).
 *
 * No Compose state lives here; the UI renders what these functions return so
 * digit order can never be reversed by RTL bidi processing.
 */
object PhoneNumberInput {

    const val COUNTRY_CODE = "+98"
    const val NATIONAL_PREFIX = "09"
    const val SUFFIX_LENGTH = 9

    /**
     * Extract the editable 9-digit suffix from arbitrary user input.
     *
     * Accepts Persian/Arabic/English digits, strips separators, and removes a
     * pasted national/country prefix (``0098``, ``98``, ``09``, or a lone
     * leading ``9`` on a 10-digit number) so a pasted full number lands in the
     * field correctly.  The result is at most nine digits.
     */
    fun extractSuffix(raw: String): String {
        val digits = PhoneNormalizer.normalizeDigits(raw).filter { it.isDigit() }

        // Full-length forms: normalise to the 11-digit national (09XXXXXXXXX)
        // then take the last nine digits (the editable suffix).
        val national = when {
            digits.startsWith("0098") && digits.length >= 13 -> "0" + digits.substring(4)
            digits.startsWith("98") && digits.length >= 12 -> "0" + digits.substring(2)
            digits.startsWith("09") && digits.length >= 11 -> digits.substring(0, 11)
            digits.startsWith("9") && digits.length >= 10 -> "0" + digits.substring(0, 10)
            else -> null
        }
        if (national != null) return national.takeLast(SUFFIX_LENGTH)

        // Partial input: drop an explicit national prefix if the user typed it.
        return when {
            digits.startsWith("0098") -> digits.substring(4).take(SUFFIX_LENGTH)
            digits.startsWith("09") -> digits.substring(2).take(SUFFIX_LENGTH)
            else -> digits.take(SUFFIX_LENGTH)
        }
    }

    /** Canonical national value (``09XXXXXXXXX``) for a given suffix. */
    fun toNational(suffix: String): String {
        val s = suffix.filter { it.isDigit() }.take(SUFFIX_LENGTH)
        return NATIONAL_PREFIX + s
    }

    /** True only when the suffix is complete and forms a valid Iranian mobile. */
    fun isComplete(suffix: String): Boolean =
        suffix.length == SUFFIX_LENGTH &&
            PhoneNormalizer.isValidIranianMobile(toNational(suffix))

    /**
     * Group the suffix into threes for display (``923 456 789``), padding
     * missing positions with [placeholder] so the field shows a stable mask
     * until the user finishes typing.
     */
    fun formatWithMask(suffix: String, placeholder: Char = '\u2007'): String {
        val s = suffix.take(SUFFIX_LENGTH)
        val builder = StringBuilder()
        for (i in 0 until SUFFIX_LENGTH) {
            if (i > 0 && i % 3 == 0) builder.append(' ')
            builder.append(if (i < s.length) s[i] else placeholder)
        }
        return builder.toString()
    }
}

/**
 * Compose [VisualTransformation] that groups the nine editable digits in
 * threes (``923 456 789``) while preserving caret/selection behaviour.
 *
 * Because the transformation is a pure monotonic insertion of spaces every
 * three digits, the offset mapping is exact: typing, deleting, pasting,
 * select-all and cursor movement all map correctly and never reverse the
 * digits.
 */
class PhoneGroupingTransformation : VisualTransformation {

    override fun filter(text: AnnotatedString): TransformedText {
        val original = text.text
        val grouped = buildString {
            original.forEachIndexed { index, char ->
                if (index > 0 && index % 3 == 0) append(' ')
                append(char)
            }
        }
        val offsetMapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                if (offset <= 0) return 0
                val clamped = offset.coerceAtMost(original.length)
                var transformed = 0
                for (i in 0 until clamped) {
                    if (i > 0 && i % 3 == 0) transformed++ // space before this digit
                    transformed++ // the digit itself
                }
                // A caret sitting exactly on a group boundary (after the 3rd or
                // 6th digit) lands after the inserted space, not before it.
                if (clamped > 0 && clamped % 3 == 0 && clamped < original.length) {
                    transformed++
                }
                return transformed
            }

            override fun transformedToOriginal(offset: Int): Int {
                if (offset <= 0) return 0
                var digits = 0
                var i = 0
                while (i < offset && i < grouped.length) {
                    if (grouped[i] != ' ') digits++
                    i++
                }
                return digits.coerceAtMost(original.length)
            }
        }
        return TransformedText(AnnotatedString(grouped), offsetMapping)
    }
}
