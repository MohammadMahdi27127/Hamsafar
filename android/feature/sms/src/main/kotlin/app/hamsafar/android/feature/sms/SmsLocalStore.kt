package app.hamsafar.android.feature.sms

import kotlinx.coroutines.flow.Flow

/**
 * Local-only persistence boundary for the SMS monitoring feature. All
 * implementations are device-local (Room). No implementation of this
 * interface may transmit raw SMS content to any remote endpoint.
 *
 * Raw SMS bodies stored in `sms_messages` are subject to retention limits
 * (see `purgeExpiredRaw`); derived structured records (matches, proposals,
 * notifications, feedback) persist according to their own lifecycles.
 */
interface SmsLocalStore {

    // -- ingestion records --------------------------------------------------

    /** Insert a new incoming-message record; returns false if the fingerprint
     * already exists (duplicate broadcast / retry). */
    suspend fun insertIngestRecord(record: SmsIngestRecord): Boolean

    /** Mark an ingested message as processed (rule engine completed). */
    suspend fun markProcessed(recordId: String, processedAtEpochMs: Long)

    /** Atomically claim a pending record for processing (CAS); false if already claimed/finished. */
    suspend fun claimProcessing(recordId: String, maxAttempts: Int): Boolean

    /** Mark an ingested message as skipped (sensitive / filtered / permission revoked). */
    suspend fun markSkipped(recordId: String, reason: String)

    /** Mark for bounded retry after a transient worker failure. */
    suspend fun markRetryPending(recordId: String, reason: String)

    /** Mark processing permanently failed after bounded retries. */
    suspend fun markFailed(recordId: String, reason: String)

    /** Load records still pending processing (for process-death recovery). */
    suspend fun pendingRecords(limit: Int): List<SmsIngestRecord>

    /** Get a single record by id. */
    suspend fun recordById(id: String): SmsIngestRecord?

    /** Per-account purge generation captured by workers before writing. */
    suspend fun currentGeneration(): Long

    /** Move pre-auth local-only rows into this authenticated account once. */
    suspend fun reconcilePreAuthData(fromOwnerKey: String): Int

    // -- raw message retention ----------------------------------------------

    /** Update the raw body of a record (used for multipart reassembly). */
    suspend fun appendBodyPart(recordId: String, partIndex: Int, partCount: Int, part: String, receivedAtEpochMs: Long)

    /** Purge raw bodies older than [retentionMs]; returns the purged row count. */
    suspend fun purgeExpiredRaw(retentionMs: Long, nowEpochMs: Long): Int

    /** Delete every stored raw body (user-triggered purge). */
    suspend fun purgeAllRaw(): Int

    // -- rules ----------------------------------------------------------------

    /** Upsert a rule (approved activation or user edit); [ruleId] identity. */
    suspend fun upsertRule(rule: SmsRuleRecord)

    suspend fun ruleById(ruleId: String): SmsRuleRecord?

    /** Active (non-paused, non-deleted) rules, evaluation order. */
    suspend fun activeRules(): List<SmsRuleRecord>

    /** All rules including paused/deleted for the management UI. */
    suspend fun allRules(): List<SmsRuleRecord>

    suspend fun deleteRule(ruleId: String)

    /** Permanently remove the rule row (retention purge). */
    suspend fun hardDeleteRule(ruleId: String)

    // -- execution ------------------------------------------------------------

    suspend fun insertExecution(execution: SmsRuleExecutionRecord)

    /** Insert only if the account was not purged since [generation] was read. */
    suspend fun insertExecutionFenced(execution: SmsRuleExecutionRecord, generation: Long): Boolean

    suspend fun executionsForRule(ruleId: String, limit: Int): List<SmsRuleExecutionRecord>

    suspend fun recentExecutions(limit: Int): List<SmsRuleExecutionRecord>

    // -- matches ---------------------------------------------------------------

    suspend fun insertMatch(match: SmsMatchRecord)

    /** Insert only if the account was not purged since [generation] was read. */
    suspend fun insertMatchFenced(match: SmsMatchRecord, generation: Long): Boolean

    suspend fun matchById(matchId: String): SmsMatchRecord?

    suspend fun matchesForRule(ruleId: String, limit: Int): List<SmsMatchRecord>

    suspend fun recentMatches(limit: Int): List<SmsMatchRecord>

    suspend fun upsertAnalysis(analysis: SmsAnalysisRecord, generation: Long): Boolean
    suspend fun importantMessages(limit: Int = 50): List<SmsImportantMessage>
    /** Reactive variant of [importantMessages] for the Important Messages screen. */
    fun importantMessagesFlow(limit: Int = 50): Flow<List<SmsImportantMessage>>
    suspend fun markAnalysisRead(analysisId: String, read: Boolean = true)
    suspend fun dismissAnalysis(analysisId: String)
    suspend fun importantCount(): Int

    /** Update user feedback on a match (learning-memory input). */
    suspend fun updateMatchFeedback(matchId: String, useful: Boolean?, feedbackNote: String?)

    // -- notifications ---------------------------------------------------------

    suspend fun insertNotificationDelivery(delivery: SmsNotificationDeliveryRecord)

    /** Insert only if the account was not purged since [generation] was read. */
    suspend fun insertNotificationDeliveryFenced(delivery: SmsNotificationDeliveryRecord, generation: Long): Boolean

    /** Atomic CAS into CLAIMED; stale CLAIMED rows may be reclaimed after [staleBeforeEpochMs]. */
    suspend fun claimNotificationDelivery(
        deliveryId: String,
        generation: Long,
        staleBeforeEpochMs: Long,
        nowEpochMs: Long,
    ): Boolean

    /** Atomic CAS transition from one of [expectedStatuses] to [status]. */
    suspend fun transitionNotificationDelivery(
        deliveryId: String,
        expectedStatuses: Set<String>,
        status: String,
        notificationId: Int?,
        generation: Long,
        atEpochMs: Long,
    ): Boolean

    /** Non-terminal deliveries needing scheduling/reconciliation for this account. */
    suspend fun recoverableNotifications(limit: Int): List<SmsNotificationDeliveryRecord>

    suspend fun notificationByMatchId(matchId: String): SmsNotificationDeliveryRecord?

    /** True if a notification for [matchId] was already posted (dedup gate). */
    suspend fun notificationDelivered(matchId: String): Boolean

    suspend fun updateNotificationStatus(deliveryId: String, status: String, atEpochMs: Long)

    suspend fun updateNotificationDelivery(
        deliveryId: String,
        status: String,
        notificationId: Int,
        atEpochMs: Long,
    )

    // -- pending proposals -----------------------------------------------------

    suspend fun insertPendingProposal(proposal: SmsPendingProposalRecord)

    /** Insert only if the account was not purged since [generation] was read. */
    suspend fun insertPendingProposalFenced(proposal: SmsPendingProposalRecord, generation: Long): Boolean

    suspend fun pendingProposalById(proposalId: String): SmsPendingProposalRecord?

    suspend fun pendingProposals(): List<SmsPendingProposalRecord>

    suspend fun updateProposalStatus(proposalId: String, status: String, atEpochMs: Long)

    // -- feedback / learning ------------------------------------------------------

    suspend fun insertFeedback(feedback: SmsFeedbackRecord)

    suspend fun feedbackForMatch(matchId: String): SmsFeedbackRecord?

    suspend fun recentFeedback(limit: Int): List<SmsFeedbackRecord>

    // -- purge ----------------------------------------------------------------------

    /** Delete all SMS-derived data for this account (rules, raw, matches,
     * proposals, feedback, notifications, executions) transactionally. */
    suspend fun purgeAllSmsData(): Int
}

/** Incoming-message processing record. */
data class SmsIngestRecord(
    val id: String,
    /** Stable fingerprint: sender+timestamp+bodyHash — dedupe key. */
    val fingerprint: String,
    val senderAddress: String,
    val body: String,
    val receivedAtEpochMs: Long,
    val partsTotal: Int,
    val partsReceived: Int,
    val processingStatus: String, // received | processing | processed | skipped | failed
    val skipReason: String?,
    val attemptCount: Int,
    val updatedAtEpochMs: Long
)

/** Persisted monitoring rule (spec JSON is the authoritative condition set). */
data class SmsRuleRecord(
    val ruleId: String,
    val name: String,
    val status: String, // proposed | approved | active | paused | deleted | failed
    val specJson: String, // versioned SmsRuleSpec JSON (v1)
    val version: Int,
    val createdInstruction: String?,
    val approvedAtEpochMs: Long?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

/** One rule-evaluation execution over one message. */
data class SmsRuleExecutionRecord(
    val id: String,
    val ruleId: String,
    val recordId: String, // ingest record reference
    val startedAtEpochMs: Long,
    val completedAtEpochMs: Long?,
    val outcome: String, // matched | not_matched | skipped_sensitive | error | uncertain
    val confidenceScore: Float?,
    val errorCode: String?,
    val detailJson: String?
)

/** Sanitized match result (no raw SMS body). */
data class SmsMatchRecord(
    val matchId: String,
    val ruleId: String,
    val recordId: String,
    val senderLabel: String, // sanitized sender (brand or masked address)
    val matchedAtEpochMs: Long,
    val extractionJson: String, // sanitized extracted fields only
    val confidenceScore: Float,
    val confidenceBucket: String,
    val feedbackUseful: Boolean?,
    val feedbackNote: String?
)

/** Notification delivery tracking (dedup gate). */
data class SmsNotificationDeliveryRecord(
    val id: String,
    val matchId: String,
    val notificationId: Int,
    val channelId: String,
    val status: String, // pending | claimed | delivered | suppressed | failed | cancelled
    val postedAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

/** Pending local proposal (awaiting user approval → Planner). */
data class SmsPendingProposalRecord(
    val proposalId: String,
    val matchId: String,
    val ruleId: String,
    val summary: String,
    val itemsJson: String,
    val status: String, // pending | approved | rejected | expired
    val createdAtEpochMs: Long,
    val resolvedAtEpochMs: Long?
)

/** User feedback on a match — learning-memory input. */
data class SmsFeedbackRecord(
    val id: String,
    val matchId: String,
    val ruleId: String,
    val feedbackType: String, // useful | not_relevant | wrong_sender | wrong_classification | threshold_correction
    val feedbackNote: String?,
    val createdAtEpochMs: Long
)


data class SmsAnalysisRecord(
    val analysisId: String, val recordId: String, val category: String,
    val importanceScore: Float, val confidence: Float, val summary: String,
    val extractionJson: String, val reason: String, val analysisVersion: Int,
    val analyzedAtEpochMs: Long, val isRead: Boolean = false, val isDismissed: Boolean = false,
)

data class SmsImportantMessage(
    val analysisId: String, val recordId: String, val sender: String?, val body: String?,
    val receivedAtEpochMs: Long, val category: String, val importanceScore: Float,
    val confidence: Float, val summary: String, val extractionJson: String, val reason: String,
    val analyzedAtEpochMs: Long, val isRead: Boolean, val isDismissed: Boolean,
)
