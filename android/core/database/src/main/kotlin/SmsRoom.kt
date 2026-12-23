package app.hamsafar.android.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Phase 8 (SMS Intelligence): SMS intelligence schema.
 *
 * Tables added (no existing tables modified):
 *
 * - `sms_messages` — raw SMS body records with retention limits; each row
 *   has a TTL column for automatic expiry. Messages are kept only as long as
 *   needed for local rule evaluation and retention policy; then purged.
 *   The complete body is NEVER transmitted to any remote endpoint.
 *
 * - `sms_rules` — persisted monitoring rule definitions (versioned schema,
 *   lifecycle status, approved conditions, authorized actions). Reference
 *   only; the authoritative source is the Android device local store.
 *
 * - `sms_rule_executions` — one row per rule-against-message evaluation
 *   result (sanitized, no raw body).
 *
 * - `sms_matches` — record of messages that matched one or more active rules
 *   (structured extraction only).
 *
 * - `sms_notification_deliveries` — persistent dedup tracking for
 *   notification posting.
 *
 * - `sms_pending_proposals` — proposals created from SMS extraction, awaiting
 *   user approval before Planner integration.
 *
 * - `sms_feedback` — user feedback entries on matches; input to Learning
 *   Memory lifecycle.
 *
 * The composition root must register [MIGRATION_7_8_SMS] on the database
 * builder (deferred with the app DI scaffolding, B-08).
 *
 * No destructive fallback is used anywhere. The existing Planner, Calendar,
 * Conversation, and Scanner tables are untouched.
 */

/**
 * Raw SMS body retention record. Kept only as long as the retention policy
 * permits; purged automatically or on user request.
 */
@Entity(
    tableName = "sms_messages",
    indices = [Index(value = ["userId", "receivedAtEpochMs"])]
)
data class SmsMessageEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val sender: String,
    val body: String,
    val receivedAtEpochMs: Long,
    val retentionExpiryEpochMs: Long,
    var status: String = "active" // active | purged
)

/** Persisted monitoring rule definition. Versioned schema for forward compat. */
@Entity(
    tableName = "sms_rules",
    indices = [Index(value = ["userId", "status"])]
)
data class SmsRuleEntity(
    @PrimaryKey val ruleId: String,
    val userId: String,
    val name: String,
    val status: String, // active | paused | deleted | failed
    val schemaVersion: Int,
    val conditionsJson: String, // versioned rule spec JSON
    val actionsJson: String,
    val createdInstruction: String?,
    val approvedAtEpochMs: Long?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

/** One rule-against-message evaluation execution. */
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

/** Message that matched one or more active rules (sanitized extraction). */
@Entity(
    tableName = "sms_matches",
    indices = [Index(value = ["userId", "matchedAtEpochMs"])]
)
data class SmsMatchEntity(
    @PrimaryKey val matchId: String,
    val userId: String,
    val ruleId: String,
    val recordId: String, // sms_messages id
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
    var resolvedAtEpochMs: Long? = null
)

/** User feedback entry on a match — input to Learning Memory lifecycle. */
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
 * suspending [SmsLocalStore] contract over these calls; callers must invoke
 * off the main thread (background worker / repository scope), exactly like
 * the Planner store adapter.
 */
@Dao
interface SmsDao {

    // -- raw messages -------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMessage(msg: SmsMessageEntity)

    @Query("SELECT * FROM sms_messages WHERE userId = :userId ORDER BY receivedAtEpochMs DESC LIMIT 1")
    fun latestMessage(userId: String): SmsMessageEntity?

    @Query("SELECT * FROM sms_messages WHERE userId = :userId AND status = 'active' ORDER BY receivedAtEpochMs DESC LIMIT 50")
    fun recentMessages(userId: String): List<SmsMessageEntity>

    @Query("DELETE FROM sms_messages WHERE status = 'purged' AND receivedAtEpochMs < :cutoff")
    fun purgeMessages(cutoff: Long)

    @Query("UPDATE sms_messages SET status = 'purged' WHERE id IN ("
        + "SELECT id FROM sms_messages WHERE receivedAtEpochMs < :cutoff AND status = 'active')")
    fun markMessagesPurged(cutoff: Long)

    // -- rules --------------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertRule(rule: SmsRuleEntity)

    @Query("SELECT * FROM sms_rules WHERE userId = :userId AND ruleId = :ruleId LIMIT 1")
    fun ruleById(userId: String, ruleId: String): SmsRuleEntity?

    @Query("SELECT * FROM sms_rules WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
    fun rulesForUser(userId: String): List<SmsRuleEntity>

    @Query("UPDATE sms_rules SET status = :status WHERE userId = :userId AND ruleId = :ruleId")
    fun setRuleStatus(userId: String, ruleId: String, status: String)

    // -- executions ---------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertExecution(exec: SmsRuleExecutionEntity)

    @Query("SELECT * FROM sms_rule_executions WHERE userId = :userId AND ruleId = :ruleId ORDER BY startedAtEpochMs DESC LIMIT 50")
    fun executionsForRule(userId: String, ruleId: String): List<SmsRuleExecutionEntity>

    @Query("SELECT * FROM sms_rule_executions WHERE userId = :userId ORDER BY startedAtEpochMs DESC LIMIT 100")
    fun recentExecutions(userId: String): List<SmsRuleExecutionEntity>

    // -- matches ------------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMatch(match: SmsMatchEntity)

    @Query("SELECT * FROM sms_matches WHERE userId = :userId AND ruleId = :ruleId ORDER BY matchedAtEpochMs DESC LIMIT 50")
    fun matchesForRule(userId: String, ruleId: String): List<SmsMatchEntity>

    @Query("SELECT * FROM sms_matches WHERE userId = :userId ORDER BY matchedAtEpochMs DESC LIMIT 100")
    fun recentMatches(userId: String): List<SmsMatchEntity>

    @Query("UPDATE sms_matches SET feedbackUseful = :useful, feedbackNote = :note WHERE matchId = :matchId")
    fun updateMatchFeedback(matchId: String, useful: Boolean?, note: String?)

    // -- notification deliveries --------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertNotificationDelivery(delivery: SmsNotificationDeliveryEntity)

    @Query("SELECT * FROM sms_notification_deliveries WHERE userId = :userId AND matchId = :matchId LIMIT 1")
    fun notificationByMatchId(userId: String, matchId: String): SmsNotificationDeliveryEntity?

    @Query("SELECT * FROM sms_notification_deliveries WHERE userId = :userId ORDER BY postedAtEpochMs DESC LIMIT 100")
    fun recentNotifications(userId: String): List<SmsNotificationDeliveryEntity>

    @Query("UPDATE sms_notification_deliveries SET status = :status, updatedAtEpochMs = :now WHERE id = :id")
    fun updateNotificationStatus(deliveryId: String, status: String, now: Long)

    // -- pending proposals --------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertPendingProposal(proposal: SmsPendingProposalEntity)

    @Query("SELECT * FROM sms_pending_proposals WHERE userId = :userId AND matchId = :matchId LIMIT 1")
    fun pendingProposalById(userId: String, matchId: String): SmsPendingProposalEntity?

    @Query("SELECT * FROM sms_pending_proposals WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
    fun pendingProposals(userId: String): List<SmsPendingProposalEntity>

    @Query("UPDATE sms_pending_proposals SET status = :status, resolvedAtEpochMs = :now WHERE proposalId = :proposalId")
    fun updateProposalStatus(proposalId: String, status: String, now: Long)

    // -- feedback -----------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertFeedback(feedback: SmsFeedbackEntity)

    @Query("SELECT * FROM sms_feedback WHERE userId = :userId AND matchId = :matchId LIMIT 1")
    fun feedbackForMatch(userId: String, matchId: String): SmsFeedbackEntity?

    @Query("SELECT * FROM sms_feedback WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 50")
    fun recentFeedback(userId: String): List<SmsFeedbackEntity>
}

/**
 * v7 -> v8: adds SMS intelligence schema tables. Existing Planner,
 * Calendar, Conversation, Scanner tables are untouched.
 */
val MIGRATION_7_8_SMS: Migration = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_messages` (`id` TEXT NOT NULL, " +
            "`userId` TEXT NOT NULL, `sender` TEXT NOT NULL, `body` TEXT NOT NULL, " +
            "`receivedAtEpochMs` INTEGER NOT NULL, `retentionExpiryEpochMs` INTEGER NOT NULL, " +
            "`status` TEXT NOT NULL DEFAULT 'active', PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_messages_userId_receivedAtEpochMs` " +
                "ON `sms_messages` (`userId`, `receivedAtEpochMs`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_rules` (`ruleId` TEXT NOT NULL, " +
            "`userId` TEXT NOT NULL, `name` TEXT, `status` TEXT, `schemaVersion` INTEGER, " +
            "`conditionsJson` TEXT, `actionsJson` TEXT, `createdInstruction` TEXT, " +
            "`approvedAtEpochMs` INTEGER, `createdAtEpochMs` INTEGER NOT NULL, " +
            "`updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`ruleId`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_rules_userId_status` " +
                "ON `sms_rules` (`userId`, `status`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_rule_executions` (`id` TEXT NOT NULL, " +
            "`userId` TEXT NOT NULL, `ruleId` TEXT NOT NULL, `recordId` TEXT NOT NULL, " +
            "`startedAtEpochMs` INTEGER NOT NULL, `completedAtEpochMs` INTEGER, " +
            "`outcome` TEXT, `confidenceScore` REAL, `errorCode` TEXT, `detailJson` TEXT, " +
            "PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_rule_executions_userId_startedAtEpochMs` " +
                "ON `sms_rule_executions` (`userId`, `startedAtEpochMs`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_matches` (`matchId` TEXT NOT NULL, " +
            "`userId` TEXT NOT NULL, `ruleId` TEXT NOT NULL, `recordId` TEXT NOT NULL, " +
            "`matchedAtEpochMs` INTEGER NOT NULL, `extractionJson` TEXT NOT NULL, " +
            "`confidenceScore` REAL NOT NULL, `confidenceBucket` TEXT NOT NULL, " +
            "`feedbackUseful` INTEGER, `feedbackNote` TEXT, PRIMARY KEY(`matchId`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_matches_userId_matchedAtEpochMs` " +
                "ON `sms_matches` (`userId`, `matchedAtEpochMs`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_notification_deliveries` (`id` TEXT NOT NULL, " +
            "`userId` TEXT NOT NULL, `matchId` TEXT NOT NULL, `notificationChannel` TEXT NOT NULL, " +
            "`notificationId` INTEGER NOT NULL, `status` TEXT NOT NULL DEFAULT 'posted', " +
            "`postedAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_notification_deliveries_userId_matchId` " +
                "ON `sms_notification_deliveries` (`userId`, `matchId`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_pending_proposals` (`proposalId` TEXT NOT NULL, " +
            "`userId` TEXT NOT NULL, `matchId` TEXT NOT NULL, `ruleId` TEXT NOT NULL, " +
            "`summary` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `status` TEXT NOT NULL DEFAULT 'pending', " +
            "`createdAtEpochMs` INTEGER NOT NULL, `resolvedAtEpochMs` INTEGER, PRIMARY KEY(`proposalId`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_pending_proposals_userId_status` " +
                "ON `sms_pending_proposals` (`userId`, `status`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sms_feedback` (`id` TEXT NOT NULL, " +
            "`userId` TEXT NOT NULL, `matchId` TEXT NOT NULL, `ruleId` TEXT NOT NULL, " +
            "`feedbackType` TEXT NOT NULL, `feedbackNote` TEXT, `createdAtEpochMs` INTEGER NOT NULL, " +
            "PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_sms_feedback_userId_createdAtEpochMs` " +
                "ON `sms_feedback` (`userId`, `createdAtEpochMs`)"
        )
    }
}