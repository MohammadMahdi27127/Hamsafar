package app.hamsafar.android.feature.sms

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
    fun insertIngestRecord(record: SmsIngestRecord): Boolean

    /** Mark an ingested message as processed (rule engine completed). */
    fun markProcessed(recordId: String, processedAtEpochMs: Long)

    /** Mark an ingested message as skipped (sensitive / filtered / permission revoked). */
    fun markSkipped(recordId: String, reason: String)

    /** Load records still pending processing (for process-death recovery). */
    fun pendingRecords(limit: Int): List<SmsIngestRecord>

    /** Get a single record by id. */
    fun recordById(id: String): SmsIngestRecord?

    // -- raw message retention ----------------------------------------------

    /** Update the raw body of a record (used for multipart reassembly). */
    fun appendBodyPart(recordId: String, partIndex: Int, partCount: Int, part: String, receivedAtEpochMs: Long)

    /** Purge raw bodies older than [retentionMs]; returns the purged row count. */
    fun purgeExpiredRaw(retentionMs: Long, nowEpochMs: Long): Int

    /** Delete every stored raw body (user-triggered purge). */
    fun purgeAllRaw(): Int

    // -- rules ----------------------------------------------------------------

    /** Upsert a rule (approved activation or user edit); [ruleId] identity. */
    fun upsertRule(rule: SmsRuleRecord)

    fun ruleById(ruleId: String): SmsRuleRecord?

    /** Active (non-paused, non-deleted) rules, evaluation order. */
    fun activeRules(): List<SmsRuleRecord>

    /** All rules including paused/deleted for the management UI. */
    fun allRules(): List<SmsRuleRecord>

    fun deleteRule(ruleId: String)

    /** Permanently remove the rule row (retention purge). */
    fun hardDeleteRule(ruleId: String)

    // -- execution ------------------------------------------------------------

    fun insertExecution(execution: SmsRuleExecutionRecord)

    fun executionsForRule(ruleId: String, limit: Int): List<SmsRuleExecutionRecord>

    fun recentExecutions(limit: Int): List<SmsRuleExecutionRecord>

    // -- matches ---------------------------------------------------------------

    fun insertMatch(match: SmsMatchRecord)

    fun matchById(matchId: String): SmsMatchRecord?

    fun matchesForRule(ruleId: String, limit: Int): List<SmsMatchRecord>

    fun recentMatches(limit: Int): List<SmsMatchRecord>

    /** Update user feedback on a match (learning-memory input). */
    fun updateMatchFeedback(matchId: String, useful: Boolean?, feedbackNote: String?)

    // -- notifications ---------------------------------------------------------

    fun insertNotificationDelivery(delivery: SmsNotificationDeliveryRecord)

    fun notificationByMatchId(matchId: String): SmsNotificationDeliveryRecord?

    /** True if a notification for [matchId] was already posted (dedup gate). */
    fun notificationDelivered(matchId: String): Boolean

    fun updateNotificationStatus(deliveryId: String, status: String, atEpochMs: Long)

    // -- pending proposals -----------------------------------------------------

    fun insertPendingProposal(proposal: SmsPendingProposalRecord)

    fun pendingProposalById(proposalId: String): SmsPendingProposalRecord?

    fun pendingProposals(): List<SmsPendingProposalRecord>

    fun updateProposalStatus(proposalId: String, status: String, atEpochMs: Long)

    // -- feedback / learning ------------------------------------------------------

    fun insertFeedback(feedback: SmsFeedbackRecord)

    fun feedbackForMatch(matchId: String): SmsFeedbackRecord?

    fun recentFeedback(limit: Int): List<SmsFeedbackRecord>

    // -- purge ----------------------------------------------------------------------

    /** Delete all SMS-derived data (raw, matches, proposals, feedback, notifications). */
    fun purgeAllSmsData(): Int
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

/** Persisted monitoring rule. */
data class SmsRuleRecord(
    val ruleId: String,
    val name: String,
    val status: String, // active | paused | deleted | failed
    val senderConditionJson: String,
    val contentConditionsJson: String,
    val scheduleJson: String?,
    val actionsJson: String,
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
    val status: String, // posted | dismissed | tapped | failed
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
