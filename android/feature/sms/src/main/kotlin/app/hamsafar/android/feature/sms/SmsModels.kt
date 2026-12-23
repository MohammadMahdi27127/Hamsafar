package app.hamsafar.android.feature.sms

/**
 * SMS Intelligence domain models (Phase 8).
 *
 * Rule schema is versioned: [SmsRuleSpec.version] starts at 1 and the
 * Central Agent always produces v1 specs; this module validates them with
 * [SmsRuleCodec] before a rule can be activated.
 */

enum class SmsRuleStatus { proposed, approved, active, paused, failed, deleted }
enum class SmsSemanticIntent { discount, otp, appointment, bank, delivery, payment, promo, info, notification, custom }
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
    val confidence: Float,
    val bucket: SmsConfidenceBucket
) {
    fun toJson(): String = buildString {
        append('{')
        append("\"keywords\":[")
        keywords.forEachIndexed { i, kw -> if (i > 0) append(','); append('"').append(kw).append('"') }
        append(']')
        append(",\"intent\":").append(intent?.name)
        append(",\"discountPercent\":").append(discountPercent)
        append(",\"amount\":").append(amount)
        append(",\"currency\":").append(currency)
        append(",\"expiryEpochMs\":").append(expiryEpochMs)
        append(",\"containsUrl\":").append(containsUrl)
        append(",\"promoCode\":\"").append(promoCode ?: "").append('"')
        append(",\"confidence\":").append(confidence)
        append('}')
    }
}

/** Result of evaluating one rule against one message extraction. */
data class SmsRuleEvaluation(
    val ruleId: String,
    val matched: Boolean,
    val confidence: Float,
    val bucket: SmsConfidenceBucket,
    val matchedConditions: List<String>,
    val skipReason: String? = null
)

/** Persisted monitoring-rule row (local Room representation). */
data class SmsRuleRecord(
    val ruleId: String,
    val name: String,
    val status: String, // active | paused | deleted | failed
    val specJson: String,
    val createdInstruction: String?,
    val approvedAtEpochMs: Long?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

/** Matched-message sanitized record. */
data class SmsMatchRecord(
    val matchId: String,
    val ruleId: String,
    val recordId: String,
    val senderLabel: String,
    val matchedAtEpochMs: Long,
    val extractionJson: String,
    val confidenceScore: Float,
    val confidenceBucket: String,
    val feedbackUseful: Boolean?,
    val feedbackNote: String?
)

/** Incoming-message processing record. */
data class SmsIngestRecord(
    val id: String,
    val fingerprint: String,
    val senderAddress: String,
    val body: String,
    val receivedAtEpochMs: Long,
    val partsTotal: Int,
    val partsReceived: Int,
    val processingStatus: String,
    val skipReason: String?,
    val attemptCount: Int,
    val updatedAtEpochMs: Long
)

/** Notification delivery tracking record (dedup gate). */
data class SmsNotificationDelivery(
    val id: String,
    val matchId: String,
    val notificationChannel: String,
    val notificationId: Int,
    val status: String,
    val postedAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

/** Pending local proposal from SMS extraction. */
data class SmsPendingProposal(
    val proposalId: String,
    val matchId: String,
    val ruleId: String,
    val summary: String,
    val itemsJson: String,
    val status: String,
    val createdAtEpochMs: Long,
    val resolvedAtEpochMs: Long?
)

/** User feedback on a match — learning-memory input. */
data class SmsFeedback(
    val id: String,
    val matchId: String,
    val ruleId: String,
    val feedbackType: String,
    val feedbackNote: String?,
    val createdAtEpochMs: Long
)