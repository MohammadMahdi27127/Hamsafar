package com.hamsafar.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface TelemetryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(event: TelemetryEventEntity)

    @Query("SELECT * FROM telemetry_events ORDER BY createdAtMillis ASC LIMIT :limit")
    suspend fun pending(limit: Int): List<TelemetryEventEntity>

    @Query("DELETE FROM telemetry_events WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM telemetry_events")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM telemetry_events")
    suspend fun count(): Int

    @Query("DELETE FROM telemetry_events WHERE id NOT IN (SELECT id FROM telemetry_events ORDER BY createdAtMillis DESC LIMIT :keep)")
    suspend fun trimToLatest(keep: Int)
}
