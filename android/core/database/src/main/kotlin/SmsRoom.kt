package app.hamsafar.android.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Phase 8 (SMS Intelligence): SMS intelligence schema.
 *
 * Tables added (no existing table modified):
 *
 * - `sms_messages` — on-device SMS records (raw body + processing state).
 *   The raw body is retained only for local rule evaluation and is purged
 *   per retention policy. It is NEVER transmitted to any remote endpoint.
 *
 * - `sms_rules` — persisted monitoring rule definitions (versioned spec JSON,
 *   lifecycle status). The authoritative copy lives on the device.
 *
 * - `sms_rule_executions` — one row per rule-against-message evaluation
 *   result (sanitized: no raw body).
 *
 * - `sms_matches` — sanitized structured matches (extraction only).
 *
 * - `sms_notification_deliveries` — persistent notification dedup tracking.
 *
 * - `sms_pending_proposals` — proposals awaiting explicit user approval.
 *
 * - `sms_feedback` — user feedback; input to the Learning Memory lifecycle.
 *
 * The composition root registers [MIGRATION_7_8_SMS] on the database builder.
 * No destructive fallback is used anywhere; Planner/Calendar/Conversation/
 * Scanner tables are untouched.
 */

/** On-device SMS record (raw body + local processing state). */
@Entity(
    tableName = "sms_messages",
    indices = [
        Index(value = ["userId", "receivedAtEpochMs"]),
        Index(value = ["fingerprint"], unique = true),
    ]
)
data class SmsMessageEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val fingerprint: String,
    val sender: String,
    val body: String,
    val receivedAtEpochMs: Long,
    val retentionExpiryEpochMs: Long,
    val partsTotal: Int,
    val partsReceived: Int,
    val processingStatus: String, // received | processing | processed | skipped | failed
    val skipReason: String?,
    val attemptCount: Int,
    val updatedAtEpochMs: Long
)

/** Persisted monitoring rule definition. Versioned spec JSON for forward compat. */
@Entity(
    tableName = "sms_rules",
    indices = [Index(value = ["userId", "status"])]
)
data class SmsRuleEntity(
    @PrimaryKey val ruleId: String,
    val userId: String,
    val name: String,
    val status: String, // proposed | approved | active | paused | deleted | failed
    val schemaVersion: Int,
    val specJson: String, // versioned rule spec JSON (v1)
    val createdInstruction: String?,
    val approvedAtEpochMs: Long?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

/** One rule-against-message evaluation execution (sanitized). */
@Entity(
    tableName = "sms_rule_executions",
    indices = [Index(value = ["userId", "startedAtEpochMs"])]
)
data class SmsRuleExecutionEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val ruleId: String,
    val recordId: String, // sms_messages id
    val startedAtEpochMs: Long,
    val completedAtEpochMs: Long?,
    val outcome: String, // matched | not_matched | skipped_sensitive | error | uncertain
    val confidenceScore: Float?,
    val errorCode: String?,
    val detailJson: String?
)

/** Message that matched an active rule (sanitized extraction, no raw body). */
@Entity(
    tableName = "sms_matches",
    indices = [Index(value = ["userId", "matchedAtEpochMs"])]
)
data class SmsMatchEntity(
    @PrimaryKey val matchId: String,
    val userId: String,
    val ruleId: String,
    val recordId: String, // sms_messages id
    val senderLabel: String, // sanitized sender (brand or masked address)
    val matchedAtEpochMs: Long,
    val extractionJson: String,
    val confidenceScore: Float,
    val confidenceBucket: String, // high | medium | low | uncertain
    val feedbackUseful: Boolean?,
    val feedbackNote: String?
)

/** Persistent notification-delivery dedup tracking. */
@Entity(
    tableName = "sms_notification_deliveries",
    indices = [Index(value = ["userId", "matchId"])]
)
data class SmsNotificationDeliveryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val matchId: String,
    val notificationChannel: String,
    val notificationId: Int,
    val status: String, // posted | dismissed | tapped | failed
    val postedAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

/** Pending local proposal from SMS extraction, awaiting user approval. */
@Entity(
    tableName = "sms_pending_proposals",
    indices = [Index(value = ["userId", "status"])]
)
data class SmsPendingProposalEntity(
    @PrimaryKey val proposalId: String,
    val userId: String,
    val matchId: String,
    val ruleId: String,
    val summary: String,
    val itemsJson: String,
    val status: String, // pending | approved | rejected | expired
    val createdAtEpochMs: Long,
    val resolvedAtEpochMs: Long?
)

/** User feedback entry on a match — input to the Learning Memory lifecycle. */
@Entity(
    tableName = "sms_feedback",
    indices = [Index(value = ["userId", "createdAtEpochMs"])]
)
data class SmsFeedbackEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val matchId: String,
    val ruleId: String,
    val feedbackType: String, // useful | not_relevant | wrong_sender | wrong_classification | threshold_correction
    val feedbackNote: String?,
    val createdAtEpochMs: Long
)

/**
 * Blocking DAO (Room synchronous API). The feature adapter exposes the
 * suspending `SmsLocalStore` contract over these calls; callers must invoke
 * off the main thread (background worker / repository scope).
 */
@Dao
interface SmsDao {

    // -- raw messages -------------------------------------------------------

    /** @return the new rowId, or -1 when the unique fingerprint already exists. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertMessage(msg: SmsMessageEntity): Long

    @Query("SELECT * FROM sms_messages WHERE userId = :userId AND id = :id LIMIT 1")
    fun messageById(userId: String, id: String): SmsMessageEntity?

    @Query("SELECT * FROM sms_messages WHERE userId = :userId AND fingerprint = :fingerprint LIMIT 1")
    fun messageByFingerprint(userId: String, fingerprint: String): SmsMessageEntity?

    @Query(
        "SELECT * FROM sms_messages WHERE userId = :userId " +
            "AND processingStatus IN ('received', 'queued', 'processing', 'retry_pending') " +
            "ORDER BY receivedAtEpochMs ASC LIMIT :limit"
    )
    fun pendingMessages(userId: String, limit: Int): List<SmsMessageEntity>

    @Query("SELECT * FROM sms_messages WHERE userId = :userId ORDER BY receivedAtEpochMs DESC LIMIT :limit")
    fun recentMessages(userId: String, limit: Int): List<SmsMessageEntity>

    @Query(
        "UPDATE sms_messages SET processingStatus = :status, skipReason = :skipReason, " +
            "updatedAtEpochMs = :now WHERE userId = :userId AND id = :id"
    )
    fun updateMessageStatus(userId: String, id: String, status: String, skipReason: String?, now: Long)

    @Query(
        "UPDATE sms_messages SET processingStatus = 'processing', skipReason = NULL, " +
            "attemptCount = attemptCount + 1, updatedAtEpochMs = :now " +
            "WHERE userId = :userId AND id = :id " +
            "AND processingStatus IN ('received', 'queued', 'retry_pending') " +
            "AND attemptCount < :maxAttempts"
    )
    fun claimMessageProcessing(userId: String, id: String, now: Long, maxAttempts: Int): Int

    @Query(
        "UPDATE sms_messages SET body = '', sender = '', fingerprint = :replacementFingerprint, " +
            "processingStatus = 'skipped_sensitive', skipReason = :reason, " +
            "updatedAtEpochMs = :now WHERE userId = :userId AND id = :id"
    )
    fun clearSensitiveRawAndMarkSkipped(
        userId: String,
        id: String,
        replacementFingerprint: String,
        reason: String,
        now: Long,
    ): Int

    @Query(
        "UPDATE sms_messages SET body = :body, partsReceived = :partsReceived, updatedAtEpochMs = :now " +
            "WHERE userId = :userId AND id = :id"
    )
    fun updateMessageBody(userId: String, id: String, body: String, partsReceived: Int, now: Long)

    @Query("DELETE FROM sms_messages WHERE userId = :userId AND receivedAtEpochMs < :cutoffEpochMs")
    fun deleteMessagesOlderThan(userId: String, cutoffEpochMs: Long): Int

    @Query("DELETE FROM sms_messages WHERE userId = :userId")
    fun deleteAllMessages(userId: String): Int

    @Query("SELECT COUNT(*) FROM sms_messages WHERE userId = :userId")
    fun countMessages(userId: String): Int

    // -- rules --------------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertRule(rule: SmsRuleEntity)

    @Query("SELECT * FROM sms_rules WHERE userId = :userId AND ruleId = :ruleId LIMIT 1")
    fun ruleById(userId: String, ruleId: String): SmsRuleEntity?

    @Query("SELECT * FROM sms_rules WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
    fun rulesForUser(userId: String): List<SmsRuleEntity>

    @Query("SELECT * FROM sms_rules WHERE userId = :userId AND status = 'active' ORDER BY createdAtEpochMs ASC")
    fun activeRules(userId: String): List<SmsRuleEntity>

    @Query("UPDATE sms_rules SET status = :status, updatedAtEpochMs = :now WHERE userId = :userId AND ruleId = :ruleId")
    fun setRuleStatus(userId: String, ruleId: String, status: String, now: Long)

    @Query("DELETE FROM sms_rules WHERE userId = :userId AND ruleId = :ruleId")
    fun deleteRuleRow(userId: String, ruleId: String): Int

    @Query("SELECT COUNT(*) FROM sms_rules WHERE userId = :userId")
    fun countRules(userId: String): Int

    // -- executions ---------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertExecution(exec: SmsRuleExecutionEntity)

    @Query("SELECT * FROM sms_rule_executions WHERE userId = :userId AND ruleId = :ruleId ORDER BY startedAtEpochMs DESC LIMIT :limit")
    fun executionsForRule(userId: String, ruleId: String, limit: Int): List<SmsRuleExecutionEntity>

    @Query("SELECT * FROM sms_rule_executions WHERE userId = :userId ORDER BY startedAtEpochMs DESC LIMIT :limit")
    fun recentExecutions(userId: String, limit: Int): List<SmsRuleExecutionEntity>

    // -- matches ------------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMatch(match: SmsMatchEntity)

    @Query("SELECT * FROM sms_matches WHERE userId = :userId AND matchId = :matchId LIMIT 1")
    fun matchById(userId: String, matchId: String): SmsMatchEntity?

    @Query("SELECT * FROM sms_matches WHERE userId = :userId AND ruleId = :ruleId ORDER BY matchedAtEpochMs DESC LIMIT :limit")
    fun matchesForRule(userId: String, ruleId: String, limit: Int): List<SmsMatchEntity>

    @Query("SELECT * FROM sms_matches WHERE userId = :userId ORDER BY matchedAtEpochMs DESC LIMIT :limit")
    fun recentMatches(userId: String, limit: Int): List<SmsMatchEntity>

    @Query("UPDATE sms_matches SET feedbackUseful = :useful, feedbackNote = :note WHERE userId = :userId AND matchId = :matchId")
    fun updateMatchFeedback(userId: String, matchId: String, useful: Boolean?, note: String?)

    @Query("SELECT COUNT(*) FROM sms_matches WHERE userId = :userId")
    fun countMatches(userId: String): Int

    // -- notification deliveries --------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertNotificationDelivery(delivery: SmsNotificationDeliveryEntity)

    @Query("SELECT * FROM sms_notification_deliveries WHERE userId = :userId AND matchId = :matchId LIMIT 1")
    fun notificationByMatchId(userId: String, matchId: String): SmsNotificationDeliveryEntity?

    @Query("SELECT * FROM sms_notification_deliveries WHERE userId = :userId ORDER BY postedAtEpochMs DESC LIMIT :limit")
    fun recentNotifications(userId: String, limit: Int): List<SmsNotificationDeliveryEntity>

    @Query("UPDATE sms_notification_deliveries SET status = :status, updatedAtEpochMs = :now WHERE userId = :userId AND id = :deliveryId")
    fun updateNotificationStatus(userId: String, deliveryId: String, status: String, now: Long)

    @Query(
        "UPDATE sms_notification_deliveries SET status = :status, notificationId = :notificationId, " +
            "updatedAtEpochMs = :now WHERE userId = :userId AND id = :deliveryId"
    )
    fun updateNotificationDelivery(
        userId: String,
        deliveryId: String,
        status: String,
        notificationId: Int,
        now: Long,
    )

    @Query("SELECT COUNT(*) FROM sms_notification_deliveries WHERE userId = :userId")
    fun countNotifications(userId: String): Int

    // -- pending proposals --------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertPendingProposal(proposal: SmsPendingProposalEntity)

    @Query("SELECT * FROM sms_pending_proposals WHERE userId = :userId AND proposalId = :proposalId LIMIT 1")
    fun proposalById(userId: String, proposalId: String): SmsPendingProposalEntity?

    @Query("SELECT * FROM sms_pending_proposals WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
    fun pendingProposals(userId: String): List<SmsPendingProposalEntity>

    @Query("UPDATE sms_pending_proposals SET status = :status, resolvedAtEpochMs = :now WHERE userId = :userId AND proposalId = :proposalId")
    fun updateProposalStatus(userId: String, proposalId: String, status: String, now: Long)

    @Query("SELECT COUNT(*) FROM sms_pending_proposals WHERE userId = :userId")
    fun countProposals(userId: String): Int

    // -- feedback -----------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertFeedback(feedback: SmsFeedbackEntity)

    @Query("SELECT * FROM sms_feedback WHERE userId = :userId AND matchId = :matchId ORDER BY createdAtEpochMs DESC LIMIT 1")
    fun feedbackForMatch(userId: String, matchId: String): SmsFeedbackEntity?

    @Query("SELECT * FROM sms_feedback WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT :limit")
    fun recentFeedback(userId: String, limit: Int): List<SmsFeedbackEntity>

    @Query("DELETE FROM sms_feedback WHERE userId = :userId")
    fun deleteAllFeedback(userId: String): Int

    @Query("DELETE FROM sms_matches WHERE userId = :userId")
    fun deleteAllMatches(userId: String): Int

    @Query("DELETE FROM sms_pending_proposals WHERE userId = :userId")
    fun deleteAllProposals(userId: String): Int

    @Query("DELETE FROM sms_notification_deliveries WHERE userId = :userId")
    fun deleteAllNotifications(userId: String): Int

    @Query("DELETE FROM sms_rule_executions WHERE userId = :userId")
    fun deleteAllExecutions(userId: String): Int
}

/**
 * v7 -> v8: adds the SMS intelligence schema. Existing Planner,
 * Calendar, Conversation and Scanner tables are untouched. The generated
 * DDL matches the Room entity definitions exactly so post-migration
 * schema validation passes.
 */
val MIGRATION_7_8_SMS: Migration = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_messages` (" +
                "`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `fingerprint` TEXT NOT NULL, " +
                "`sender` TEXT NOT NULL, `body` TEXT NOT NULL, `receivedAtEpochMs` INTEGER NOT NULL, " +
                "`retentionExpiryEpochMs` INTEGER NOT NULL, `partsTotal` INTEGER NOT NULL, " +
                "`partsReceived` INTEGER NOT NULL, `processingStatus` TEXT NOT NULL, `skipReason` TEXT, " +
                "`attemptCount` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_messages_userId_receivedAtEpochMs` " +
                "ON `sms_messages` (`userId`, `receivedAtEpochMs`)"
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_sms_messages_fingerprint` " +
                "ON `sms_messages` (`fingerprint`)"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_rules` (" +
                "`ruleId` TEXT NOT NULL, `userId` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, `schemaVersion` INTEGER NOT NULL, `specJson` TEXT NOT NULL, " +
                "`createdInstruction` TEXT, `approvedAtEpochMs` INTEGER, `createdAtEpochMs` INTEGER NOT NULL, " +
                "`updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`ruleId`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_rules_userId_status` " +
                "ON `sms_rules` (`userId`, `status`)"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_rule_executions` (" +
                "`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `ruleId` TEXT NOT NULL, `recordId` TEXT NOT NULL, " +
                "`startedAtEpochMs` INTEGER NOT NULL, `completedAtEpochMs` INTEGER, `outcome` TEXT NOT NULL, " +
                "`confidenceScore` REAL, `errorCode` TEXT, `detailJson` TEXT, PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_rule_executions_userId_startedAtEpochMs` " +
                "ON `sms_rule_executions` (`userId`, `startedAtEpochMs`)"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_matches` (" +
                "`matchId` TEXT NOT NULL, `userId` TEXT NOT NULL, `ruleId` TEXT NOT NULL, `recordId` TEXT NOT NULL, " +
                "`senderLabel` TEXT NOT NULL, `matchedAtEpochMs` INTEGER NOT NULL, `extractionJson` TEXT NOT NULL, " +
                "`confidenceScore` REAL NOT NULL, `confidenceBucket` TEXT NOT NULL, `feedbackUseful` INTEGER, " +
                "`feedbackNote` TEXT, PRIMARY KEY(`matchId`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_matches_userId_matchedAtEpochMs` " +
                "ON `sms_matches` (`userId`, `matchedAtEpochMs`)"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_notification_deliveries` (" +
                "`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `matchId` TEXT NOT NULL, " +
                "`notificationChannel` TEXT NOT NULL, `notificationId` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
                "`postedAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_notification_deliveries_userId_matchId` " +
                "ON `sms_notification_deliveries` (`userId`, `matchId`)"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_pending_proposals` (" +
                "`proposalId` TEXT NOT NULL, `userId` TEXT NOT NULL, `matchId` TEXT NOT NULL, `ruleId` TEXT NOT NULL, " +
                "`summary` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                "`createdAtEpochMs` INTEGER NOT NULL, `resolvedAtEpochMs` INTEGER, PRIMARY KEY(`proposalId`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_pending_proposals_userId_status` " +
                "ON `sms_pending_proposals` (`userId`, `status`)"
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_feedback` (" +
                "`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `matchId` TEXT NOT NULL, `ruleId` TEXT NOT NULL, " +
                "`feedbackType` TEXT NOT NULL, `feedbackNote` TEXT, `createdAtEpochMs` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_feedback_userId_createdAtEpochMs` " +
                "ON `sms_feedback` (`userId`, `createdAtEpochMs`)"
        )
    }
}
