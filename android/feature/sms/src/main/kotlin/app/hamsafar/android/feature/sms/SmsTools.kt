package app.hamsafar.android.feature.sms

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.toolapi.LocalToolExecutor
import app.hamsafar.android.core.toolapi.LocalToolManifest
import app.hamsafar.android.core.toolapi.LocalToolRequest
import app.hamsafar.android.core.toolapi.LocalToolResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.util.UUID

/**
 * Central Agent tool implementations for SMS monitoring.
 *
 * These are the on-device executors behind the Central Agent's SMS tools
 * (`sms.*`); they are capabilities of the single Central Agent, never an
 * independent agent. Each tool:
 *  - validates its input (kotlinx.serialization, strict),
 *  - operates on rule specifications only — raw SMS bodies are never accepted,
 *  - is scoped to the store's authenticated owner ([SmsLocalStore] is
 *    userId-scoped), so cross-user access is structurally impossible,
 *  - enforces the rule lifecycle ([SmsRuleCodec.validateStatusTransition]),
 *  - is idempotent where required (create/approve/pause/resume),
 *  - returns meaningful structured JSON.
 *
 * Android runs these locally; :core:tool-runtime owns permission + confirmation
 * gating before [execute] is ever reached. No implementation here performs any
 * network call.
 */
class SmsTools(
    private val store: SmsLocalStore,
) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Serializes lifecycle mutations so concurrent commands cannot interleave. */
    private val stateLock = Mutex()

    fun executors(): List<LocalToolExecutor> = listOf(
        CreateMonitoringRuleExecutor(),
        ListMonitoringRulesExecutor(),
        GetMonitoringRuleExecutor(),
        UpdateMonitoringRuleExecutor(),
        PauseMonitoringRuleExecutor(),
        ResumeMonitoringRuleExecutor(),
        DeleteMonitoringRuleExecutor(),
        HistoryExecutor(),
        StatisticsExecutor(),
        FeedbackExecutor(),
        CreatePlannerProposalExecutor(),
    )

    // ---- create_sms_monitoring_rule -------------------------------------------
    inner class CreateMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.create_monitoring_rule",
            title = "sms_tool_create_monitoring_rule_title",
            description = "sms_tool_create_monitoring_rule_desc",
            confirmation = true,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = decodeOrFail<CreateMonitoringRuleInput>(request.payloadJson) ?: return invalidInput()
            val spec = runCatching { SmsRuleCodec.decode(input.specJson) }
                .getOrElse { return LocalToolResult.Failure(AppError("invalid_spec", "rule specification is invalid")) }

            return stateLock.withLock {
                val existing = store.ruleById(spec.ruleId)
                if (existing != null) {
                    // Idempotent create: an identical re-delivery of the same
                    // command (same ruleId + spec) succeeds without changes.
                    return when {
                        existing.status == SmsRuleStatus.deleted.name ->
                            LocalToolResult.Failure(AppError("conflict", "rule was deleted"))
                        existing.specJson == SmsRuleCodec.encode(spec) ->
                            LocalToolResult.Success(json.encodeToString(CreateRuleOutput(ruleId = spec.ruleId, status = existing.status)))
                        else -> LocalToolResult.Failure(AppError("conflict", "rule id already exists with a different specification"))
                    }
                }
                val now = System.currentTimeMillis()
                store.upsertRule(
                    SmsRuleRecord(
                        ruleId = spec.ruleId,
                        name = spec.name,
                        status = SmsRuleStatus.proposed.name,
                        specJson = SmsRuleCodec.encode(spec.copy(status = SmsRuleStatus.proposed)),
                        version = SmsRuleCodec.CURRENT_VERSION,
                        createdInstruction = input.instruction,
                        approvedAtEpochMs = null,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now,
                    ),
                )
                LocalToolResult.Success(json.encodeToString(CreateRuleOutput(ruleId = spec.ruleId, status = SmsRuleStatus.proposed.name)))
            }
        }
    }

    // ---- list_sms_monitoring_rules --------------------------------------------
    inner class ListMonitoringRulesExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.list_monitoring_rules",
            title = "sms_tool_list_monitoring_rules_title",
            description = "sms_tool_list_monitoring_rules_desc",
            confirmation = false,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = decodeOrFail<ListRulesInput>(request.payloadJson) ?: ListRulesInput()
            val rules = store.allRules()
                .filter { !input.onlyActive || it.status == SmsRuleStatus.active.name }
            return LocalToolResult.Success(
                json.encodeToString(
                    ListRulesOutput(
                        rules = rules.map {
                            RuleSummaryDto(it.ruleId, it.name, it.status, it.createdAtEpochMs, it.updatedAtEpochMs)
                        },
                    ),
                ),
            )
        }
    }

    // ---- get_sms_monitoring_rule ----------------------------------------------
    inner class GetMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.get_monitoring_rule",
            title = "sms_tool_get_monitoring_rule_title",
            description = "sms_tool_get_monitoring_rule_desc",
            confirmation = false,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = decodeOrFail<RuleIdInput>(request.payloadJson) ?: return invalidInput()
            val rule = store.ruleById(input.ruleId) ?: return notFound()
            val extractionCount = store.matchesForRule(rule.ruleId, MAX_COUNT).size
            val body = buildMap<String, kotlinx.serialization.json.JsonElement> {
                put("ruleId", JsonPrimitive(rule.ruleId))
                put("name", JsonPrimitive(rule.name))
                put("status", JsonPrimitive(rule.status))
                put("version", JsonPrimitive(rule.version))
                put("matchCount", JsonPrimitive(extractionCount))
                put("createdAtEpochMs", JsonPrimitive(rule.createdAtEpochMs))
                put("updatedAtEpochMs", JsonPrimitive(rule.updatedAtEpochMs))
                put("approvedAtEpochMs", rule.approvedAtEpochMs?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
                put("spec", runCatching { json.parseToJsonElement(rule.specJson).jsonObject }.getOrElse { JsonObject(emptyMap()) })
            }
            return LocalToolResult.Success(JsonObject(body).toString())
        }
    }

    // ---- update_sms_monitoring_rule -------------------------------------------
    inner class UpdateMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.update_monitoring_rule",
            title = "sms_tool_update_monitoring_rule_title",
            description = "sms_tool_update_monitoring_rule_desc",
            confirmation = true,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = decodeOrFail<UpdateRuleInput>(request.payloadJson) ?: return invalidInput()
            val newSpec = runCatching { SmsRuleCodec.decode(input.specJson) }
                .getOrElse { return LocalToolResult.Failure(AppError("invalid_spec", "rule specification is invalid")) }

            return stateLock.withLock {
                val existing = store.ruleById(input.ruleId) ?: return notFound()
                if (existing.status == SmsRuleStatus.deleted.name) {
                    return LocalToolResult.Failure(AppError("conflict", "deleted rules cannot be updated"))
                }
                val status = statusOf(existing) ?: return corrupted()
                val now = System.currentTimeMillis()
                store.upsertRule(
                    existing.copy(
                        name = newSpec.name,
                        specJson = SmsRuleCodec.encode(newSpec.copy(ruleId = existing.ruleId, status = status)),
                        updatedAtEpochMs = now,
                    ),
                )
                LocalToolResult.Success(json.encodeToString(StatusOutput(ruleId = existing.ruleId, status = existing.status)))
            }
        }
    }

    // ---- pause_sms_monitoring_rule --------------------------------------------
    inner class PauseMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.pause_monitoring_rule",
            title = "sms_tool_pause_monitoring_rule_title",
            description = "sms_tool_pause_monitoring_rule_desc",
            confirmation = true,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = decodeOrFail<RuleIdInput>(request.payloadJson) ?: return invalidInput()
            return stateLock.withLock {
                val rule = store.ruleById(input.ruleId) ?: return notFound()
                val from = statusOf(rule) ?: return corrupted()
                if (from == SmsRuleStatus.paused) {
                    return LocalToolResult.Success(json.encodeToString(StatusOutput(rule.ruleId, SmsRuleStatus.paused.name)))
                }
                if (!SmsRuleCodec.validateStatusTransition(from, SmsRuleStatus.paused)) {
                    return LocalToolResult.Failure(AppError("invalid_transition", "cannot pause a ${rule.status} rule"))
                }
                store.upsertRule(rule.copy(status = SmsRuleStatus.paused.name, updatedAtEpochMs = System.currentTimeMillis()))
                LocalToolResult.Success(json.encodeToString(StatusOutput(rule.ruleId, SmsRuleStatus.paused.name)))
            }
        }
    }

    // ---- resume_sms_monitoring_rule -------------------------------------------
    inner class ResumeMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.resume_monitoring_rule",
            title = "sms_tool_resume_monitoring_rule_title",
            description = "sms_tool_resume_monitoring_rule_desc",
            confirmation = true,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = decodeOrFail<RuleIdInput>(request.payloadJson) ?: return invalidInput()
            return stateLock.withLock {
                val rule = store.ruleById(input.ruleId) ?: return notFound()
                // A deleted rule can never be reactivated by a stale command.
                if (rule.status == SmsRuleStatus.deleted.name) {
                    return LocalToolResult.Failure(AppError("conflict", "deleted rules cannot be reactivated"))
                }
                val from = statusOf(rule) ?: return corrupted()
                if (!SmsRuleCodec.validateStatusTransition(from, SmsRuleStatus.active)) {
                    return LocalToolResult.Failure(AppError("invalid_transition", "cannot activate a ${rule.status} rule"))
                }
                store.upsertRule(rule.copy(status = SmsRuleStatus.active.name, updatedAtEpochMs = System.currentTimeMillis()))
                LocalToolResult.Success(json.encodeToString(StatusOutput(rule.ruleId, SmsRuleStatus.active.name)))
            }
        }
    }

    // ---- delete_sms_monitoring_rule -------------------------------------------
    inner class DeleteMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.delete_monitoring_rule",
            title = "sms_tool_delete_monitoring_rule_title",
            description = "sms_tool_delete_monitoring_rule_desc",
            confirmation = true,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = decodeOrFail<RuleIdInput>(request.payloadJson) ?: return invalidInput()
            return stateLock.withLock {
                val rule = store.ruleById(input.ruleId)
                // Idempotent: deleting an already-deleted rule is a success.
                if (rule == null || rule.status == SmsRuleStatus.deleted.name) {
                    return LocalToolResult.Success(json.encodeToString(StatusOutput(input.ruleId, SmsRuleStatus.deleted.name)))
                }
                store.upsertRule(rule.copy(status = SmsRuleStatus.deleted.name, updatedAtEpochMs = System.currentTimeMillis()))
                LocalToolResult.Success(json.encodeToString(StatusOutput(input.ruleId, SmsRuleStatus.deleted.name)))
            }
        }
    }

    // ---- get_sms_monitoring_history -------------------------------------------
    inner class HistoryExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.history",
            title = "sms_tool_history_title",
            description = "sms_tool_history_desc",
            confirmation = false,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = decodeOrFail<HistoryInput>(request.payloadJson) ?: HistoryInput()
            val limit = (input.limit ?: DEFAULT_HISTORY_LIMIT).coerceIn(1, MAX_COUNT)
            val matches = if (input.ruleId != null) store.matchesForRule(input.ruleId, limit) else store.recentMatches(limit)
            return LocalToolResult.Success(
                json.encodeToString(
                    HistoryOutput(
                        matches = matches.map {
                            MatchSummaryDto(
                                matchId = it.matchId,
                                ruleId = it.ruleId,
                                senderLabel = it.senderLabel,
                                matchedAtEpochMs = it.matchedAtEpochMs,
                                confidenceBucket = it.confidenceBucket,
                                confidenceScore = it.confidenceScore,
                                feedbackUseful = it.feedbackUseful,
                                extractionJson = it.extractionJson,
                            )
                        },
                    ),
                ),
            )
        }
    }

    // ---- get_sms_monitoring_statistics ----------------------------------------
    inner class StatisticsExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.statistics",
            title = "sms_tool_statistics_title",
            description = "sms_tool_statistics_desc",
            confirmation = false,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val rules = store.allRules()
            val matches = store.recentMatches(MAX_COUNT)
            return LocalToolResult.Success(
                json.encodeToString(
                    StatisticsOutput(
                        totalRules = rules.size,
                        proposedRules = rules.count { it.status == SmsRuleStatus.proposed.name },
                        activeRules = rules.count { it.status == SmsRuleStatus.active.name },
                        pausedRules = rules.count { it.status == SmsRuleStatus.paused.name },
                        deletedRules = rules.count { it.status == SmsRuleStatus.deleted.name },
                        totalMatches = matches.size,
                        highConfidence = matches.count { it.confidenceBucket == SmsConfidenceBucket.high.name },
                        mediumConfidence = matches.count { it.confidenceBucket == SmsConfidenceBucket.medium.name },
                        lowConfidence = matches.count { it.confidenceBucket == SmsConfidenceBucket.low.name },
                        pendingProposals = store.pendingProposals().size,
                    ),
                ),
            )
        }
    }

    // ---- submit_sms_extraction_feedback ---------------------------------------
    inner class FeedbackExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.feedback",
            title = "sms_tool_feedback_title",
            description = "sms_tool_feedback_desc",
            confirmation = true,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = decodeOrFail<FeedbackInput>(request.payloadJson) ?: return invalidInput()
            if (input.feedbackType !in KNOWN_FEEDBACK_TYPES) {
                return LocalToolResult.Failure(AppError("invalid_input", "unknown feedbackType"))
            }
            val match = store.matchById(input.matchId) ?: return notFound()
            val useful = when (input.feedbackType) {
                "useful" -> true
                "not_relevant" -> false
                else -> input.useful
            }
            val now = System.currentTimeMillis()
            // The feedback record is the local Learning-Memory input. Outbound
            // synchronization to the backend Learning Memory service is not
            // implemented in this module (see the final report); nothing is sent
            // from here.
            store.insertFeedback(
                SmsFeedbackRecord(
                    id = UUID.randomUUID().toString(),
                    matchId = input.matchId,
                    ruleId = match.ruleId,
                    feedbackType = input.feedbackType,
                    feedbackNote = input.note,
                    createdAtEpochMs = now,
                ),
            )
            store.updateMatchFeedback(input.matchId, useful, input.note)
            return LocalToolResult.Success(json.encodeToString(StatusOutput(ruleId = match.ruleId, status = "feedback_recorded")))
        }
    }

    // ---- create_sms_planner_proposal ------------------------------------------
    inner class CreatePlannerProposalExecutor : LocalToolExecutor {
        override val manifest = manifest(
            id = "sms.create_proposal",
            title = "sms_tool_create_proposal_title",
            description = "sms_tool_create_proposal_desc",
            confirmation = true,
        )

        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = decodeOrFail<CreateProposalInput>(request.payloadJson) ?: return invalidInput()
            val match = store.matchById(input.matchId) ?: return notFound()
            val proposal = SmsPendingProposalRecord(
                proposalId = UUID.randomUUID().toString(),
                matchId = input.matchId,
                ruleId = match.ruleId,
                summary = input.summary,
                itemsJson = input.itemsJson ?: match.extractionJson,
                status = "pending",
                createdAtEpochMs = System.currentTimeMillis(),
                resolvedAtEpochMs = null,
            )
            store.insertPendingProposal(proposal)
            return LocalToolResult.Success(json.encodeToString(ProposalOutput(proposalId = proposal.proposalId, status = proposal.status)))
        }
    }

    // ---- helpers ---------------------------------------------------------------

    private fun manifest(id: String, title: String, description: String, confirmation: Boolean) =
        LocalToolManifest(
            toolId = id,
            schemaVersion = 1,
            titleKey = title,
            descriptionKey = description,
            requiresConfirmation = confirmation,
        )

    private inline fun <reified T> decodeOrFail(payloadJson: String): T? =
        try {
            if (payloadJson.isBlank()) json.decodeFromString("{}") else json.decodeFromString(payloadJson)
        } catch (_: Exception) {
            null
        }

    private fun statusOf(rule: SmsRuleRecord): SmsRuleStatus? =
        SmsRuleStatus.entries.firstOrNull { it.name == rule.status }

    private fun invalidInput() = LocalToolResult.Failure(AppError("invalid_input", "tool payload is not valid JSON for this tool"))
    private fun notFound() = LocalToolResult.Failure(AppError("not_found", "rule or match not found for this user"))
    private fun corrupted() = LocalToolResult.Failure(AppError("corrupted_state", "rule status is not a known lifecycle state"))

    // ---- input/output DTOs -----------------------------------------------------

    @Serializable
    data class CreateMonitoringRuleInput(
        /** Full, versioned SmsRuleSpec JSON produced by the Central Agent. */
        val specJson: String,
        val instruction: String? = null,
    )

    @Serializable
    data class ListRulesInput(val onlyActive: Boolean = false)

    @Serializable
    data class RuleIdInput(val ruleId: String)

    @Serializable
    data class UpdateRuleInput(val ruleId: String, val specJson: String)

    @Serializable
    data class HistoryInput(val ruleId: String? = null, val limit: Int? = null)

    @Serializable
    data class FeedbackInput(
        val matchId: String,
        val feedbackType: String,
        val useful: Boolean? = null,
        val note: String? = null,
    )

    @Serializable
    data class CreateProposalInput(
        val matchId: String,
        val summary: String,
        val itemsJson: String? = null,
    )

    @Serializable
    private data class CreateRuleOutput(val ruleId: String, val status: String)

    @Serializable
    private data class StatusOutput(val ruleId: String, val status: String)

    @Serializable
    private data class ProposalOutput(val proposalId: String, val status: String)

    @Serializable
    private data class RuleSummaryDto(
        val ruleId: String,
        val name: String,
        val status: String,
        val createdAtEpochMs: Long,
        val updatedAtEpochMs: Long,
    )

    @Serializable
    private data class ListRulesOutput(val rules: List<RuleSummaryDto>)

    @Serializable
    private data class MatchSummaryDto(
        val matchId: String,
        val ruleId: String,
        val senderLabel: String,
        val matchedAtEpochMs: Long,
        val confidenceBucket: String,
        val confidenceScore: Float,
        val feedbackUseful: Boolean?,
        val extractionJson: String,
    )

    @Serializable
    private data class HistoryOutput(val matches: List<MatchSummaryDto>)

    @Serializable
    private data class StatisticsOutput(
        val totalRules: Int,
        val proposedRules: Int,
        val activeRules: Int,
        val pausedRules: Int,
        val deletedRules: Int,
        val totalMatches: Int,
        val highConfidence: Int,
        val mediumConfidence: Int,
        val lowConfidence: Int,
        val pendingProposals: Int,
    )

    private companion object {
        const val MAX_COUNT = 1000
        const val DEFAULT_HISTORY_LIMIT = 50
        val KNOWN_FEEDBACK_TYPES = setOf(
            "useful", "not_relevant", "wrong_sender", "wrong_classification", "threshold_correction",
        )
    }
}
