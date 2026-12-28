package app.hamsafar.android.feature.sms

import androidx.room.withTransaction
import app.hamsafar.android.core.database.HamsafarDatabase
import app.hamsafar.android.core.database.SmsDao
import app.hamsafar.android.core.database.SmsFeedbackEntity
import app.hamsafar.android.core.database.SmsAnalysisEntity
import app.hamsafar.android.core.database.SmsImportantMessageRow
import app.hamsafar.android.core.database.SmsMatchEntity
import app.hamsafar.android.core.database.SmsMessageEntity
import app.hamsafar.android.core.database.SmsNotificationDeliveryEntity
import app.hamsafar.android.core.database.SmsPendingProposalEntity
import app.hamsafar.android.core.database.SmsRuleEntity
import app.hamsafar.android.core.database.SmsRuleExecutionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Room-backed implementation of [SmsLocalStore] (Phase 8).
 *
 * Wraps blocking [SmsDao] calls with `Dispatchers.IO` so callers may invoke
 * the suspending store methods from any thread. Raw SMS bodies live only in
 * `sms_messages`; every derived record (matches, proposals, deliveries,
 * feedback) is sanitized and never carries the raw body.
 */
class SmsRoomStore(
    private val database: HamsafarDatabase,
    private val userId: String,
) : SmsLocalStore {

    private val dao: SmsDao get() = database.smsDao()

    /** Run blocking DAO work off the caller's thread (Room requirement). */
    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    // -- ingest records ---------------------------------------------------------

    override suspend fun insertIngestRecord(record: SmsIngestRecord): Boolean = io {
        val sensitiveSkip = record.processingStatus == STATUS_SKIPPED &&
            record.skipReason.orEmpty().contains("sensitive", ignoreCase = true)
        val rowId = dao.insertMessage(
            SmsMessageEntity(
                id = record.id,
                userId = userId,
                fingerprint = if (sensitiveSkip) record.id else record.fingerprint,
                sender = if (sensitiveSkip) "" else record.senderAddress,
                body = if (sensitiveSkip) "" else record.body,
                receivedAtEpochMs = record.receivedAtEpochMs,
                retentionExpiryEpochMs = record.receivedAtEpochMs + DEFAULT_RETENTION_MS,
                partsTotal = record.partsTotal,
                partsReceived = record.partsReceived,
                processingStatus = record.processingStatus,
                skipReason = record.skipReason,
                attemptCount = record.attemptCount,
                updatedAtEpochMs = record.updatedAtEpochMs,
            ),
        )
        rowId != -1L
    }

    override suspend fun markProcessed(recordId: String, processedAtEpochMs: Long) = io {
        dao.updateMessageStatus(userId, recordId, STATUS_PROCESSED, null, processedAtEpochMs)
    }

    override suspend fun claimProcessing(recordId: String, maxAttempts: Int): Boolean = io {
        dao.claimMessageProcessing(
            userId,
            recordId,
            System.currentTimeMillis(),
            maxAttempts.coerceAtLeast(1),
        ) == 1
    }

    override suspend fun markSkipped(recordId: String, reason: String): Unit = io {
        val now = System.currentTimeMillis()
        if (reason.contains("sensitive", ignoreCase = true)) {
            // Defense in depth: wipe any previously persisted raw body/sender
            // and replace the row id's body-derived fingerprint with a fresh
            // opaque marker before marking it skipped.
            dao.clearSensitiveRawAndMarkSkipped(
                userId,
                recordId,
                SmsIdentity.sensitiveFingerprint(userId, recordId),
                reason,
                now,
            )
        } else {
            dao.updateMessageStatus(userId, recordId, STATUS_SKIPPED, reason, now)
        }
        Unit
    }

    override suspend fun markRetryPending(recordId: String, reason: String) = io {
        dao.updateMessageStatus(userId, recordId, STATUS_RETRY_PENDING, reason, System.currentTimeMillis())
    }

    override suspend fun markFailed(recordId: String, reason: String) = io {
        dao.updateMessageStatus(userId, recordId, STATUS_FAILED, reason, System.currentTimeMillis())
    }

    override suspend fun pendingRecords(limit: Int): List<SmsIngestRecord> = io {
        dao.pendingMessages(userId, limit).map { it.toDomain() }
    }

    override suspend fun recordById(id: String): SmsIngestRecord? = io {
        dao.messageById(userId, id)?.toDomain()
    }

    override suspend fun currentGeneration(): Long = io {
        dao.currentGeneration(userId)
    }

    override suspend fun reconcilePreAuthData(fromOwnerKey: String): Int {
        if (fromOwnerKey == userId) return 0
        return database.withTransaction {
            // Invalidate in-flight pre-auth workers before moving data so they
            // cannot recreate rows after this reconciliation commits.
            dao.bumpPurgeGeneration(fromOwnerKey, System.currentTimeMillis())
            var moved = 0
            moved += dao.reassignMessages(fromOwnerKey, userId)
            moved += dao.reassignAnalysis(fromOwnerKey, userId)
            moved += dao.reassignRules(fromOwnerKey, userId)
            moved += dao.reassignExecutions(fromOwnerKey, userId)
            moved += dao.reassignMatches(fromOwnerKey, userId)
            moved += dao.reassignNotifications(fromOwnerKey, userId)
            moved += dao.reassignProposals(fromOwnerKey, userId)
            moved += dao.reassignFeedback(fromOwnerKey, userId)
            // Conflicting duplicates that could not be reassigned stay out of
            // the authenticated account and are removed from the pre-auth scope.
            dao.deleteAllMessages(fromOwnerKey)
            dao.deleteAllRules(fromOwnerKey)
            dao.deleteAllExecutions(fromOwnerKey)
            dao.deleteAllMatches(fromOwnerKey)
            dao.deleteAllNotifications(fromOwnerKey)
            dao.deleteAllProposals(fromOwnerKey)
            dao.deleteAllFeedback(fromOwnerKey)
            moved
        }
    }

    // -- raw message retention --------------------------------------------------

    override suspend fun appendBodyPart(
        recordId: String,
        partIndex: Int,
        partCount: Int,
        part: String,
        receivedAtEpochMs: Long,
    ) = io {
        val existing = dao.messageById(userId, recordId) ?: return@io
        val merged = existing.body + part
        val received = minOf(partCount, existing.partsReceived + 1)
        dao.updateMessageBody(userId, recordId, merged, received, System.currentTimeMillis())
    }

    override suspend fun purgeExpiredRaw(retentionMs: Long, nowEpochMs: Long): Int = io {
        dao.deleteMessagesOlderThan(userId, nowEpochMs - retentionMs)
    }

    override suspend fun purgeAllRaw(): Int = io { dao.deleteAllMessages(userId) }

    // -- rules ------------------------------------------------------------------

    override suspend fun upsertRule(rule: SmsRuleRecord) = io {
        dao.upsertRule(
            SmsRuleEntity(
                ruleId = rule.ruleId,
                userId = userId,
                name = rule.name,
                status = rule.status,
                schemaVersion = rule.version,
                specJson = rule.specJson,
                createdInstruction = rule.createdInstruction,
                approvedAtEpochMs = rule.approvedAtEpochMs,
                createdAtEpochMs = rule.createdAtEpochMs,
                updatedAtEpochMs = rule.updatedAtEpochMs,
            ),
        )
    }

    override suspend fun ruleById(ruleId: String): SmsRuleRecord? = io {
        dao.ruleById(userId, ruleId)?.toDomain()
    }

    override suspend fun activeRules(): List<SmsRuleRecord> = io {
        dao.activeRules(userId).map { it.toDomain() }
    }

    override suspend fun allRules(): List<SmsRuleRecord> = io {
        dao.rulesForUser(userId).map { it.toDomain() }
    }

    override suspend fun deleteRule(ruleId: String) = io {
        dao.setRuleStatus(userId, ruleId, SmsRuleStatus.deleted.name, System.currentTimeMillis())
    }

    override suspend fun hardDeleteRule(ruleId: String) {
        io { dao.deleteRuleRow(userId, ruleId) }
    }

    // -- executions ------------------------------------------------------------

    override suspend fun insertExecution(execution: SmsRuleExecutionRecord) {
        io { dao.insertExecution(execution.toEntity()) }
    }

    override suspend fun insertExecutionFenced(execution: SmsRuleExecutionRecord, generation: Long): Boolean = io {
        dao.insertExecutionFenced(execution.toEntity(), generation)
    }

    private fun SmsRuleExecutionRecord.toEntity() = SmsRuleExecutionEntity(
        id = id,
        userId = this@SmsRoomStore.userId,
        ruleId = ruleId,
        recordId = recordId,
        startedAtEpochMs = startedAtEpochMs,
        completedAtEpochMs = completedAtEpochMs,
        outcome = outcome,
        confidenceScore = confidenceScore,
        errorCode = errorCode,
        detailJson = detailJson,
    )

    override suspend fun executionsForRule(ruleId: String, limit: Int): List<SmsRuleExecutionRecord> = io {
        dao.executionsForRule(userId, ruleId, limit).map { it.toDomain() }
    }

    override suspend fun recentExecutions(limit: Int): List<SmsRuleExecutionRecord> = io {
        dao.recentExecutions(userId, limit).map { it.toDomain() }
    }

    // -- matches ---------------------------------------------------------------

    override suspend fun insertMatch(match: SmsMatchRecord) {
        io { dao.insertMatch(match.toEntity()) }
    }

    override suspend fun insertMatchFenced(match: SmsMatchRecord, generation: Long): Boolean = io {
        dao.insertMatchFenced(match.toEntity(), generation)
    }

    private fun SmsMatchRecord.toEntity() = SmsMatchEntity(
        matchId = matchId,
        userId = this@SmsRoomStore.userId,
        ruleId = ruleId,
        recordId = recordId,
        senderLabel = senderLabel,
        matchedAtEpochMs = matchedAtEpochMs,
        extractionJson = extractionJson,
        confidenceScore = confidenceScore,
        confidenceBucket = confidenceBucket,
        feedbackUseful = feedbackUseful,
        feedbackNote = feedbackNote,
    )

    override suspend fun matchById(matchId: String): SmsMatchRecord? = io {
        dao.matchById(userId, matchId)?.toDomain()
    }

    override suspend fun matchesForRule(ruleId: String, limit: Int): List<SmsMatchRecord> = io {
        dao.matchesForRule(userId, ruleId, limit).map { it.toDomain() }
    }

    override suspend fun recentMatches(limit: Int): List<SmsMatchRecord> = io {
        dao.recentMatches(userId, limit).map { it.toDomain() }
    }

    override suspend fun upsertAnalysis(analysis: SmsAnalysisRecord, generation: Long): Boolean = io {
        if (dao.currentGeneration(userId) != generation) return@io false
        dao.upsertAnalysis(SmsAnalysisEntity(
            analysisId = analysis.analysisId, userId = userId, recordId = analysis.recordId,
            category = analysis.category, importanceScore = analysis.importanceScore,
            confidence = analysis.confidence, summary = analysis.summary,
            extractionJson = analysis.extractionJson, reason = analysis.reason,
            analysisVersion = analysis.analysisVersion, analyzedAtEpochMs = analysis.analyzedAtEpochMs,
            isRead = analysis.isRead, isDismissed = analysis.isDismissed,
        ))
        true
    }

    override suspend fun importantMessages(limit: Int): List<SmsImportantMessage> = io {
        dao.importantMessages(userId, limit).map { it.toDomain() }
    }

    override fun importantMessagesFlow(limit: Int): Flow<List<SmsImportantMessage>> =
        dao.importantMessagesFlow(userId, limit).map { rows -> rows.map { it.toDomain() } }

    override suspend fun markAnalysisRead(analysisId: String, read: Boolean) = io { dao.setAnalysisRead(userId, analysisId, read) }
    override suspend fun dismissAnalysis(analysisId: String) = io { dao.dismissAnalysis(userId, analysisId) }
    override suspend fun importantCount(): Int = io { dao.countImportantMessages(userId, SmsLocalIntelligence.IMPORTANT_THRESHOLD) }

    override suspend fun updateMatchFeedback(matchId: String, useful: Boolean?, feedbackNote: String?) = io {
        dao.updateMatchFeedback(userId, matchId, useful, feedbackNote)
    }

    // -- notifications ----------------------------------------------------------

    override suspend fun insertNotificationDelivery(delivery: SmsNotificationDeliveryRecord) {
        io { dao.insertNotificationDelivery(delivery.toEntity()) }
    }

    override suspend fun insertNotificationDeliveryFenced(
        delivery: SmsNotificationDeliveryRecord,
        generation: Long,
    ): Boolean = io {
        dao.insertNotificationDeliveryFenced(delivery.toEntity(), generation)
    }

    private fun SmsNotificationDeliveryRecord.toEntity() = SmsNotificationDeliveryEntity(
        id = id,
        userId = this@SmsRoomStore.userId,
        matchId = matchId,
        notificationChannel = channelId,
        notificationId = notificationId,
        status = status,
        postedAtEpochMs = postedAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    override suspend fun claimNotificationDelivery(
        deliveryId: String,
        generation: Long,
        staleBeforeEpochMs: Long,
        nowEpochMs: Long,
    ): Boolean = withContext(Dispatchers.IO) {
        database.withTransaction {
            if (dao.currentGeneration(userId) != generation) {
                false
            } else {
                dao.claimNotificationDelivery(
                    userId = userId,
                    deliveryId = deliveryId,
                    claimedStatus = NOTIFY_CLAIMED,
                    now = nowEpochMs,
                    staleBefore = staleBeforeEpochMs,
                ) == 1
            }
        }
    }

    override suspend fun transitionNotificationDelivery(
        deliveryId: String,
        expectedStatuses: Set<String>,
        status: String,
        notificationId: Int?,
        generation: Long,
        atEpochMs: Long,
    ): Boolean = withContext(Dispatchers.IO) {
        if (expectedStatuses.isEmpty()) return@withContext false
        database.withTransaction {
            if (dao.currentGeneration(userId) != generation) {
                false
            } else {
                dao.transitionNotificationDelivery(
                    userId = userId,
                    deliveryId = deliveryId,
                    expectedStatuses = expectedStatuses.toList(),
                    status = status,
                    notificationId = notificationId,
                    now = atEpochMs,
                ) == 1
            }
        }
    }

    override suspend fun recoverableNotifications(limit: Int): List<SmsNotificationDeliveryRecord> = io {
        dao.recoverableNotifications(userId, limit).map { it.toDomain() }
    }

    override suspend fun notificationByMatchId(matchId: String): SmsNotificationDeliveryRecord? = io {
        dao.notificationByMatchId(userId, matchId)?.toDomain()
    }

    override suspend fun notificationDelivered(matchId: String): Boolean = io {
        val delivery = dao.notificationByMatchId(userId, matchId)
        delivery?.status == NOTIFY_DELIVERED || delivery?.status == NOTIFY_CLAIMED
    }

    override suspend fun updateNotificationStatus(deliveryId: String, status: String, atEpochMs: Long) = io {
        dao.updateNotificationStatus(userId, deliveryId, status, atEpochMs)
    }

    override suspend fun updateNotificationDelivery(
        deliveryId: String,
        status: String,
        notificationId: Int,
        atEpochMs: Long,
    ) = io {
        dao.updateNotificationDelivery(userId, deliveryId, status, notificationId, atEpochMs)
    }

    // -- pending proposals ------------------------------------------------------

    override suspend fun insertPendingProposal(proposal: SmsPendingProposalRecord) {
        io { dao.insertPendingProposal(proposal.toEntity()) }
    }

    override suspend fun insertPendingProposalFenced(
        proposal: SmsPendingProposalRecord,
        generation: Long,
    ): Boolean = io {
        dao.insertPendingProposalFenced(proposal.toEntity(), generation)
    }

    private fun SmsPendingProposalRecord.toEntity() = SmsPendingProposalEntity(
        proposalId = proposalId,
        userId = this@SmsRoomStore.userId,
        matchId = matchId,
        ruleId = ruleId,
        summary = summary,
        itemsJson = itemsJson,
        status = status,
        createdAtEpochMs = createdAtEpochMs,
        resolvedAtEpochMs = resolvedAtEpochMs,
    )

    override suspend fun pendingProposalById(proposalId: String): SmsPendingProposalRecord? = io {
        dao.proposalById(userId, proposalId)?.toDomain()
    }

    override suspend fun pendingProposals(): List<SmsPendingProposalRecord> = io {
        dao.pendingProposals(userId).map { it.toDomain() }
    }

    override suspend fun updateProposalStatus(proposalId: String, status: String, atEpochMs: Long) = io {
        dao.updateProposalStatus(userId, proposalId, status, atEpochMs)
    }

    // -- feedback ---------------------------------------------------------------

    override suspend fun insertFeedback(feedback: SmsFeedbackRecord) = io {
        dao.insertFeedback(
            SmsFeedbackEntity(
                id = feedback.id,
                userId = userId,
                matchId = feedback.matchId,
                ruleId = feedback.ruleId,
                feedbackType = feedback.feedbackType,
                feedbackNote = feedback.feedbackNote,
                createdAtEpochMs = feedback.createdAtEpochMs,
            ),
        )
    }

    override suspend fun feedbackForMatch(matchId: String): SmsFeedbackRecord? = io {
        dao.feedbackForMatch(userId, matchId)?.toDomain()
    }

    override suspend fun recentFeedback(limit: Int): List<SmsFeedbackRecord> = io {
        dao.recentFeedback(userId, limit).map { it.toDomain() }
    }

    // -- purge ------------------------------------------------------------------

    override suspend fun purgeAllSmsData(): Int = database.withTransaction {
        val now = System.currentTimeMillis()
        // Fence queued/in-flight workers before deleting rows so they cannot
        // recreate records after the purge.
        dao.bumpPurgeGeneration(userId, now)
        var count = 0
        count += dao.deleteAllMessages(userId)
        count += dao.deleteAllAnalysisRows(userId)
        count += dao.deleteAllRules(userId)
        count += dao.deleteAllMatches(userId)
        count += dao.deleteAllProposals(userId)
        count += dao.deleteAllNotifications(userId)
        count += dao.deleteAllExecutions(userId)
        count += dao.deleteAllFeedback(userId)
        count
    }

    // ---- entity <-> domain mappings -------------------------------------------

    private fun SmsMessageEntity.toDomain(): SmsIngestRecord = SmsIngestRecord(
        id = id,
        fingerprint = fingerprint,
        senderAddress = sender,
        body = body,
        receivedAtEpochMs = receivedAtEpochMs,
        partsTotal = partsTotal,
        partsReceived = partsReceived,
        processingStatus = processingStatus,
        skipReason = skipReason,
        attemptCount = attemptCount,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    private fun SmsRuleEntity.toDomain(): SmsRuleRecord = SmsRuleRecord(
        ruleId = ruleId,
        name = name,
        status = status,
        specJson = specJson,
        version = schemaVersion,
        createdInstruction = createdInstruction,
        approvedAtEpochMs = approvedAtEpochMs,
        createdAtEpochMs = createdAtEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    private fun SmsRuleExecutionEntity.toDomain(): SmsRuleExecutionRecord = SmsRuleExecutionRecord(
        id = id,
        ruleId = ruleId,
        recordId = recordId,
        startedAtEpochMs = startedAtEpochMs,
        completedAtEpochMs = completedAtEpochMs,
        outcome = outcome,
        confidenceScore = confidenceScore,
        errorCode = errorCode,
        detailJson = detailJson,
    )

    private fun SmsMatchEntity.toDomain(): SmsMatchRecord = SmsMatchRecord(
        matchId = matchId,
        ruleId = ruleId,
        recordId = recordId,
        senderLabel = senderLabel,
        matchedAtEpochMs = matchedAtEpochMs,
        extractionJson = extractionJson,
        confidenceScore = confidenceScore,
        confidenceBucket = confidenceBucket,
        feedbackUseful = feedbackUseful,
        feedbackNote = feedbackNote,
    )

    private fun SmsNotificationDeliveryEntity.toDomain(): SmsNotificationDeliveryRecord =
        SmsNotificationDeliveryRecord(
            id = id,
            matchId = matchId,
            notificationId = notificationId,
            channelId = notificationChannel,
            status = status,
            postedAtEpochMs = postedAtEpochMs,
            updatedAtEpochMs = updatedAtEpochMs,
        )

    private fun SmsPendingProposalEntity.toDomain(): SmsPendingProposalRecord = SmsPendingProposalRecord(
        proposalId = proposalId,
        matchId = matchId,
        ruleId = ruleId,
        summary = summary,
        itemsJson = itemsJson,
        status = status,
        createdAtEpochMs = createdAtEpochMs,
        resolvedAtEpochMs = resolvedAtEpochMs,
    )

    private fun SmsFeedbackEntity.toDomain(): SmsFeedbackRecord = SmsFeedbackRecord(
        id = id,
        matchId = matchId,
        ruleId = ruleId,
        feedbackType = feedbackType,
        feedbackNote = feedbackNote,
        createdAtEpochMs = createdAtEpochMs,
    )

    private fun SmsImportantMessageRow.toDomain(): SmsImportantMessage = SmsImportantMessage(
        analysisId = analysisId,
        recordId = recordId,
        sender = sender,
        body = body,
        receivedAtEpochMs = receivedAtEpochMs,
        category = category,
        importanceScore = importanceScore,
        confidence = confidence,
        summary = summary,
        extractionJson = extractionJson,
        reason = reason,
        analyzedAtEpochMs = analyzedAtEpochMs,
        isRead = isRead,
        isDismissed = isDismissed,
    )

    companion object {
        /** Explicit raw-body retention: 7 days. Raw bodies are needed only for
         * short-lived local processing/retry; sanitized matches and feedback
         * have their own lifecycle and are NOT deleted by raw expiry. */
        const val RAW_RETENTION_DAYS = 7
        const val DEFAULT_RETENTION_MS: Long = RAW_RETENTION_DAYS * 24L * 60 * 60 * 1000

        const val STATUS_RECEIVED = "received"
        const val STATUS_QUEUED = "queued"
        const val STATUS_PROCESSING = "processing"
        const val STATUS_PROCESSED = "processed"
        const val STATUS_RETRY_PENDING = "retry_pending"
        const val STATUS_SKIPPED = "skipped"
        const val STATUS_SKIPPED_SENSITIVE = "skipped_sensitive"
        const val STATUS_FAILED = "failed"
        const val STATUS_WAITING_FOR_PERMISSION = "waiting_for_permission"

        // Notification statuses
        const val NOTIFY_PENDING = "pending"
        const val NOTIFY_CLAIMED = "claimed"
        const val NOTIFY_DELIVERED = "delivered"
        const val NOTIFY_SUPPRESSED = "suppressed"
        const val NOTIFY_RETRY_PENDING = "retry_pending"
        const val NOTIFY_FAILED = "failed"
        const val NOTIFY_CANCELLED = "cancelled"
    }
}
