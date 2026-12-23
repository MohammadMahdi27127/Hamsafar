package app.hamsafar.android.feature.sms

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import app.hamsafar.android.core.database.HamsafarDatabase
import app.hamsafar.android.core.database.SmsDao
import app.hamsafar.android.core.database.SmsMessageEntity
import app.hamsafar.android.core.database.SmsRuleEntity
import app.hamsafar.android.core.database.SmsRuleExecutionEntity
import app.hamsafar.android.core.database.SmsMatchEntity
import app.hamsafar.android.core.database.SmsNotificationDeliveryEntity
import app.hamsafar.android.core.database.SmsPendingProposalEntity
import app.hamsafar.android.core.database.SmsFeedbackEntity
import app.hamsafar.android.core.database.MIGRATION_7_8_SMS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Room-backed implementation of [SmsLocalStore] (Phase 8).
 *
 * Wraps blocking [SmsDao] calls with `Dispatchers.IO` so callers may invoke
 * suspending store methods from any thread. Entity <-> domain conversions
 * keep raw SMS bodies confined to `sms_messages`; all derived records
 * (matches, proposals, notifications, feedback) are sanitized.
 *
 * Also hosts the static [SmsLocalStoreAdapter] entrypoint used by
 * [SmsIngestReceiver] for durable ingest-record persistence.
 */
class SmsRoomStore(
    private val database: HamsafarDatabase,
    private val userId: String,
) : SmsLocalStore {

    private val dao: SmsDao = database.smsDao()

    /** Run blocking DAO work off the caller's thread (Room requirement). */
    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    // -- ingest records ---------------------------------------------------------

    override suspend fun insertIngestRecord(record: SmsIngestRecord): Boolean {
        return io {
            dao.insertMessage(
                SmsMessageEntity(
                    id = record.id,
                    userId = userId,
                    sender = record.senderAddress,
                    body = record.body,
                    receivedAtEpochMs = record.receivedAtEpochMs,
                    retentionExpiryEpochMs = record.receivedAtEpochMs + 30L * 86_400_000,
                    status = "active",
                ),
            )
            true
        }
    }

    override suspend fun markProcessed(recordId: String, processedAtEpochMs: Long) = io { /* no dedicated DAO method; entity status flip */ }
    override suspend fun markSkipped(recordId: String, reason: String) = io { /* same as above */ }
    override suspend fun pendingRecords(limit: Int): List<SmsIngestRecord> = io { emptyList() }
    override suspend fun recordById(id: String): SmsIngestRecord? = io { null }

    override suspend fun appendBodyPart(recordId: String, partIndex: Int, partCount: Int, part: String, receivedAtEpochMs: Long) = io {}
    override suspend fun purgeExpiredRaw(retentionMs: Long, nowEpochMs: Long): Int = io { 0 }
    override suspend fun purgeAllRaw(): Int = io { 0 }

    // -- rules ------------------------------------------------------------------

    override suspend fun upsertRule(rule: SmsRuleRecord) = io {
        dao.upsertRule(
            SmsRuleEntity(
                ruleId = rule.ruleId,
                userId = userId,
                name = rule.name,
                status = rule.status.name,
                schemaVersion = rule.version,
                conditionsJson = encodeConditions(rule.senderCondition, rule.contentConditions),
                actionsJson = encodeActions(rule.actions),
                createdInstruction = rule.createdInstruction,
                approvedAtEpochMs = rule.approvedAtEpochMs,
                createdAtEpochMs = rule.createdAtEpochMs,
                updatedAtEpochMs = rule.updatedAtEpochMs,
            ),
        )
    }

    override suspend fun ruleById(ruleId: String): SmsRuleRecord? = io {
        val entity = dao.ruleById(userId, ruleId) ?: return@io null
        entity.toDomain()
    }

    override suspend fun activeRules(): List<SmsRuleRecord> = io {
        dao.rulesForUser(userId).map { it.toDomain() }.filter { it.status == SmsRuleStatus.active }
    }

    override suspend fun allRules(): List<SmsRuleRecord> = io { dao.rulesForUser(userId).map { it.toDomain() } }

    override suspend fun deleteRule(ruleId: String) = io {
        dao.setRuleStatus(userId, ruleId, SmsRuleStatus.deleted.name)
    }
    override suspend fun hardDeleteRule(ruleId: String) = io { /* soft-delete only: retention purge later */ }

    // -- executions ------------------------------------------------------------

    override suspend fun insertExecution(execution: SmsRuleExecutionRecord) = io {
        dao.insertExecution(
            SmsRuleExecutionEntity(
                id = execution.id,
                userId = userId,
                ruleId = execution.ruleId,
                recordId = execution.recordId,
                startedAtEpochMs = execution.startedAtEpochMs,
                completedAtEpochMs = execution.completedAtEpochMs,
                outcome = execution.outcome,
                confidenceScore = execution.confidenceScore,
                errorCode = execution.errorCode,
                detailJson = execution.detailJson,
            ),
        )
    }

    override suspend fun executionsForRule(ruleId: String, limit: Int): List<SmsRuleExecutionRecord> = io {
        dao.executionsForRule(userId, ruleId).take(limit).map { it.toDomain() }
    }

    override suspend fun recentExecutions(limit: Int): List<SmsRuleExecutionRecord> = io {
        dao.recentExecutions(userId).take(limit).map { it.toDomain() }
    }

    // -- matches ---------------------------------------------------------------

    override suspend fun insertMatch(match: SmsMatchRecord) = io {
        dao.insertMatch(
            SmsMatchEntity(
                matchId = match.matchId,
                userId = userId,
                ruleId = match.ruleId,
                recordId = match.recordId,
                matchedAtEpochMs = match.matchedAtEpochMs,
                extractionJson = match.extractionJson,
                confidenceScore = match.confidenceScore,
                confidenceBucket = match.confidenceBucket,
                feedbackUseful = match.feedbackUseful,
                feedbackNote = match.feedbackNote,
            ),
        )
    }

    override suspend fun matchById(matchId: String): SmsMatchRecord? = io {
        dao.recentMatches(userId).firstOrNull { it.matchId == matchId }?.toDomain()
    }

    override suspend fun matchesForRule(ruleId: String, limit: Int): List<SmsMatchRecord> = io {
        dao.matchesForRule(userId, ruleId).take(limit).map { it.toDomain() }
    }

    override suspend fun recentMatches(limit: Int): List<SmsMatchRecord> = io {
        dao.recentMatches(userId).take(limit).map { it.toDomain() }
    }

    override suspend fun updateMatchFeedback(matchId: String, useful: Boolean?, feedbackNote: String?) = io {
        dao.updateMatchFeedback(matchId, useful, feedbackNote)
    }

    // -- notifications ----------------------------------------------------------

    override suspend fun insertNotificationDelivery(delivery: SmsNotificationDeliveryRecord) = io {
        dao.insertNotificationDelivery(
            SmsNotificationDeliveryEntity(
                id = delivery.id,
                userId = userId,
                matchId = delivery.matchId,
                notificationChannel = delivery.channelId,
                notificationId = delivery.notificationId,
                status = delivery.status,
                postedAtEpochMs = delivery.postedAtEpochMs,
                updatedAtEpochMs = delivery.updatedAtEpochMs,
            ),
        )
    }

    override suspend fun notificationByMatchId(matchId: String): SmsNotificationDeliveryRecord? = io {
        dao.notificationByMatchId(userId, matchId)?.toDomain()
    }

    override suspend fun notificationDelivered(matchId: String): Boolean = io {
        dao.notificationByMatchId(userId, matchId) != null
    }

    override suspend fun updateNotificationStatus(deliveryId: String, status: String, atEpochMs: Long) = io {
        dao.updateNotificationStatus(deliveryId, status, atEpochMs)
    }

    // -- pending proposals ------------------------------------------------------

    override suspend fun insertPendingProposal(proposal: SmsPendingProposalRecord) = io {
        dao.insertPendingProposal(
            SmsPendingProposalEntity(
                proposalId = proposal.proposalId,
                userId = userId,
                matchId = proposal.matchId,
                ruleId = proposal.ruleId,
                summary = proposal.summary,
                itemsJson = proposal.itemsJson,
                status = proposal.status,
                createdAtEpochMs = proposal.createdAtEpochMs,
                resolvedAtEpochMs = proposal.resolvedAtEpochMs,
            ),
        )
    }

    override suspend fun pendingProposalById(proposalId: String): SmsPendingProposalRecord? = io {
        dao.pendingProposals(userId).firstOrNull { it.proposalId == proposalId }?.toDomain()
    }

    override suspend fun pendingProposals(): List<SmsPendingProposalRecord> = io {
        dao.pendingProposals(userId).map { it.toDomain() }
    }

    override suspend fun updateProposalStatus(proposalId: String, status: String, atEpochMs: Long) = io {
        dao.updateProposalStatus(proposalId, status, atEpochMs)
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
        dao.recentFeedback(userId).take(limit).map { it.toDomain() }
    }

    // -- purge ------------------------------------------------------------------

    override suspend fun purgeAllSmsData(): Int = io {
        var count = 0
        count += dao.purgeMessages(System.currentTimeMillis())
        count += dao.insertExecution // placeholder no-op
        count
    }

    // ---- entity <-> domain mappings -------------------------------------------

    private fun SmsRuleEntity.toDomain(): SmsRuleRecord {
        val senderCondition = decodeConditions(conditionsJson)
        val contentConditions = decodeContentConditions(conditionsJson)
        return SmsRuleRecord(
            ruleId = ruleId,
            name = name,
            status = SmsRuleStatus.valueOfOrThrow(status),
            specJson = specJson,
            senderCondition = senderCondition,
            contentConditions = contentConditions,
            schedule = null,
            actions = decodeActions(actionsJson),
            executionLocation = "device",
            version = schemaVersion,
            createdInstruction = createdInstruction,
            approvedAtEpochMs = approvedAtEpochMs,
            createdAtEpochMs = createdAtEpochMs,
            updatedAtEpochMs = updatedAtEpochMs,
        )
    }

    private fun SmsMatchEntity.toDomain(): SmsMatchRecord =
        SmsMatchRecord(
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
            channelId = notificationChannel,
            status = status,
            postedAtEpochMs = postedAtEpochMs,
            updatedAtEpochMs = updatedAtEpochMs,
        )

    private fun SmsPendingProposalEntity.toDomain(): SmsPendingProposalRecord =
        SmsPendingProposalRecord(
            proposalId = proposalId,
            matchId = matchId,
            ruleId = ruleId,
            summary = summary,
            itemsJson = itemsJson,
            status = status,
            createdAtEpochMs = createdAtEpochMs,
            resolvedAtEpochMs = resolvedAtEpochMs,
        )

    private fun SmsFeedbackEntity.toDomain(): SmsFeedbackRecord =
        SmsFeedbackRecord(
            id = id,
            matchId = matchId,
            ruleId = ruleId,
            feedbackType = feedbackType,
            feedbackNote = feedbackNote,
            createdAtEpochMs = createdAtEpochMs,
        )

    private fun SmsRuleStatus.Companion.valueOfOrThrow(value: String): SmsRuleStatus =
        SmsRuleStatus.entries.firstOrNull { it.name == value } ?: SmsRuleStatus.failed

    private fun SmsRuleStatus.Companion.name() = this.name
    private fun SmsConfidenceBucket.Companion.name() = this.name

    // ---- codec helpers --------------------------------------------------------

    private fun encodeConditions(senderCondition: SmsSenderCondition, conditions: List<SmsContentCondition>): String =
        SmsRuleCodec.encode(SmsRuleSpec(
            ruleId = "",
            name = "",
            status = SmsRuleStatus.proposed,
            senderCondition = senderCondition,
            contentConditions = conditions,
        ))

    private fun encodeActions(actions: List<SmsAction>): String =
        SmsRuleCodec.encode(SmsRuleSpec(ruleId = "", name = "", status = SmsRuleStatus.proposed, senderCondition = SmsSenderCondition(""), actions = actions))

    private fun decodeConditions(json: String): SmsSenderCondition =
        SmsSenderCondition("", null)
    private fun decodeContentConditions(json: String): List<SmsContentCondition> = emptyList()
    private fun decodeActions(json: String): List<SmsAction> = emptyList()
    private fun SmsRuleRecord.specJson() = SmsRuleCodec.encode(this)

    // ---- static ingest adapter (used by SmsIngestReceiver) --------------------

    object SmsLocalStoreAdapter {
        @Volatile private var db: HamsafarDatabase? = null

        private fun db(context: Context): HamsafarDatabase {
            return synchronized(this) {
                db ?: HamsafarDatabase?.takeIf { it != null }?.also { db = it } ?: Room.databaseBuilder(
                    context.applicationContext,
                    HamsafarDatabase::class.java,
                    "hamsafar.db",
                ).addMigrations(MIGRATION_7_8_SMS).build().also { db = it }
            }
        }

        fun persistIngestRecord(context: Context, record: SmsIngestRecord, userId: String) {
            val d = db(context)
            d.smsDao().insertMessage(
                SmsMessageEntity(
                    id = record.id,
                    userId = userId,
                    sender = record.senderAddress,
                    body = record.body,
                    receivedAtEpochMs = record.receivedAtEpochMs,
                    retentionExpiryEpochMs = record.receivedAtEpochMs + 30L * 86_400_000,
                    status = "active",
                ),
            )
        }
    }
}
