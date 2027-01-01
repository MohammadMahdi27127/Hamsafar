package app.hamsafar.android.feature.sms

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * JSON serialization/validation of SmsRuleSpec (v1 wire format).
 *
 * Provides `encode(rule: SmsRuleSpec): String` and `decode(json: String): SmsRuleSpec`.
 *
 * Validation:
 *   - required fields (ruleId, name, senderCondition.value) are non-blank
 *   - version must be a positive integer (the shared wire format uses it as the
 *     rule revision; the backend increments it on each edit, so revisions > 1
 *     must round-trip instead of being rejected)
 *   - status must be a known SmsRuleStatus (lifecycle transitions enforced by validateStatusTransition)
 *   - conditions/actions must contain no raw body fields (raw SMS never enters a rule spec)
 */
object SmsRuleCodec {

    const val CURRENT_VERSION = 1

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Thrown for any invalid rule payload. Raw SMS body is never included in messages. */
    data class InvalidSpecException(val reason: String) : Exception("invalid_sms_rule_spec: $reason")

    private val forbiddenBodyKeys = setOf("body", "rawBody", "messageBody", "rawText", "message")

    /** Legal lifecycle transitions used for rule status changes. */
    private val allowedTransitions: Map<SmsRuleStatus, Set<SmsRuleStatus>> = mapOf(
        SmsRuleStatus.proposed to setOf(SmsRuleStatus.approved, SmsRuleStatus.deleted, SmsRuleStatus.failed),
        SmsRuleStatus.approved to setOf(SmsRuleStatus.active, SmsRuleStatus.deleted, SmsRuleStatus.failed),
        SmsRuleStatus.active to setOf(SmsRuleStatus.paused, SmsRuleStatus.deleted, SmsRuleStatus.failed),
        SmsRuleStatus.paused to setOf(SmsRuleStatus.active, SmsRuleStatus.deleted, SmsRuleStatus.failed),
        SmsRuleStatus.failed to setOf(SmsRuleStatus.deleted),
        SmsRuleStatus.deleted to emptySet(),
    )

    fun validateStatusTransition(from: SmsRuleStatus, to: SmsRuleStatus): Boolean =
        from == to || to in (allowedTransitions[from] ?: emptySet())

    /** Validate rule spec without JSON round-trip. */
    fun validate(rule: SmsRuleSpec): SmsRuleSpec {
        if (rule.ruleId.isBlank()) throw InvalidSpecException("ruleId is required")
        if (rule.name.isBlank()) throw InvalidSpecException("name is required")
        if (rule.version < CURRENT_VERSION) throw InvalidSpecException("unsupported version ${rule.version}")
        if (rule.senderCondition.value.isBlank()) throw InvalidSpecException("senderCondition.value is required")
        rule.contentConditions.forEach { validateCondition(it) }
        rule.actions.forEach { validateAction(it) }
        rule.schedule?.let { validateSchedule(it) }
        return rule
    }

    private fun validateCondition(c: SmsContentCondition) {
        when (c) {
            is SmsContentCondition.Keyword -> {
                if (c.value.isBlank()) throw InvalidSpecException("keyword value required")
            }
            is SmsContentCondition.SemanticIntent -> {
                if (c.confidenceThreshold < 0f || c.confidenceThreshold > 1f) throw InvalidSpecException("confidenceThreshold out of range")
            }
            is SmsContentCondition.MinimumDiscount -> {
                if (c.percent !in 0..100) throw InvalidSpecException("discount percent out of range")
            }
            is SmsContentCondition.MaximumDiscount -> {
                if (c.percent !in 0..100) throw InvalidSpecException("discount percent out of range")
            }
            is SmsContentCondition.ExpirationWindow -> {
                if (c.days <= 0 || c.days > 365) throw InvalidSpecException("expiration window out of range")
            }
            is SmsContentCondition.CurrencyThreshold -> {
                if (c.amount < 0) throw InvalidSpecException("amount must be non-negative")
            }
            is SmsContentCondition.ContainsUrl,
            is SmsContentCondition.ContainsPromoCode -> {
                // Boolean presence conditions carry nothing further to validate.
            }
        }
    }

    private fun validateAction(a: SmsAction) {
        when (a) {
            is SmsAction.NotifyUser -> {
                if (a.channelId.isBlank()) throw InvalidSpecException("notify channel required")
            }
            is SmsAction.CreatePlannerProposal -> {
                if (a.proposalSummary.isBlank()) throw InvalidSpecException("proposal summary required")
            }
            is SmsAction.CreateReminder -> {
                if (a.title.isBlank()) throw InvalidSpecException("reminder title required")
                if (a.atEpochMs <= 0) throw InvalidSpecException("reminder time required")
                if (a.timezone.isBlank()) throw InvalidSpecException("reminder timezone required")
            }
        }
    }

    private fun validateSchedule(s: SmsSchedule) {
        s.activeWindows.forEach { w ->
            if (w.startMinutesOfDay !in 0..1439 || w.endMinutesOfDay !in 0..1439) throw InvalidSpecException("window minutes out of range")
        }
        s.quietHours?.let { q ->
            if (q.startMinutesOfDay !in 0..1439 || q.endMinutesOfDay !in 0..1439) throw InvalidSpecException("quiet hours out of range")
        }
    }

    /** Encode + validate into wire JSON. Throws InvalidSpecException on invalid input. */
    fun encode(rule: SmsRuleSpec): String {
        validate(rule)
        return json.encodeToString(rule.toDto())
    }

    /** Decode wire JSON + validate before returning. Throws InvalidSpecException on any failure. */
    fun decode(specJson: String): SmsRuleSpec {
        if (specJson.isBlank()) throw InvalidSpecException("empty spec json")
        val root = json.parseToJsonElement(specJson).jsonObject
        forbidRawBodyIn(root["contentConditions"])
        forbidRawBodyIn(root["actions"])
        val dto = try {
            json.decodeFromString(SmsRuleSpecDto.serializer(), specJson)
        } catch (e: Exception) {
            throw InvalidSpecException("unparseable spec")
        }
        val rule = dto.toDomain()
        validate(rule)
        return rule
    }

    /** Reject any occurrence of a raw-body-ish key inside conditions/actions JSON nodes. */
    private fun forbidRawBodyIn(node: JsonElement?) {
        fun walk(el: JsonElement) {
            when (el) {
                is JsonObject -> {
                    for ((key, value) in el) {
                        if (key.lowercase() in forbiddenBodyKeys) {
                            throw InvalidSpecException("forbidden key '$key' in conditions/actions")
                        }
                        walk(value)
                    }
                }
                is JsonArray -> el.forEach { walk(it) }
                else -> {}
            }
        }
        if (node != null) walk(node)
    }

    // ---- domain -> DTO -------------------------------------------------------

    private fun SmsRuleSpec.toDto(): SmsRuleSpecDto = SmsRuleSpecDto(
        ruleId = ruleId,
        name = name,
        status = status.name,
        senderCondition = SmsSenderConditionDto(value = senderCondition.value, alias = senderCondition.alias),
        contentConditions = contentConditions.map { it.toDto() },
        schedule = schedule?.toDto(),
        actions = actions.map { it.toDto() },
        executionLocation = executionLocation,
        version = version,
    )

    private fun SmsContentCondition.toDto(): SmsContentConditionDto = when (this) {
        is SmsContentCondition.Keyword ->
            SmsContentConditionDto(type = "keyword", value = value, isNormalized = isNormalized)
        is SmsContentCondition.SemanticIntent ->
            SmsContentConditionDto(type = "semantic_intent", intentType = intentType.name, confidenceThreshold = confidenceThreshold)
        is SmsContentCondition.MinimumDiscount -> SmsContentConditionDto(type = "minimum_discount", percent = percent)
        is SmsContentCondition.MaximumDiscount -> SmsContentConditionDto(type = "maximum_discount", percent = percent)
        is SmsContentCondition.ExpirationWindow ->
            SmsContentConditionDto(type = "expiration_window", days = days, fromReceipt = fromReceipt)
        is SmsContentCondition.CurrencyThreshold ->
            SmsContentConditionDto(type = "currency_threshold", amount = amount, comparator = comparator.name)
        is SmsContentCondition.ContainsUrl -> SmsContentConditionDto(type = "contains_url", expected = expected)
        is SmsContentCondition.ContainsPromoCode -> SmsContentConditionDto(type = "contains_promo_code", expected = expected)
    }

    private fun SmsAction.toDto(): SmsActionDto = when (this) {
        is SmsAction.NotifyUser ->
            SmsActionDto(type = "notify_user", channelId = channelId, importance = importance)
        is SmsAction.CreatePlannerProposal ->
            SmsActionDto(type = "create_planner_proposal", proposalSummary = proposalSummary)
        is SmsAction.CreateReminder ->
            SmsActionDto(type = "create_reminder", title = title, atEpochMs = atEpochMs, timezone = timezone)
    }

    private fun SmsSchedule.toDto(): SmsScheduleDto =
        SmsScheduleDto(
            activeWindows = activeWindows.map { SmsActiveWindowDto(it.dayOfWeek, it.startMinutesOfDay, it.endMinutesOfDay) },
            quietHours = quietHours?.let { SmsQuietHoursDto(it.startMinutesOfDay, it.endMinutesOfDay) },
        )

    // ---- DTO -> domain -------------------------------------------------------

    private fun SmsRuleSpecDto.toDomain(): SmsRuleSpec = SmsRuleSpec(
        ruleId = requireNonBlank(ruleId, "ruleId"),
        name = requireNonBlank(name, "name"),
        status = statusOrThrow(status),
        senderCondition = SmsSenderCondition(
            value = requireNonBlank(senderCondition?.value, "senderCondition.value"),
            alias = senderCondition?.alias,
        ),
        contentConditions = contentConditions.map { it.toDomain() },
        schedule = schedule?.toDomain(),
        actions = actions.map { it.toDomain() },
        executionLocation = executionLocation,
        version = version,
    )

    private fun SmsContentConditionDto.toDomain(): SmsContentCondition = when (type) {
        "keyword" -> SmsContentCondition.Keyword(requireNonBlank(value, "keyword value"), isNormalized ?: false)
        "semantic_intent" -> SmsContentCondition.SemanticIntent(intentOrThrow(intentType), confidenceThreshold ?: 0.7f)
        "minimum_discount" -> SmsContentCondition.MinimumDiscount(requireNonNull(percent, "percent"))
        "maximum_discount" -> SmsContentCondition.MaximumDiscount(requireNonNull(percent, "percent"))
        "expiration_window" -> SmsContentCondition.ExpirationWindow(requireNonNull(days, "days"), fromReceipt ?: true)
        "currency_threshold" -> SmsContentCondition.CurrencyThreshold(requireNonNull(amount, "amount"), comparatorOrThrow(comparator))
        "contains_url" -> SmsContentCondition.ContainsUrl(expected ?: true)
        "contains_promo_code" -> SmsContentCondition.ContainsPromoCode(expected ?: true)
        else -> throw InvalidSpecException("unknown condition type '$type'")
    }

    private fun SmsActionDto.toDomain(): SmsAction = when (type) {
        "notify_user" -> SmsAction.NotifyUser(channelId ?: "sms_monitoring_default", importance ?: "default")
        "create_planner_proposal" -> SmsAction.CreatePlannerProposal(requireNonBlank(proposalSummary, "proposalSummary"))
        "create_reminder" -> SmsAction.CreateReminder(
            requireNonBlank(title, "title"),
            requireNonNull(atEpochMs, "atEpochMs"),
            requireNonBlank(timezone, "timezone")
        )
        else -> throw InvalidSpecException("unknown action type '$type'")
    }

    private fun SmsScheduleDto.toDomain(): SmsSchedule =
        SmsSchedule(
            activeWindows = activeWindows.map { SmsActiveWindow(it.dayOfWeek, it.startMinutesOfDay, it.endMinutesOfDay) },
            quietHours = quietHours?.let { SmsQuietHours(it.startMinutesOfDay, it.endMinutesOfDay) },
        )

    private fun requireNonBlank(s: String?, field: String): String {
        if (s.isNullOrBlank()) throw InvalidSpecException("missing required field '$field'")
        return s
    }
    private fun <T : Any> requireNonNull(t: T?, field: String): T {
        if (t == null) throw InvalidSpecException("missing required field '$field'")
        return t
    }

    /** Best-effort decode for read paths (e.g. quiet-hours lookup); null on any invalid spec. */
    fun decodeOrNull(specJson: String?): SmsRuleSpec? = try {
        if (specJson.isNullOrBlank()) null else decode(specJson)
    } catch (_: InvalidSpecException) {
        null
    }
    private fun statusOrThrow(s: String): SmsRuleStatus =
        SmsRuleStatus.entries.firstOrNull { it.name == s } ?: throw InvalidSpecException("unknown status '$s'")
    private fun intentOrThrow(s: String?): SmsSemanticIntent =
        SmsSemanticIntent.entries.firstOrNull { s != null && it.name == s } ?: throw InvalidSpecException("unknown intent '$s'")
    private fun comparatorOrThrow(s: String?): SmsCurrencyComparator =
        SmsCurrencyComparator.entries.firstOrNull { s != null && it.name == s } ?: throw InvalidSpecException("unknown comparator '$s'")

    // ---- wire DTOs ----------------------------------------------------------

    @Serializable
    private data class SmsRuleSpecDto(
        val ruleId: String,
        val name: String,
        val status: String = "proposed",
        val senderCondition: SmsSenderConditionDto? = null,
        val contentConditions: List<SmsContentConditionDto> = emptyList(),
        val schedule: SmsScheduleDto? = null,
        val actions: List<SmsActionDto> = emptyList(),
        val executionLocation: String = "device",
        val version: Int = 1,
    )

    @Serializable
    private data class SmsSenderConditionDto(val value: String, val alias: String? = null)

    @Serializable
    private data class SmsContentConditionDto(
        val type: String,
        val value: String? = null,
        val isNormalized: Boolean? = null,
        val intentType: String? = null,
        val confidenceThreshold: Float? = null,
        val percent: Int? = null,
        val days: Int? = null,
        val fromReceipt: Boolean? = null,
        val amount: Double? = null,
        val comparator: String? = null,
        val expected: Boolean? = null,
    )

    @Serializable
    private data class SmsActionDto(
        val type: String,
        val channelId: String? = null,
        val importance: String? = null,
        val proposalSummary: String? = null,
        val title: String? = null,
        val atEpochMs: Long? = null,
        val timezone: String? = null,
    )

    @Serializable
    private data class SmsScheduleDto(
        val activeWindows: List<SmsActiveWindowDto> = emptyList(),
        val quietHours: SmsQuietHoursDto? = null,
    )

    @Serializable
    private data class SmsActiveWindowDto(
        val dayOfWeek: Int? = null,
        val startMinutesOfDay: Int = 0,
        val endMinutesOfDay: Int = 1439,
    )

    @Serializable
    private data class SmsQuietHoursDto(val startMinutesOfDay: Int = 0, val endMinutesOfDay: Int = 0)
}
