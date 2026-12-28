package app.hamsafar.android.core.database

/**
 * Room persistence boundary (:core:database) — Planner schema.
 *
 * Dependency note (B-08, architect-approved): these sources use
 * `androidx.room` APIs with Room 2.7.2 (runtime + KSP compiler,
 * KSP 2.1.21-2.0.2 / KSP2) declared in `gradle/libs.versions.toml`.
 *
 * Device-local schema (single installed user): server `user_id` is
 * not stored; the authenticated identity is implicit to the install
 * (ANDROID_DATA_CONTRACT). Enum-typed fields are stored as their
 * canonical wire strings (never ordinals).
 */

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction

@Entity(
    tableName = "planner_tasks",
    indices = [Index(value = ["status", "dueAtEpochMs"])],
)
data class PlannerTaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String?,
    val status: String,
    val priority: Int,
    val startAtEpochMs: Long?,
    val dueAtEpochMs: Long?,
    val timezone: String,
    val allDay: Boolean,
    val version: Long,
    val completedAtEpochMs: Long?,
    val deletedAtEpochMs: Long?,
)

@Entity(
    tableName = "planner_reminders",
    foreignKeys = [ForeignKey(
        entity = PlannerTaskEntity::class, parentColumns = ["id"],
        childColumns = ["taskId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["taskId", "remindAtEpochMs"])],
)
data class PlannerReminderEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val remindAtEpochMs: Long,
    val timezone: String,
    val status: String,
    val deliveryChannel: String,
    val reminderType: String,
    val version: Long,
)

@Entity(tableName = "planning_proposals")
data class PlanningProposalEntity(
    @PrimaryKey val id: String,
    val status: String,
    val summary: String,
    val version: Long,
    val expiresAtEpochMs: Long?,
)

@Entity(
    tableName = "proposal_items",
    foreignKeys = [ForeignKey(
        entity = PlanningProposalEntity::class, parentColumns = ["id"],
        childColumns = ["proposalId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["proposalId", "position"])],
)
data class ProposalItemEntity(
    @PrimaryKey val id: String,
    val proposalId: String,
    val itemType: String,
    /** ProposalItemPayload serialized with the module JSON codec. */
    val payloadJson: String,
    val schemaVersion: String,
    val position: Int,
    val validationStatus: String,
)

@Entity(
    tableName = "sync_outbox",
    indices = [Index(value = ["state"])],
)
data class OutboxOperationEntity(
    @PrimaryKey val operationId: String,
    val deviceId: String,
    val entityType: String,
    val entityId: String,
    val operation: String,
    val baseVersion: Long?,
    /** Operation payload serialized as JSON (payload_schema_versioned). */
    val payloadJson: String,
    val payloadSchemaVersion: String,
    val state: String,
    val attemptCount: Int,
    val createdAtEpochMs: Long,
)

@Entity(tableName = "sync_conflicts_local")
data class LocalSyncConflictEntity(
    @PrimaryKey val id: String,
    val entityType: String,
    val entityId: String,
    val baseVersion: Long?,
    val serverVersion: Long,
    /** JSON array of conflicting field names. */
    val conflictingFieldsJson: String,
    /** Server snapshot JSON (for keep-server resolution); nullable. */
    val serverPayloadJson: String?,
)

/** Pull dedupe log: each (entity, version) applied at most once. */
@Entity(tableName = "applied_changes", primaryKeys = ["entityType", "entityId", "entityVersion"])
data class AppliedChangeEntity(
    val entityType: String,
    val entityId: String,
    val entityVersion: Long,
)

/** Single-row pull cursor store (id always 1). */
@Entity(tableName = "sync_cursor")
data class SyncCursorEntity(
    @PrimaryKey val id: Int = 1,
    val cursor: String,
)

@Dao
interface PlannerTaskDao {
    @Query("SELECT * FROM planner_tasks WHERE id = :id")
    fun getById(id: String): PlannerTaskEntity?

    @Query("SELECT * FROM planner_tasks WHERE deletedAtEpochMs IS NULL ORDER BY dueAtEpochMs ASC")
    fun listVisible(): List<PlannerTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(task: PlannerTaskEntity)

    @Query("SELECT * FROM planner_reminders WHERE taskId = :taskId ORDER BY remindAtEpochMs ASC")
    fun remindersFor(taskId: String): List<PlannerReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertReminder(reminder: PlannerReminderEntity)
}

@Dao
interface PlanningProposalDao {
    @Query("SELECT * FROM planning_proposals WHERE id = :id")
    fun getById(id: String): PlanningProposalEntity?

    @Query("SELECT * FROM planning_proposals ORDER BY rowid DESC")
    fun listAll(): List<PlanningProposalEntity>

    @Query("SELECT * FROM proposal_items WHERE proposalId = :proposalId ORDER BY position ASC")
    fun itemsFor(proposalId: String): List<ProposalItemEntity>

    @Transaction
    fun upsertWithItems(proposal: PlanningProposalEntity, items: List<ProposalItemEntity>) {
        upsertProposal(proposal)
        deleteItems(proposal.id)
        items.forEach { upsertItem(it) }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertProposal(proposal: PlanningProposalEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertItem(item: ProposalItemEntity)

    @Query("DELETE FROM proposal_items WHERE proposalId = :proposalId")
    fun deleteItems(proposalId: String)
}

@Dao
interface SyncOutboxDao {
    @Query("SELECT * FROM sync_outbox WHERE state NOT IN ('completed', 'cancelled') ORDER BY createdAtEpochMs ASC, operationId ASC")
    fun pending(): List<OutboxOperationEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insert(operation: OutboxOperationEntity)

    @Query("UPDATE sync_outbox SET state = :state, attemptCount = :attemptCount WHERE operationId = :operationId")
    fun updateState(operationId: String, state: String, attemptCount: Int)

    @Query("UPDATE sync_outbox SET payloadJson = :payloadJson WHERE operationId = :operationId")
    fun updatePayload(operationId: String, payloadJson: String)

    @Query("SELECT * FROM sync_conflicts_local ORDER BY rowid ASC")
    fun conflicts(): List<LocalSyncConflictEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertConflict(conflict: LocalSyncConflictEntity)

    @Query("SELECT serverPayloadJson FROM sync_conflicts_local WHERE id = :id")
    fun conflictPayload(id: String): String?

    @Query("DELETE FROM sync_conflicts_local WHERE id = :id")
    fun deleteConflict(id: String)

    /** Returns the new row id, or -1 when the change was already applied. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertApplied(change: AppliedChangeEntity): Long

    @Query("DELETE FROM applied_changes WHERE entityType = :entityType AND entityId = :entityId AND entityVersion = :entityVersion")
    fun deleteApplied(entityType: String, entityId: String, entityVersion: Long)

    @Query("SELECT cursor FROM sync_cursor WHERE id = 1")
    fun cursor(): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun setCursor(row: SyncCursorEntity)
}

/**
 * App Room database. Only the Planner schema exists so far (other
 * features add their entities with the next schema version + a
 * Migration — never destructive fallback in production).
 * Versioned Room schemas are exported under `schemas/` for parity tests.
 */
    @Database(
        entities = [
            PlannerTaskEntity::class,
            PlannerReminderEntity::class,
            PlanningProposalEntity::class,
            ProposalItemEntity::class,
            OutboxOperationEntity::class,
            LocalSyncConflictEntity::class,
            AppliedChangeEntity::class,
            SyncCursorEntity::class,
            ScannerSessionEntity::class,
            ScannerJobEntity::class,
            ScannerFindingEntity::class,
            ScannerPermissionStateEntity::class,
            ScannerOutboxEntity::class,
            ConversationEntity::class,
            ChatMessageEntity::class,
            ChatAttachmentEntity::class,
            QuestionAnswerEntity::class,
            CalendarEventEntity::class,
            // SMS intelligence (Phase 8):
            SmsMessageEntity::class,
            SmsRuleEntity::class,
            SmsRuleExecutionEntity::class,
            SmsMatchEntity::class,
            SmsNotificationDeliveryEntity::class,
            SmsPendingProposalEntity::class,
            SmsFeedbackEntity::class,
            SmsAccountStateEntity::class,
            SmsAnalysisEntity::class,
        ],
        version = 10,
        exportSchema = true,
    )
abstract class HamsafarDatabase : RoomDatabase() {
    abstract fun plannerTasks(): PlannerTaskDao
    abstract fun scannerDao(): ScannerDao
    abstract fun planningProposals(): PlanningProposalDao
    abstract fun syncOutbox(): SyncOutboxDao
    abstract fun conversations(): ConversationDao
    abstract fun attachments(): AttachmentDao
    abstract fun questionAnswers(): QuestionAnswerDao
    abstract fun calendarEvents(): CalendarEventDao
    abstract fun smsDao(): SmsDao
}
