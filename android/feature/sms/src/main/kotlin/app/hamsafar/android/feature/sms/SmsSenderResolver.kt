package app.hamsafar.android.feature.sms

/**
 * Normalization and alias resolution for sender addresses.
 *
 * - `normalize(sender)`: trim → lowercase → remove non-alphanumeric except @.- 
 * - `resolveAlias(sender)`: map short codes like "3000xxx" → "bank", known brands from a local alias map.
 */
object SmsSenderResolver {

    private val brandMap = mapOf(
        "hamsafar" to "hamsafar",
        "sms_hamsafar" to "hamsafar",
        "bank" to "bank",
        "bank_mellat" to "bank_mellat",
        "bank_melli" to "bank_melli",
        "bank_tejarat" to "bank_tejarat",
        "bank_saderat" to "bank_saderat",
        "bank_sepah" to "bank_sepah",
        "bank_pasargad" to "bank_pasargad",
        "bank_saman" to "bank_saman",
        "bank_parsian" to "bank_parsian",
        "bank_khavarmiane" to "bank_khavarmiane",
        "bank_refah" to "bank_refah",
        "bank_eghtesad" to "bank_eghtesad",
        "bank_shahr" to "bank_shahr",
        "bank_keshavarzi" to "bank_keshavarzi",
        "bank_maskan" to "bank_maskan",
    )

    /**
     * Trim, lowercase, and strip characters that are not alphanumeric or
     * the allowed symbols (@ . -).
     */
    fun normalize(sender: String): String {
        val trimmed = sender.trim().lowercase(Locale.ROOT)
        return trimmed.replace(Regex("[^a-z0-9@.\\-]"), "")
    }

    /**
     * Resolve an alias / brand label.
     * Returns "bank" for Iranian banking short codes starting with 3000,
       otherwise looks up the lowercased sender in brandMap.
     */
    fun resolveAlias(sender: String): String? {
        val norm = normalize(sender)
        if (norm.startsWith("3000")) return "bank"
        return brandMap[norm.lowercase()]
    }
}
