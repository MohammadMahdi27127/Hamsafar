package app.hamsafar.android.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Phase 7 (Scanner MVP completion): Room schema for the local-first
 * Scanner store. Mirrors the feature models of `:feature:scanner`
 * (sessions, jobs, findings, permission states, durable sync outbox)
 * and adds the local-only isolation/retention columns:
 *
 * - `ownerKey` — first half of every primary/foreign key (account
 *   isolation, composite-key pattern). Every scanner query is
 *   owner-scoped so switching accounts can never expose another
 *   account's local Scanner data.
 * - `localSnapshotJson` — LOCAL-ONLY device/app snapshot used by the
 *   Scanner UI. It is never part of any server payload (only the
 *   redacted aggregate summary/findings evidence sync).
 *
 * This is the v1 -> v2 migration of [HamsafarDatabase]: existing
 * Planner tables are untouched. No destructive fallback anywhere.
 * The composition root must register [MIGRATION_1_2_SCANNER] on the
 * database builder (deferred with the app DI scaffolding, B-08).
 */

@Entity(
    tableName = "scanner_sessions",
    primaryKeys = ["ownerKey", "id"],
    indices = [Index(value = ["ownerKey", "createdAtEpochMs"])]
)
data class ScannerSessionEntity(
    val ownerKey: String,
    val id: String,
    val deviceId: String?,
    val reportType: String,
    val status: String,
    val summaryJson: String?,
    val startedAtEpochMs: Long?,
    val completedAtEpochMs: Long?,
    val createdAtEpochMs: Long,
    val localSnapshotJson: String?
)

@Entity(
    tableName = "scanner_jobs",
    foreignKeys = [
        ForeignKey(
            entity = ScannerSessionEntity::class,
            parentColumns = ["ownerKey", "id"],
            childColumns = ["ownerKey", "sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class ScannerJobEntity(
    @PrimaryKey val id: String,
    val ownerKey: String,
    val sessionId: String,
    val kind: String,
    val reportType: String,
    val status: String,
    val progressPercent: Int?,
    val errorCode: String?,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "scanner_findings",
    foreignKeys = [
        ForeignKey(
            entity = ScannerSessionEntity::class,
            parentColumns = ["ownerKey", "id"],
            childColumns = ["ownerKey", "sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class ScannerFindingEntity(
    @PrimaryKey val id: String,
    val ownerKey: String,
    val sessionId: String,
    val category: String,
    val severity: String,
    val title: String,
    val description: String?,
    val evidenceJson: String?,
    val confidence: Double?,
    val recommendationJson: String?,
    val status: String,
    val localOnlyRef: String?
)

@Entity(
    tableName = "scanner_permission_states",
    foreignKeys = [
        ForeignKey(
            entity = ScannerSessionEntity::class,
            parentColumns = ["ownerKey", "id"],
            childColumns = ["ownerKey", "sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class ScannerPermissionStateEntity(
    @PrimaryKey val id: String,
    val ownerKey: String,
    val sessionId: String,
    val area: String,
    val state: String,
    val reason: String?,
    val observedAtEpochMs: Long
)

@Entity(
    tableName = "scanner_outbox",
    foreignKeys = [
        ForeignKey(
            entity = ScannerSessionEntity::class,
            parentColumns = ["ownerKey", "id"],
            childColumns = ["ownerKey", "sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class ScannerOutboxEntity(
    @PrimaryKey val id: String,
    val ownerKey: String,
    val sessionId: String,
    val stage: String,
    val bodyJson: String,
    val idempotencyKey: String,
    val attemptCount: Int,
    val createdAtEpochMs: Long
)

/**
 * Blocking DAO (Room synchronous API). The feature adapter exposes
 * the suspending `ScannerLocalStore` contract over these calls;
 * callers must invoke off the main thread (background worker /
 * repository scope), exactly like the Planner store adapter.
 */
@Dao
interface ScannerDao {

    @Query("SELECT * FROM scanner_sessions WHERE ownerKey = :ownerKey AND id = :id LIMIT 1")
    fun getSession(ownerKey: String, id: String): ScannerSessionEntity?

    @Query("SELECT * FROM scanner_sessions WHERE ownerKey = :ownerKey ORDER BY createdAtEpochMs DESC, id DESC")
    fun sessionsForOwner(ownerKey: String): List<ScannerSessionEntity>

    // @Upsert (UPDATE on conflict), NOT @Insert(REPLACE): SQLite
    // REPLACE deletes the conflicting parent row before inserting,
    // and that delete fires the ON DELETE CASCADE of every child
    // table (jobs/findings/permission-states/outbox) — a session
    // upsert must never wipe data saved for that session.
    @Upsert
    fun upsertSession(session: ScannerSessionEntity)

    @Query("SELECT * FROM scanner_findings WHERE ownerKey = :ownerKey AND sessionId = :sessionId ORDER BY rowid")
    fun findingsFor(ownerKey: String, sessionId: String): List<ScannerFindingEntity>

    @Query("DELETE FROM scanner_findings WHERE ownerKey = :ownerKey AND sessionId = :sessionId")
    fun deleteFindingsFor(ownerKey: String, sessionId: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insertFindings(findings: List<ScannerFindingEntity>)

    /** Replace-for-session: a resumed scan can never duplicate findings. */
    @Transaction
    fun replaceFindings(ownerKey: String, sessionId: String, findings: List<ScannerFindingEntity>) {
        deleteFindingsFor(ownerKey, sessionId)
        if (findings.isNotEmpty()) insertFindings(findings)
    }

    @Query("SELECT * FROM scanner_jobs WHERE ownerKey = :ownerKey AND sessionId = :sessionId ORDER BY rowid")
    fun jobsFor(ownerKey: String, sessionId: String): List<ScannerJobEntity>

    @Upsert
    fun upsertJob(job: ScannerJobEntity)

    @Upsert
    fun upsertJobs(jobs: List<ScannerJobEntity>)

    @Query("SELECT * FROM scanner_permission_states WHERE ownerKey = :ownerKey AND sessionId = :sessionId ORDER BY area")
    fun permissionStatesFor(ownerKey: String, sessionId: String): List<ScannerPermissionStateEntity>

    @Query("DELETE FROM scanner_permission_states WHERE ownerKey = :ownerKey AND sessionId = :sessionId")
    fun deletePermissionStatesFor(ownerKey: String, sessionId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertPermissionStates(states: List<ScannerPermissionStateEntity>)

    @Transaction
    fun replacePermissionStates(ownerKey: String, sessionId: String, states: List<ScannerPermissionStateEntity>) {
        deletePermissionStatesFor(ownerKey, sessionId)
        if (states.isNotEmpty()) insertPermissionStates(states)
    }

    @Query("SELECT * FROM scanner_outbox WHERE ownerKey = :ownerKey ORDER BY createdAtEpochMs, id")
    fun outboxForOwner(ownerKey: String): List<ScannerOutboxEntity>

    @Query("SELECT * FROM scanner_outbox WHERE ownerKey = :ownerKey AND id = :id LIMIT 1")
    fun outboxById(ownerKey: String, id: String): ScannerOutboxEntity?

    /** ABORT: a duplicate outbox id is a programming error; the adapter dedupes first. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insertOutbox(entry: ScannerOutboxEntity)

    @Update
    fun updateOutbox(entry: ScannerOutboxEntity)

    @Query("UPDATE scanner_outbox SET attemptCount = attemptCount + 1 WHERE ownerKey = :ownerKey AND id = :id")
    fun bumpAttempt(ownerKey: String, id: String)

    @Query("DELETE FROM scanner_outbox WHERE ownerKey = :ownerKey AND id = :id")
    fun deleteOutbox(ownerKey: String, id: String)
}

/**
 * v1 -> v2: adds the five Scanner tables. Existing Planner tables and
 * data are preserved; no destructive fallback is used anywhere.
 * SQL mirrors the entity declarations above exactly (names, types,
 * nullability, primary keys, foreign keys, index names).
 */
val MIGRATION_1_2_SCANNER: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `scanner_sessions` (`ownerKey` TEXT NOT NULL, `id` TEXT NOT NULL, " +
                "`deviceId` TEXT, `reportType` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                "`summaryJson` TEXT, `startedAtEpochMs` INTEGER, `completedAtEpochMs` INTEGER, " +
                "`createdAtEpochMs` INTEGER NOT NULL, `localSnapshotJson` TEXT, PRIMARY KEY(`ownerKey`, `id`))"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_scanner_sessions_ownerKey_createdAtEpochMs` " +
                "ON `scanner_sessions` (`ownerKey`, `createdAtEpochMs`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `scanner_jobs` (`id` TEXT NOT NULL, `ownerKey` TEXT NOT NULL, " +
                "`sessionId` TEXT NOT NULL, `kind` TEXT NOT NULL, `reportType` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, `progressPercent` INTEGER, `errorCode` TEXT, " +
                "`updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`ownerKey`, `sessionId`) REFERENCES `scanner_sessions`(`ownerKey`, `id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_scanner_jobs_sessionId` ON `scanner_jobs` (`sessionId`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `scanner_findings` (`id` TEXT NOT NULL, `ownerKey` TEXT NOT NULL, " +
                "`sessionId` TEXT NOT NULL, `category` TEXT NOT NULL, `severity` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `description` TEXT, `evidenceJson` TEXT, `confidence` REAL, " +
                "`recommendationJson` TEXT, `status` TEXT NOT NULL, `localOnlyRef` TEXT, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`ownerKey`, `sessionId`) REFERENCES `scanner_sessions`(`ownerKey`, `id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_scanner_findings_sessionId` ON `scanner_findings` (`sessionId`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `scanner_permission_states` (`id` TEXT NOT NULL, `ownerKey` TEXT NOT NULL, " +
                "`sessionId` TEXT NOT NULL, `area` TEXT NOT NULL, `state` TEXT NOT NULL, `reason` TEXT, " +
                "`observedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`ownerKey`, `sessionId`) REFERENCES `scanner_sessions`(`ownerKey`, `id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_scanner_permission_states_sessionId` " +
                "ON `scanner_permission_states` (`sessionId`)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `scanner_outbox` (`id` TEXT NOT NULL, `ownerKey` TEXT NOT NULL, " +
                "`sessionId` TEXT NOT NULL, `stage` TEXT NOT NULL, `bodyJson` TEXT NOT NULL, " +
                "`idempotencyKey` TEXT NOT NULL, `attemptCount` INTEGER NOT NULL, " +
                "`createdAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`ownerKey`, `sessionId`) REFERENCES `scanner_sessions`(`ownerKey`, `id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_scanner_outbox_sessionId` ON `scanner_outbox` (`sessionId`)"
        )
    }
}
