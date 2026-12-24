package app.hamsafar.android.feature.sms

import java.util.Locale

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
     * Returns "bank" for Iranian banking short codes starting with 1000, 2000, 3000, 5000, 9000,
       otherwise looks up the lowercased sender in brandMap.
     */
    fun resolveAlias(sender: String): String? {
        val norm = normalize(sender)
        val shortCodePrefixes = listOf("1000", "2000", "3000", "5000", "9000", "98")
        if (shortCodePrefixes.any { norm.startsWith(it) } && norm.length >= 8) return "bank"
        return brandMap[norm.lowercase()]
    }

    /**
     * Does [sender] satisfy a rule sender condition ([value] / optional [alias])?
     * Matches when either the normalized value or the resolved alias equals/contains
     * the normalized sender (short codes and brand names both supported).
     */
    fun matches(value: String, alias: String?, sender: String): Boolean {
        val normSender = normalize(sender)
        if (normSender.isEmpty()) return false
        val senderAlias = resolveAlias(sender)?.let(::normalize)
        val senderTargets = listOfNotNull(normSender, senderAlias).filter { it.isNotEmpty() }
        val ruleTargets = listOfNotNull(
            normalize(value),
            alias?.let(::normalize),
        ).filter { it.isNotEmpty() }
        return senderTargets.any { s ->
            ruleTargets.any { target ->
                s == target || s.contains(target) || target.contains(s)
            }
        }
    }

    /**
     * Privacy-preserving sender label for persistence. Phone numbers have their
     * middle digits masked; short codes / brand names are returned trimmed.
     * The full phone number is never stored in a match record.
     */
    fun masked(sender: String): String {
        val trimmed = sender.trim()
        val digits = trimmed.filter { it.isDigit() }
        val isPhoneNumber = digits.length >= 7 && trimmed.all { it.isDigit() || it == '+' || it == ' ' }
        if (!isPhoneNumber) return if (trimmed.length > 40) trimmed.take(40) + "…" else trimmed
        if (digits.length <= 6) return trimmed
        return digits.take(3) + "***" + digits.takeLast(3)
    }
}
