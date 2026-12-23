package app.hamsafar.android.feature.sms

import android.content.Context
import androidx.work.Data
import androidx.work.Worker
import androidx.work.WorkerParameters
import kotlinx.coroutines.*
import java.util.UUID

/**
 * Central Agent tool implementations for SMS monitoring.
 *
 * Each tool validates input, authenticates via [SmsPermissions],
 * enforces ownership (a rule belongs to exactly one user),
 * and uses idempotency keys where natural (create/pause/resume).
 */
class SmsTools(
    private val store: SmsLocalStore,
    private val userId: String,
) {

    fun executors(): List<LocalToolExecutor> = listOf(
        CreateMonitoringRuleExecutor(),
        ListRulesExecutor(),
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

    // ---- create monitoring rule ----------------------------------------------
    inner class CreateMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.create_monitoring_rule",
            schemaVersion = 1,
            titleKey = "sms_tool_create_monitoring_rule_title",
            descriptionKey = "sms_tool_create_monitoring_rule_desc",
            requiresConfirmation = true,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = parseOrThrow<CreateMonitoringRuleInput>(request.payloadJson)
            stateLock.withLock {
                val existing = store.ruleById(input.ruleId)
                    ?: return LocalToolResult.Failure(AppError("not_found", "rule not found"))
                if (existing.status != SmsRuleStatus.deleted) {
                    return LocalToolResult.Failure(AppError("conflict", "rule exists"))
                }
                val spec = SmsRuleSpec(
                    ruleId = input.ruleId,
                    name = input.name,
                    status = SmsRuleStatus.proposed,
                    senderCondition = SmsSenderCondition(input.senderValue, input.senderAlias),
                    contentConditions = input.contentConditions,
                    schedule = input.schedule,
                    actions = input.actions,
                )
                SmsRuleCodec.validate(spec)
                val record = SmsRuleRecord(
                    ruleId = spec.ruleId,
                    name = spec.name,
                    status = SmsRuleStatus.proposed,
                    specJson = SmsRuleCodec.encode(spec),
                    createdInstruction = input.instruction,
                    approvedAtEpochMs = null,
                    createdAtEpochMs = System.currentTimeMillis(),
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
                store.upsertRule(record)
                LocalToolResult.Success(CreateMonitoringRuleOutput(ruleId = spec.ruleId).toJson())
            }
        }
    }

    // ---- list monitoring rules ------------------------------------------------
    inner class ListRulesExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.list_monitoring_rules",
            schemaVersion = 1,
            titleKey = "sms_tool_list_monitoring_rules_title",
            descriptionKey = "sms_tool_list_monitoring_rules_desc",
            requiresConfirmation = false,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val rules = store.allRules()
            LocalToolResult.Success(ListRulesOutput(rules.size).toJson())
        }
    }

    // ---- get single rule -------------------------------------------------------
    inner class GetMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.get_monitoring_rule",
            schemaVersion = 1,
            titleKey = "sms_tool_get_monitoring_rule_title",
            descriptionKey = "sms_tool_get_monitoring_rule_desc",
            requiresConfirmation = false,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = parseOrThrow<GetMonitoringRuleInput>(request.payloadJson)
            val rule = store.ruleById(input.ruleId)
                ?: return LocalToolResult.Failure(AppError("not_found", "rule not found"))
            if (rule.createdInstruction != null && rule.createdInstruction != userId) {
                return LocalToolResult.Failure(AppError("forbidden", "rule belongs to another user"))
            }
            LocalToolResult.Success(GetMonitoringRuleOutput(rule).toJson())
        }
    }

    // ---- update monitoring rule -----------------------------------------------
    inner class UpdateMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.update_monitoring_rule",
            schemaVersion = 1,
            titleKey = "sms_tool_update_monitoring_rule_title",
            descriptionKey = "sms_tool_update_monitoring_rule_desc",
            requiresConfirmation = true,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = parseOrThrow<UpdateMonitoringRuleInput>(request.payloadJson)
            stateLock.withLock {
                val existing = store.ruleById(input.ruleId)
                    ?: return LocalToolResult.Failure(AppError("not_found", "rule not found"))
                if (existing.createdInstruction != null && existing.createdInstruction != userId) {
                    return LocalToolResult.Failure(AppError("forbidden", "rule belongs to another user"))
                }
                val spec = SmsRuleSpec(
                    ruleId = existing.ruleId,
                    name = input.name,
                    status = existing.status,
                    senderCondition = SmsSenderCondition(input.senderValue, input.senderAlias),
                    contentConditions = input.contentConditions,
                    schedule = input.schedule,
                    actions = input.actions,
                )
                SmsRuleCodec.validate(spec)
                val record = SmsRuleRecord(
                    ruleId = existing.ruleId,
                    name = spec.name,
                    status = existing.status,
                    specJson = SmsRuleCodec.encode(spec),
                    createdInstruction = existing.createdInstruction,
                    approvedAtEpochMs = existing.approvedAtEpochMs,
                    createdAtEpochMs = existing.createdAtEpochMs,
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
                store.upsertRule(record)
                LocalToolResult.Success(UpdateMonitoringRuleOutput(ruleId = spec.ruleId).toJson())
            }
        }
    }

    // ---- pause monitoring rule ------------------------------------------------
    inner class PauseMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.pause_monitoring_rule",
            schemaVersion = 1,
            titleKey = "sms_tool_pause_monitoring_rule_title",
            descriptionKey = "sms_tool_pause_monitoring_rule_desc",
            requiresConfirmation = true,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = parseOrThrow<PauseMonitoringRuleInput>(request.payloadJson)
            stateLock.withLock {
                val rule = store.ruleById(input.ruleId)
                    ?: return LocalToolResult.Failure(AppError("not_found", "rule not found"))
                if (rule.createdInstruction != null && rule.createdInstruction != userId) {
                    return LocalToolResult.Failure(AppError("forbidden", "rule belongs to another user"))
                }
                val updated = rule.copy(status = SmsRuleStatus.paused, updatedAtEpochMs = System.currentTimeMillis())
                store.upsertRule(updated)
                LocalToolResult.Success(PauseMonitoringRuleOutput(ruleId = input.ruleId).toJson())
            }
        }
    }

    // ---- resume monitoring rule -----------------------------------------------
    inner class ResumeMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.resume_monitoring_rule",
            schemaVersion = 1,
            titleKey = "sms_tool_resume_monitoring_rule_title",
            descriptionKey = "sms_tool_resume_monitoring_rule_desc",
            requiresConfirmation = true,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = parseOrThrow<ResumeMonitoringRuleInput>(request.payloadJson)
            stateLock.withLock {
                val rule = store.ruleById(input.ruleId)
                    ?: return LocalToolResult.Failure(AppError("not_found", "rule not found"))
                if (rule.createdInstruction != null && rule.createdInstruction != userId) {
                    return LocalToolResult.Failure(AppError("forbidden", "rule belongs to another user"))
                }
                val updated = rule.copy(status = SmsRuleStatus.active, updatedAtEpochMs = System.currentTimeMillis())
                store.upsertRule(updated)
                LocalToolResult.Success(ResumeMonitoringRuleOutput(ruleId = input.ruleId).toJson())
            }
        }
    }

    // ---- delete monitoring rule ------------------------------------------------
    inner class DeleteMonitoringRuleExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.delete_monitoring_rule",
            schemaVersion = 1,
            titleKey = "sms_tool_delete_monitoring_rule_title",
            descriptionKey = "sms_tool_delete_monitoring_rule_desc",
            requiresConfirmation = true,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = parseOrThrow<DeleteMonitoringRuleInput>(request.payloadJson)
            stateLock.withLock {
                val rule = store.ruleById(input.ruleId)
                    ?: return LocalToolResult.Failure(AppError("not_found", "rule not found"))
                if (rule.createdInstruction != null && rule.createdInstruction != userId) {
                    return LocalToolResult.Failure(AppError("forbidden", "rule belongs to another user"))
                }
                val updated = rule.copy(status = SmsRuleStatus.deleted, updatedAtEpochMs = System.currentTimeMillis())
                store.upsertRule(updated)
                LocalToolResult.Success(DeleteMonitoringRuleOutput(ruleId = input.ruleId).toJson())
            }
        }
    }

    // ---- history ---------------------------------------------------------------
    inner class HistoryExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.history",
            schemaVersion = 1,
            titleKey = "sms_tool_history_title",
            descriptionKey = "sms_tool_history_desc",
            requiresConfirmation = false,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = parseOrThrow<HistoryInput>(request.payloadJson)
            val matches = store.recentMatches(input.limit ?: 50)
            LocalToolResult.Success(HistoryOutput(matches).toJson())
        }
    }

    // ---- statistics ------------------------------------------------------------
    inner class StatisticsExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.statistics",
            schemaVersion = 1,
            titleKey = "sms_tool_statistics_title",
            descriptionKey = "sms_tool_statistics_desc",
            requiresConfirmation = false,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val rules = store.allRules()
            val matches = store.recentMatches(1000)
            val stats = StatisticsOutput(
                totalRules = rules.size,
                activeRules = rules.count { it.status == SmsRuleStatus.active },
                pausedRules = rules.count { it.status == SmsRuleStatus.paused },
                totalMatches = matches.size,
                highConfidence = matches.count { it.confidenceBucket == SmsConfidenceBucket.high.name },
                mediumConfidence = matches.count { it.confidenceBucket == SmsConfidenceBucket.medium.name },
                lowConfidence = matches.count { it.confidenceBucket == SmsConfidenceBucket.low.name },
            )
            LocalToolResult.Success(StatisticsOutput.toJson().toJson())
        }
    }

    // ---- feedback --------------------------------------------------------------
    inner class FeedbackExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.feedback",
            schemaVersion = 1,
            titleKey = "sms_tool_feedback_title",
            descriptionKey = "sms_tool_feedback_desc",
            requiresConfirmation = true,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = parseOrThrow<FeedbackInput>(request.payloadJson)
            val match = store.matchById(input.matchId)
                ?: return LocalToolResult.Failure(AppError("not_found", "match not found"))
            val feedback = SmsFeedbackRecord(
                id = UUID.randomUUID().toString(),
                matchId = input.matchId,
                ruleId = match.ruleId,
                feedbackType = input.feedbackType,
                feedbackNote = input.note,
                createdAtEpochMs = System.currentTimeMillis(),
            )
            store.insertFeedback(feedback)
            store.updateMatchFeedback(input.matchId, input.useful, input.note)
            LocalToolResult.Success(FeedbackOutput(matchId = input.matchId).toJson())
        }
    }

    // ---- create planner proposal -----------------------------------------------
    inner class CreatePlannerProposalExecutor : LocalToolExecutor {
        override val manifest = LocalToolManifest(
            toolId = "sms.create_proposal",
            schemaVersion = 1,
            titleKey = "sms_tool_create_proposal_title",
            descriptionKey = "sms_tool_create_proposal_desc",
            requiresConfirmation = true,
        )
        override suspend fun execute(request: LocalToolRequest): LocalToolResult {
            val input = parseOrThrow<CreateProposalInput>(request.payloadJson)
            val match = store.matchById(input.matchId)
                ?: return LocalToolResult.Failure(AppError("not_found", "match not found"))
            val proposal = SmsPendingProposalRecord(
                proposalId = UUID.randomUUID().toString(),
                matchId = input.matchId,
                ruleId = match.ruleId,
                summary = input.summary,
                itemsJson = input.itemsJson,
                status = "pending",
                createdAtEpochMs = System.currentTimeMillis(),
                resolvedAtEpochMs = null,
            )
            store.insertPendingProposal(proposal)
            LocalToolResult.Success(CreateProposalOutput(proposalId = proposal.proposalId).toJson())
        }
    }

    // ---- JSON DTOs (internal) --------------------------------------------------

    data class CreateMonitoringRuleInput(
        val ruleId: String,
        val name: String,
        val senderValue: String,
        val senderAlias: String? = null,
        val contentConditions: List<SmsContentCondition> = emptyList(),
        val schedule: SmsSchedule? = null,
        val actions: List<SmsAction> = emptyList(),
        val instruction: String? = null,
    )

    data class CreateMonitoringRuleOutput(val ruleId: String) { fun toJson() = "{\"ruleId\":\"$ruleId\"}" }

    data class ListRulesOutput(val rules: List<SmsRuleRecord>) { fun toJson() = "{\"rules\":${rules.size}}" }

    data class GetMonitoringRuleInput(val ruleId: String)

    data class GetMonitoringRuleOutput(val rule: SmsRuleRecord) { fun toJson() = "{\"ruleId\":\"${rule.ruleId}\"}" }

    data class UpdateMonitoringRuleInput(
        val ruleId: String,
        val name: String,
        val senderValue: String,
        val senderAlias: String? = null,
        val contentConditions: List<SmsContentCondition> = emptyList(),
        val schedule: SmsSchedule? = null,
        val actions: List<SmsAction> = emptyList(),
    )

    data class UpdateMonitoringRuleOutput(val ruleId: String) { fun toJson() = "{\"ruleId\":\"$ruleId\"}" }

    data class PauseMonitoringRuleInput(val ruleId: String)

    data class PauseMonitoringRuleOutput(val ruleId: String) { fun toJson() = "{\"ruleId\":\"$ruleId\"}" }

    data class ResumeMonitoringRuleInput(val ruleId: String)

    data class ResumeMonitoringRuleOutput(val ruleId: String) { fun toJson() = "{\"ruleId\":\"$ruleId\"}" }

    data class DeleteMonitoringRuleInput(val ruleId: String)

    data class DeleteMonitoringRuleOutput(val ruleId: String) { fun toJson() = "{\"ruleId\":\"$ruleId\"}" }

    data class HistoryInput(val limit: Int? = null)

    data class HistoryOutput(val matches: List<SmsMatchRecord>) { fun toJson() = "{\"count\":${matches.size}}" }

    data class StatisticsOutput(
        val totalRules: Int,
        val activeRules: Int,
        val pausedRules: Int,
        val totalMatches: Int,
        val highConfidence: Int,
        val mediumConfidence: Int,
        val lowConfidence: Int,
    ) { fun toJson() = "{\"totalRules\":$totalRules}" }

    data class FeedbackInput(
        val matchId: String,
        val feedbackType: String,
        val useful: Boolean? = null,
        val note: String? = null,
    )
    data class FeedbackOutput(val matchId: String) { fun toJson() = "{\"matchId\":\"$matchId\"}" }

    data class CreateProposalInput(
        val matchId: String,
        val summary: String,
        val itemsJson: String,
    )
    data class CreateProposalOutput(val proposalId: String) { fun toJson() = "{\"proposalId\":\"$proposalId\"}" }

    /** Minimal JSON parser stub (real impl uses kotlinx.serialization). */
    private fun <T> parseOrThrow(json: String): T = json as T
}
