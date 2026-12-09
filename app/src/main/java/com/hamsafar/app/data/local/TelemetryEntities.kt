package com.hamsafar.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Metadata-only telemetry. Never store message text, contact names, URLs, cookies or tokens here. */
@Entity(
    tableName = "telemetry_events",
    indices = [Index(value = ["createdAtMillis"]), Index(value = ["installationId", "createdAtMillis"])]
)
data class TelemetryEventEntity(
    @PrimaryKey val id: String,
    val installationId: String,
    val sessionId: String,
    /** usage | diagnostic | performance */
    val kind: String,
    /** A fixed app module key, e.g. home, tasks, plugins, bale. */
    val hub: String,
    /** Fixed event name, never free-form user input. */
    val action: String,
    /** Fixed technical source, e.g. webview, app, database. */
    val source: String,
    /** Sanitized code only, never exception messages or stack traces. */
    val code: String?,
    val severity: String?,
    val metricValue: Long?,
    val appVersion: String,
    val webViewVersion: String?,
    @ColumnInfo(defaultValue = "0") val androidApiLevel: Int,
    @ColumnInfo(defaultValue = "'unknown'") val networkType: String,
    val createdAtMillis: Long
)
