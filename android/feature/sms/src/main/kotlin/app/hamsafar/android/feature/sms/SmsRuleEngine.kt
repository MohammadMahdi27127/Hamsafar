package app.hamsafar.android.feature.sms

/**
 * On-device evaluation pipeline: one [SmsIngestRecord] against the active rule
 * set. All work happens locally; the raw body is used only for matching and is
 * never copied into a persisted record (matches carry sanitized extraction only).
 *
 * Per rule (sender match first, then all content conditions AND-ed):
 *   1. sender condition (normalized sender / brand alias vs. rule.senderCondition)
 *   2. content conditions against the sanitized [SmsExtraction]
 *   3. schedule gating (active windows; quiet hours recorded but only suppress
 *      notification, never the match itself)
 *
 * An empty `contentConditions` list means "match on sender only".
 */
class SmsRuleEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {

    /** Evaluations for every candidate rule plus the matches produced by them. */
    data class Outcome(
        val evaluations: List<SmsRuleEvaluation>,
        val matches: List<SmsMatchRecord>,
    )

    fun evaluateAll(
        record: SmsIngestRecord,
        rules: List<SmsRuleRecord>,
        extraction: SmsExtraction,
        ownerKey: String = "",
    ): Outcome {
        val now = clockMs()
        val evaluations = mutableListOf<SmsRuleEvaluation>()
        val matches = mutableListOf<SmsMatchRecord>()

        for (rule in rules) {
            val spec = SmsRuleCodec.decodeOrNull(rule.specJson)
            if (spec == null) {
                evaluations += SmsRuleEvaluation(
                    ruleId = rule.ruleId,
                    matched = false,
                    confidence = 0f,
                    bucket = SmsConfidenceBucket.uncertain,
                    matchedConditions = emptyList(),
                    skipReason = "invalid_spec",
                )
                continue
            }

            if (!SmsSenderResolver.matches(spec.senderCondition.value, spec.senderCondition.alias, record.senderAddress)) {
                continue // sender does not target this message; not even a candidate
            }

            if (!isWithinActiveWindows(spec.schedule, now)) {
                evaluations += SmsRuleEvaluation(
                    ruleId = rule.ruleId,
                    matched = false,
                    confidence = extraction.confidence,
                    bucket = extraction.bucket,
                    matchedConditions = emptyList(),
                    skipReason = "outside_schedule",
                )
                continue
            }

            val matchedConditions = mutableListOf<String>()
            var allMatch = true
            for (condition in spec.contentConditions) {
                val conditionMatches = conditionMatches(condition, record.body, extraction, now, record.receivedAtEpochMs)
                if (conditionMatches) {
                    matchedConditions += conditionLabel(condition)
                } else {
                    allMatch = false
                    break
                }
            }
            val matched = allMatch // empty conditions => sender-only rule

            evaluations += SmsRuleEvaluation(
                ruleId = rule.ruleId,
                matched = matched,
                confidence = extraction.confidence,
                bucket = extraction.bucket,
                matchedConditions = matchedConditions,
                skipReason = if (matched) null else "conditions_not_met",
            )

            if (matched) {
                matches += SmsMatchRecord(
                    matchId = SmsIdentity.matchId(ownerKey, record.id, rule.ruleId),
                    ruleId = rule.ruleId,
                    recordId = record.id,
                    senderLabel = SmsSenderResolver.masked(record.senderAddress),
                    matchedAtEpochMs = now,
                    extractionJson = extraction.toJson(),
                    confidenceScore = extraction.confidence,
                    confidenceBucket = extraction.bucket.name,
                    feedbackUseful = null,
                    feedbackNote = null,
                )
            }
        }
        return Outcome(evaluations = evaluations, matches = matches)
    }

    /** True when quiet hours are configured and [now] falls inside them. */
    fun isWithinQuietHours(schedule: SmsSchedule?, nowEpochMs: Long): Boolean {
        val quiet = schedule?.quietHours ?: return false
        val minutes = minutesOfDay(nowEpochMs)
        return minutesInWindow(minutes, quiet.startMinutesOfDay, quiet.endMinutesOfDay)
    }

    /**
     * Milliseconds until the current quiet-hours window ends (0 when not in
     * quiet hours). Used to schedule deferred notification delivery rather
     * than discarding suppressed notifications.
     */
    fun quietHoursRemainingMs(schedule: SmsSchedule?, nowEpochMs: Long): Long {
        val quiet = schedule?.quietHours ?: return 0L
        if (!isWithinQuietHours(schedule, nowEpochMs)) return 0L
        val local = java.time.Instant.ofEpochMilli(nowEpochMs)
            .atZone(java.time.ZoneId.systemDefault())
        val currentSecond = (local.hour * 3600 + local.minute * 60 + local.second).toLong()
        val endSecond = quiet.endMinutesOfDay * 60L
        var remainingSeconds = endSecond - currentSecond
        if (remainingSeconds <= 0L) remainingSeconds += 24L * 3600L
        return remainingSeconds * 1000L + 1000L
    }

    private fun isWithinActiveWindows(schedule: SmsSchedule?, nowEpochMs: Long): Boolean {
        val windows = schedule?.activeWindows ?: return true
        if (windows.isEmpty()) return true
        val day = dayOfWeek(nowEpochMs)
        val minutes = minutesOfDay(nowEpochMs)
        return windows.any { w ->
            val dayOk = w.dayOfWeek == null || w.dayOfWeek == day
            dayOk && minutesInWindow(minutes, w.startMinutesOfDay, w.endMinutesOfDay)
        }
    }

    private fun conditionMatches(
        condition: SmsContentCondition,
        body: String,
        extraction: SmsExtraction,
        nowEpochMs: Long,
        recordReceiptEpochMs: Long,
    ): Boolean = when (condition) {
        is SmsContentCondition.Keyword ->
            condition.value.isNotBlank() && body.contains(condition.value, ignoreCase = true)
        is SmsContentCondition.SemanticIntent ->
            extraction.intent == condition.intentType && extraction.confidence >= condition.confidenceThreshold
        is SmsContentCondition.MinimumDiscount ->
            extraction.discountPercent?.let { it >= condition.percent } == true
        is SmsContentCondition.MaximumDiscount ->
            extraction.discountPercent?.let { it <= condition.percent } == true
        is SmsContentCondition.ExpirationWindow -> {
            val expiry = extraction.expiryEpochMs
            if (expiry != null) {
                val reference = if (condition.fromReceipt) recordReceiptEpochMs else nowEpochMs
                val remaining = expiry - reference
                remaining in 0..(condition.days.toLong() * 24L * 60L * 60L * 1000L)
            } else {
                extraction.dateMentions.any { it in nowEpochMs..(nowEpochMs + condition.days.toLong() * 24L * 60L * 60L * 1000L) }
            }
        }
        is SmsContentCondition.CurrencyThreshold -> {
            val amount = extraction.amount
            amount != null && when (condition.comparator) {
                SmsCurrencyComparator.greater -> amount > condition.amount
                SmsCurrencyComparator.less -> amount < condition.amount
                SmsCurrencyComparator.equal -> amount == condition.amount
            }
        }
        is SmsContentCondition.ContainsUrl -> extraction.containsUrl == condition.expected
        is SmsContentCondition.ContainsPromoCode -> (extraction.promoCode != null) == condition.expected
    }

    private fun conditionLabel(condition: SmsContentCondition): String = when (condition) {
        is SmsContentCondition.Keyword -> "keyword:${condition.value}"
        is SmsContentCondition.SemanticIntent -> "intent:${condition.intentType}"
        is SmsContentCondition.MinimumDiscount -> "min_discount:${condition.percent}"
        is SmsContentCondition.MaximumDiscount -> "max_discount:${condition.percent}"
        is SmsContentCondition.ExpirationWindow -> "expiry:${condition.days}d"
        is SmsContentCondition.CurrencyThreshold -> "amount:${condition.comparator}:${condition.amount}"
        is SmsContentCondition.ContainsUrl -> "url:${condition.expected}"
        is SmsContentCondition.ContainsPromoCode -> "promo_code:${condition.expected}"
    }

    private fun minutesOfDay(epochMs: Long): Int {
        val local = java.time.Instant.ofEpochMilli(epochMs)
            .atZone(java.time.ZoneId.systemDefault())
        return local.hour * 60 + local.minute
    }

    private fun dayOfWeek(epochMs: Long): Int =
        java.time.Instant.ofEpochMilli(epochMs)
            .atZone(java.time.ZoneId.systemDefault())
            .dayOfWeek.value % 7 // ISO Mon=1..Sun=7 -> Sun=0..Sat=6

    /** [now] inside [start]..[end]; supports windows that wrap past midnight. */
    private fun minutesInWindow(now: Int, start: Int, end: Int): Boolean =
        if (start <= end) now in start..end else now >= start || now <= end
}
