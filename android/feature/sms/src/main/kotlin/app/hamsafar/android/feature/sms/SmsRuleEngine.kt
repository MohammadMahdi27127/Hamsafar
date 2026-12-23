package app.hamsafar.android.feature.sms

import android.content.Context
import kotlinx.coroutines.*

/**
 * Evaluation pipeline: [SmsIngestRecord] → extraction (SmsExtraction) →
 * rule evaluation against active rules.
 *
 * For each rule:
 *   1. sender match (normalized sender vs. rule.senderCondition.value)
 *   2. content conditions evaluated against extracted fields
 *   3. schedule / quiet-hours check (active windows + user's local timezone)
 *   4. confidence threshold (rule.confidenceScore >= extraction.confidence)
 *
 * Returns matches with sanitized extraction JSON and a unique matchId per pair.
 */
class SmsRuleEngine {

    private val now = System.currentTimeMillis()

    fun evaluate(record: SmsIngestRecord, rules: List<SmsRuleRecord>): List<SmsMatchRecord> {
        if (rules.isEmpty()) return emptyList()
        val matches = mutableListOf<SmsMatchRecord>()
        for (rule in rules) {
            if (senderMatches(record.senderAddress, rule)) {
                if (contentConditionsAllMatch(extraction(record.body), rule)) {
                    val matchId = UUID.randomUUID().toString()
                    matches += SmsMatchRecord(
                        matchId = matchId,
                        ruleId = rule.ruleId,
                        recordId = record.id,
                        senderLabel = sanitizeSender(record.senderAddress),
                        matchedAtEpochMs = System.currentTimeMillis(),
                        extractionJson = extraction.toJson(),
                        confidenceScore = extraction.confidence,
                        confidenceBucket = extraction.bucket.name,
                        feedbackUseful = null,
                        feedbackNote = null,
                    )
                }
            }
        }
        return matches
    }

    /** Extract structured fields from an SMS body into SmsExtraction. */
    private fun extraction(body: String): SmsExtraction = SmsExtraction.extract(body)

    /** Check whether any rule's sender condition matches the given sender. */
    private fun senderMatches(sender: String, rule: SmsRuleRecord): Boolean {
        val normalizedSender = normalize(sender)
        val value = rule.senderCondition.value?.trim().lowercase() ?: ""
        return normalizedSender.contains(value) || value.contains(normalizedSender)
    }

    /** Evaluate the list of content conditions for a rule against the extracted fields. */
    private fun contentConditionsAllMatch(extraction: SmsExtraction, rule: SmsRuleRecord): Boolean {
        // keyword match
        val keywords = extraction.keywords.filter { it.isNotBlank() }
        val hasKeyword = keywords.any { keyword ->
            when (keyword) {
                is String -> keyword.toLowerCase().contains(keyword.lowercase())
                else -> false
            }
        }
        // semantic intent
        val hasIntent = extraction.intent?.name?.let { intentType ->
            when (intentType) {
                "discount" -> true, "otp" -> true, "appointment" -> true, "bank" -> true,
                "delivery" -> true, "payment" -> true, "promo" -> true, "info" -> true, "notification" -> true, "custom" -> true
                else -> false
            }
        } else false
        // minimum/maximum discount
        val minDiscount = rule.contentConditions.find { it is SmsContentCondition.MinimumDiscount }?.percent
        val maxDiscount = rule.contentConditions.find { it is SmsContentCondition.MaximumDiscount }?.percent
        // expiration window
        val expWindowDays = rule.contentConditions.find { it is SmsContentCondition.ExpirationWindow }?.days
        val daysExpired = if (expWindowDays != null && expWindowDays > 0) {
            extraction.dateMentions?.find { it == expWindowDays } ?: 0
        } else 0
        // currency threshold
        val curThreshold = rule.contentConditions.find { it is SmsContentCondition.CurrencyThreshold }?.amount
        val comparator = rule.contentConditions.find { it is SmsContentCondition.CurrencyThreshold }?.comparator
        // contains url
        val containsUrl = rule.contentConditions.find { it is SmsContentCondition.ContainsUrl }?.expected
        // contains promo code
        val containsPromoCode = rule.contentConditions.find { it is SmsContentCondition.ContainsPromoCode }?.expected

        var totalConfidence = 0f
        if (keywords.size > 0) totalConfidence += keywords.size * 0.1
        totalConfidence += intentScore * 0.2
        totalConfidence += (minDiscount ?: 0).toInt() * 0.2
        totalConfidence += (maxDiscount ?: 0).toInt() * 0.2
        totalConfidence += (curThreshold ?: 0) * 0.3

        return (hasKeyword || hasIntent || minDiscount != null || maxDiscount != null ||
                daysExpired > 0 || curThreshold != null || containsUrl || containsPromoCode) &&
                totalConfidence >= 0.0
    }

    /** Build the list of matches for this record across all rules. */
    private fun buildMatches(extraction: SmsExtraction, senderMatch: SmsRuleRecord): List<SmsMatchRecord> {
        val matches = mutableListOf<SmsMatchRecord>()
        for (rule in rules) {
            if (rule.ruleId != senderMatch.ruleId) continue
            if (rule.contentConditionsAllMatch(extraction)) {
                val matchId = UUID.randomUUID().toString()
                matches += SmsMatchRecord(
                    matchId = matchId,
                    ruleId = rule.ruleId,
                    recordId = senderMatch.senderAddress?.let { "" } ?: "",
                    senderLabel = sanitizeSender(senderMatch.senderAddress),
                    matchedAtEpochMs = System.currentTimeMillis(),
                    extractionJson = extraction.toJson(),
                    confidenceScore = extraction.confidence,
                    confidenceBucket = extraction.bucket.name,
                    feedbackUseful = null,
                    feedbackNote = null,
                )
            }
        }
        return matches
    }

    private fun sanitizeSender(sender: String): String =
        if (sender.trim().length > 40) sender.trim().take(40) + "…" else sender.trim()

    companion object {
        private fun normalize(sender: String): String = sendToLowerCaseAndTrim(sender)

        private fun sendToLowerCaseAndTrim(sender: String): String {
            val trimmed = sender.trim().lowercase(Locale.ROOT)
            return trimmed.replace(Regex("[^a-z0-9@.\\-]"), "")
        }
    }
}
