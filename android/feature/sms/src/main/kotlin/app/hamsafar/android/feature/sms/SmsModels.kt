package app.hamsafar.android.feature.sms

/**
 * SMS Intelligence domain models (Phase 8).
 *
 * Rule schema is versioned: [SmsRuleSpec.version] starts at 1 and the
 * Central Agent always produces v1 specs; this module validates them with
 * [SmsRuleCodec] before a rule can be activated.
 *
 * Persisted record types (rule rows, ingest rows, matches, deliveries,
 * proposals, feedback) live in `SmsLocalStore.kt` next to the store
 * contract they belong to.
 */

enum class SmsRuleStatus { proposed, approved, active, paused, failed, deleted }
enum class SmsSemanticIntent {
    discount, otp, appointment, bank, delivery, payment, promo, info, notification, custom,
    booking, transaction, deadline
}
enum class SmsConfidenceBucket { high, medium, low, uncertain }

/** Discount unit for conditions. */
enum class SmsDiscountUnit { Percent, Amount }

/** Currency comparison operator. */
enum class SmsCurrencyComparator { greater, less, equal }

/** Currency unit / type. */
enum class SmsCurrencyUnit { Units, Rials, Toman, Dollars, Euros, Others }

data class SmsRuleSpec(
    val ruleId: String,
    val name: String,
    val status: SmsRuleStatus = SmsRuleStatus.proposed,
    val senderCondition: SmsSenderCondition,
    val contentConditions: List<SmsContentCondition> = emptyList(),
    val schedule: SmsSchedule? = null,
    val actions: List<SmsAction> = emptyList(),
    val executionLocation: String = "device",
    val version: Int = 1
)

data class SmsSenderCondition(
    val value: String,
    val alias: String? = null
)

sealed class SmsContentCondition {
    data class Keyword(val value: String, val isNormalized: Boolean = false) : SmsContentCondition()
    data class SemanticIntent(val intentType: SmsSemanticIntent, val confidenceThreshold: Float = 0.7f) : SmsContentCondition()
    data class MinimumDiscount(val percent: Int) : SmsContentCondition()
    data class MaximumDiscount(val percent: Int) : SmsContentCondition()
    data class ExpirationWindow(val days: Int, val fromReceipt: Boolean = true) : SmsContentCondition()
    data class CurrencyThreshold(val amount: Double, val comparator: SmsCurrencyComparator) : SmsContentCondition()
    data class ContainsUrl(val expected: Boolean = true) : SmsContentCondition()
    data class ContainsPromoCode(val expected: Boolean = true) : SmsContentCondition()
}

sealed class SmsAction {
    data class NotifyUser(val channelId: String = "sms_monitoring_default", val importance: String = "default") : SmsAction()
    data class CreatePlannerProposal(val proposalSummary: String) : SmsAction()
    data class CreateReminder(val title: String, val atEpochMs: Long, val timezone: String) : SmsAction()
}

data class SmsSchedule(
    val activeWindows: List<SmsActiveWindow> = emptyList(),
    val quietHours: SmsQuietHours? = null
)

data class SmsActiveWindow(val dayOfWeek: Int?, val startMinutesOfDay: Int, val endMinutesOfDay: Int)
data class SmsQuietHours(val startMinutesOfDay: Int, val endMinutesOfDay: Int)

/** Deterministic, sanitized extraction result for one message body. */
data class SmsExtraction(
    val keywords: List<String>,
    val intent: SmsSemanticIntent?,
    val discountPercent: Int?,
    val amount: Double?,
    val currency: String?,
    val expiryEpochMs: Long?,
    val containsUrl: Boolean,
    val promoCode: String?,
    val dateMentions: List<Long>,
    val timeMentions: List<Long> = emptyList(),
    val paymentDeadlineEpochMs: Long? = null,
    val confidence: Float,
    val bucket: SmsConfidenceBucket
) {
    /** Sanitized JSON representation stored in a match. Never contains the raw body. */
    fun toJson(): String = buildString {
        append('{')
        append("\"keywords\":[")
        keywords.forEachIndexed { i, kw -> if (i > 0) append(','); append('"').append(escapeJson(kw)).append('"') }
        append(']')
        append(",\"intent\":").append(intent?.let { "\"${it.name}\"" } ?: "null")
        append(",\"discountPercent\":").append(discountPercent ?: "null")
        append(",\"amount\":").append(amount ?: "null")
        append(",\"currency\":").append(currency?.let { "\"${escapeJson(it)}\"" } ?: "null")
        append(",\"expiryEpochMs\":").append(expiryEpochMs ?: "null")
        append(",\"containsUrl\":").append(containsUrl)
        append(",\"promoCode\":").append(promoCode?.let { "\"${escapeJson(it)}\"" } ?: "null")
        append(",\"dateMentions\":[")
        dateMentions.forEachIndexed { i, d -> if (i > 0) append(','); append(d) }
        append(']')
        append(",\"timeMentions\":[")
        timeMentions.forEachIndexed { i, t -> if (i > 0) append(','); append(t) }
        append(']')
        append(",\"paymentDeadlineEpochMs\":").append(paymentDeadlineEpochMs ?: "null")
        append(",\"confidence\":").append(confidence)
        append(",\"bucket\":\"").append(bucket.name).append('"')
        append('}')
    }

    private fun escapeJson(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")
}

/** Result of evaluating one rule against one message. */
data class SmsRuleEvaluation(
    val ruleId: String,
    val matched: Boolean,
    val confidence: Float,
    val bucket: SmsConfidenceBucket,
    val matchedConditions: List<String>,
    val skipReason: String? = null
)
