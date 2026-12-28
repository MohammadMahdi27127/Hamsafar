package app.hamsafar.android.feature.sms

import android.content.Context
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * Local orchestration behind the SMS UI. It is deliberately thin: it reads
 * sanitized records from the local store and drives the rule lifecycle through
 * the same validation the Central Agent tools use ([SmsRuleCodec]).
 *
 * Everything here is on-device; no method performs a network call and no method
 * accepts or exposes a raw SMS body.
 */
class SmsMonitoringController(
    private val dependencies: SmsDependencies,
    private val context: Context? = null,
    private val clockMs: () -> Long = dependencies.clockMs,
) {
    private val store: SmsLocalStore get() = dependencies.store()

    fun isMonitoringEnabled(): Boolean = context?.let { SmsMonitoringPreferences.isEnabled(it, dependencies.currentOwnerKey()) } ?: false

    fun setMonitoringEnabled(enabled: Boolean) {
        context?.let {
            SmsMonitoringPreferences.setEnabled(it, dependencies.currentOwnerKey(), enabled)
            if (enabled) scheduleRecovery() else SmsScheduler.cancelOwnerWork(it, dependencies.currentOwnerKey())
        }
    }

    /** Rules for the management screen (newest first), optionally filtered. */
    suspend fun rules(status: SmsRuleStatus? = null): List<SmsRuleRecord> =
        store.allRules()
            .filter { status == null || it.status == status.name }
            .sortedByDescending { it.updatedAtEpochMs }

    suspend fun recentMatches(limit: Int = 50): List<SmsMatchRecord> = store.recentMatches(limit)
    suspend fun importantMessages(limit: Int = 50): List<SmsImportantMessage> = store.importantMessages(limit)
    /** Reactive important-message stream; the UI collects it lifecycle-safely. */
    fun importantMessagesFlow(limit: Int = 50): Flow<List<SmsImportantMessage>> =
        store.importantMessagesFlow(limit)
    suspend fun importantCount(): Int = store.importantCount()
    suspend fun markImportantRead(id: String) = store.markAnalysisRead(id)
    suspend fun markImportantUnread(id: String) = store.markAnalysisRead(id, false)
    suspend fun dismissImportant(id: String) = store.dismissAnalysis(id)

    suspend fun matchesForRule(ruleId: String, limit: Int = 50): List<SmsMatchRecord> =
        store.matchesForRule(ruleId, limit)

    suspend fun executionsForRule(ruleId: String, limit: Int = 50): List<SmsRuleExecutionRecord> =
        store.executionsForRule(ruleId, limit)

    suspend fun pendingProposals(): List<SmsPendingProposalRecord> = store.pendingProposals()

    suspend fun feedbackForMatch(matchId: String): SmsFeedbackRecord? = store.feedbackForMatch(matchId)

    /** Last execution outcome for a rule, if any (for the details screen). */
    suspend fun lastExecution(ruleId: String): SmsRuleExecutionRecord? = store.executionsForRule(ruleId, 1).firstOrNull()

    // ---- lifecycle -------------------------------------------------------------

    /** proposed → approved (records approval time; does not yet activate). */
    suspend fun approveRule(ruleId: String): Boolean = transition(ruleId, SmsRuleStatus.approved) { rule ->
        rule.copy(approvedAtEpochMs = clockMs())
    }

    /** approved → active (starts local monitoring). */
    suspend fun activateRule(ruleId: String): Boolean = transition(ruleId, SmsRuleStatus.active)

    /** active/approved → paused. */
    suspend fun pauseRule(ruleId: String): Boolean = transition(ruleId, SmsRuleStatus.paused)

    /** paused → active. */
    suspend fun resumeRule(ruleId: String): Boolean = transition(ruleId, SmsRuleStatus.active)

    /** any non-deleted → deleted. Idempotent. */
    suspend fun deleteRule(ruleId: String): Boolean = transition(ruleId, SmsRuleStatus.deleted)

    /** Approve a pending local proposal (the Planner handoff itself is not wired here). */
    suspend fun approveProposal(proposalId: String): Boolean {
        val proposal = store.pendingProposalById(proposalId) ?: return false
        if (proposal.status != "pending") return false
        store.updateProposalStatus(proposalId, "approved", clockMs())
        return true
    }

    suspend fun rejectProposal(proposalId: String): Boolean {
        val proposal = store.pendingProposalById(proposalId) ?: return false
        if (proposal.status != "pending") return false
        store.updateProposalStatus(proposalId, "rejected", clockMs())
        return true
    }

    /** Record user feedback for a match (the local Learning-Memory input). */
    suspend fun submitFeedback(matchId: String, feedbackType: String, note: String?): Boolean {
        val match = store.matchById(matchId) ?: return false
        val useful = when (feedbackType) {
            "useful" -> true
            "not_relevant" -> false
            else -> null
        }
        store.insertFeedback(
            SmsFeedbackRecord(
                id = UUID.randomUUID().toString(),
                matchId = matchId,
                ruleId = match.ruleId,
                feedbackType = feedbackType,
                feedbackNote = note,
                createdAtEpochMs = clockMs(),
            ),
        )
        store.updateMatchFeedback(matchId, useful, note)
        return true
    }

    // ---- privacy ---------------------------------------------------------------

    /** Delete every stored raw body (user-triggered privacy action). */
    suspend fun purgeRawBodies(): Int = store.purgeAllRaw()

    /** Schedule recovery for deferred/retryable deliveries (e.g. after permission grant). */
    fun scheduleRecovery() {
        context?.let { SmsScheduler.enqueueRecovery(it, dependencies.currentOwnerKey()) }
    }

    /** Delete all SMS-derived data (raw + rules + matches + proposals + feedback + notifications). */
    suspend fun purgeAll(): Int {
        val ownerKey = dependencies.currentOwnerKey()
        context?.let { SmsScheduler.cancelOwnerWork(it, ownerKey) }
        val count = store.purgeAllSmsData()
        context?.let { dependencies.notifier(it).dismissAllSmsNotifications() }
        return count
    }

    // ---- internals -------------------------------------------------------------

    private suspend fun transition(
        ruleId: String,
        target: SmsRuleStatus,
        mutate: (SmsRuleRecord) -> SmsRuleRecord = { it },
    ): Boolean {
        val rule = store.ruleById(ruleId) ?: return false
        val from = SmsRuleStatus.entries.firstOrNull { it.name == rule.status } ?: return false
        if (from == target) return true // idempotent
        if (from == SmsRuleStatus.deleted && target != SmsRuleStatus.deleted) return false
        if (!SmsRuleCodec.validateStatusTransition(from, target)) return false

        val updated = mutate(rule).copy(status = target.name, updatedAtEpochMs = clockMs())
        store.upsertRule(
            updated.copy(
                specJson = reencodeSpec(updated.specJson, rule.ruleId, target) ?: updated.specJson,
            ),
        )
        // A rule lifecycle change (approve / activate / pause / resume / delete)
        // is the moment backend-issued rule changes must reach the device. Pull
        // immediately through the existing recovery worker rather than waiting
        // for the next periodic recovery. Offline is safe: the worker retries,
        // so the change stays eventually consistent instead of being dropped.
        requestRuleSync()
        return true
    }

    /**
     * Best-effort, prompt SMS-rule synchronization using the existing recovery
     * mechanism (no new worker/queue). Runs only when a [Context] is available;
     * a transient failure leaves the approved rule intact on the backend and is
     * retried by the worker's backoff.
     */
    private fun requestRuleSync() {
        val ctx = context ?: return
        SmsScheduler.enqueueRecovery(ctx, dependencies.currentOwnerKey())
    }

    /** Keep the embedded spec status consistent with the row status when parseable. */
    private fun reencodeSpec(specJson: String, ruleId: String, status: SmsRuleStatus): String? =
        runCatching {
            val spec = SmsRuleCodec.decode(specJson)
            SmsRuleCodec.encode(spec.copy(ruleId = ruleId, status = status))
        }.getOrNull()
}
