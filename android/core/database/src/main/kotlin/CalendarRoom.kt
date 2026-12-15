package app.hamsafar.android.core.database

/**
 * Room persistence boundary (:core:database) — Smart Calendar schema.
 *
 * Local personal events only (feature:calendar). Planner tasks are NOT
 * copied here: the calendar projects `planner_tasks` rows read-only and
 * keeps the existing Task id as the relationship key — there is no
 * second task system. System occasions (Iranian holidays/catalog) are
 * generated from the versioned in-code dataset, not stored as rows.
 *
 * Canonical storage (Smart Calendar spec): timed events store epoch-ms
 * instants; all-day events store a date-only epoch day. [dateEpochDay]
 * (days since 1970-01-01 in the event timezone) is always present so
 * date placement never depends on display-system conversion. Enum-like
 * fields are stored as canonical wire strings, never ordinals.
 */

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(
    tableName = "calendar_events",
    indices = [
        Index(value = ["dateEpochDay"]),
        Index(value = ["deletedAtEpochMs", "dateEpochDay"]),
    ],
)
data class CalendarEventEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String?,
    /** Wire category: personal (tasks/occasions are never stored here). */
    val category: String,
    val location: String?,
    val allDay: Boolean,
    /** Local calendar day (epoch day in [timezone]); always set. */
    val dateEpochDay: Long,
    /** Timed events only; canonical epoch-ms instants. */
    val startAtEpochMs: Long?,
    val endAtEpochMs: Long?,
    /** IANA timezone id; never collapsed to a device default at rest. */
    val timezone: String,
    /** Wire recurrence: none|daily|weekly|yearly_persian|yearly_hijri|yearly_gregorian */
    val recurrence: String,
    /** Minutes before start; null = no reminder. */
    val reminderOffsetMinutes: Long?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val deletedAtEpochMs: Long?,
)

@Dao
interface CalendarEventDao {
    @Query("SELECT * FROM calendar_events WHERE id = :id")
    fun getById(id: String): CalendarEventEntity?

    @Query("SELECT * FROM calendar_events WHERE deletedAtEpochMs IS NULL ORDER BY dateEpochDay ASC, startAtEpochMs ASC")
    fun listVisible(): List<CalendarEventEntity>

    @Query(
        "SELECT * FROM calendar_events WHERE deletedAtEpochMs IS NULL " +
            "AND dateEpochDay BETWEEN :fromEpochDay AND :toEpochDay " +
            "ORDER BY dateEpochDay ASC, startAtEpochMs ASC"
    )
    fun listBetween(fromEpochDay: Long, toEpochDay: Long): List<CalendarEventEntity>

    @Query(
        "SELECT * FROM calendar_events WHERE deletedAtEpochMs IS NULL " +
            "AND (title LIKE '%' || :query || '%' OR description LIKE '%' || :query || '%') " +
            "ORDER BY dateEpochDay ASC"
    )
    fun search(query: String): List<CalendarEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(event: CalendarEventEntity)

    @Query("UPDATE calendar_events SET deletedAtEpochMs = :atEpochMs, updatedAtEpochMs = :atEpochMs WHERE id = :id")
    fun softDelete(id: String, atEpochMs: Long)
}

/**
 * v6 -> v7: adds the Smart Calendar local-events table. Existing
 * Planner/Scanner/Chat data is untouched; no destructive fallback.
 * (v6 was MIGRATION_5_6_BOOKMARKED_CONVERSATIONS.)
 */
val MIGRATION_6_7_CALENDAR_EVENTS: Migration = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `calendar_events` (" +
                "`id` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT, " +
                "`category` TEXT NOT NULL, `location` TEXT, " +
                "`allDay` INTEGER NOT NULL, `dateEpochDay` INTEGER NOT NULL, " +
                "`startAtEpochMs` INTEGER, `endAtEpochMs` INTEGER, " +
                "`timezone` TEXT NOT NULL, `recurrence` TEXT NOT NULL, " +
                "`reminderOffsetMinutes` INTEGER, `createdAtEpochMs` INTEGER NOT NULL, " +
                "`updatedAtEpochMs` INTEGER NOT NULL, `deletedAtEpochMs` INTEGER, " +
                "PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_calendar_events_dateEpochDay` ON `calendar_events` (`dateEpochDay`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_calendar_events_deletedAtEpochMs_dateEpochDay` ON `calendar_events` (`deletedAtEpochMs`, `dateEpochDay`)")
    }
}
