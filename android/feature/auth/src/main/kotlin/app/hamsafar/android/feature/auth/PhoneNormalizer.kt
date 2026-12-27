package app.hamsafar.android.feature.auth

/**
 * Client-side phone normalization for display and pre-validation.
 *
 * The backend performs authoritative normalization and validation; this
 * code only provides basic UX feedback before the network call.
 */
object PhoneNormalizer {

    private val PERSIAN_DIGIT_MAP = mapOf(
        '۰' to '0', '۱' to '1', '۲' to '2', '۳' to '3', '۴' to '4',
        '۵' to '5', '۶' to '6', '۷' to '7', '۸' to '8', '۹' to '9',
        '٠' to '0', '١' to '1', '٢' to '2', '٣' to '3', '٤' to '4',
        '٥' to '5', '٦' to '6', '٧' to '7', '٨' to '8', '٩' to '9',
    )

    /** Replace Persian/Arabic digits with their ASCII equivalents. */
    fun normalizeDigits(input: String): String =
        input.map { PERSIAN_DIGIT_MAP[it] ?: it }.joinToString("")

    /**
     * Normalize to the canonical national format for display: ``09XXXXXXXXX``.
     *
     * This is a best-effort client-side normalization. The server validates
     * and canonicalizes authoritatively.
     */
    fun normalizeToNational(raw: String): String {
        val digits = normalizeDigits(raw).replace(Regex("[\\s\\-\\(\\)\\.]+"), "")
        return when {
            digits.startsWith("+98") && digits.length == 13 -> "0" + digits.substring(3)
            digits.startsWith("0098") && digits.length == 14 -> "0" + digits.substring(4)
            digits.startsWith("98") && digits.length == 12 -> "0" + digits.substring(2)
            digits.startsWith("09") && digits.length == 11 -> digits
            digits.startsWith("9") && digits.length == 10 -> "0$digits"
            else -> digits
        }
    }

    /**
     * Basic client-side validation of an Iranian mobile number.
     *
     * Returns true if the input looks like a valid Iranian mobile number
     * in any supported format.
     */
    fun isValidIranianMobile(raw: String): Boolean {
        val national = normalizeToNational(raw)
        return national.matches(Regex("^09[0-9]{9}$"))
    }

    /**
     * Format for display: ``0912 123 4567``.
     */
    fun formatForDisplay(national: String): String {
        if (national.length != 11 || !national.startsWith("09")) return national
        return "${national.substring(0, 4)} ${national.substring(4, 7)} ${national.substring(7)}"
    }

    /**
     * Mask for OTP screen: ``0912 ***4567``.
     */
    fun maskForDisplay(national: String): String {
        if (national.length != 11 || !national.startsWith("09")) return "***"
        return "${national.substring(0, 4)} ***${national.substring(7)}"
    }
}
