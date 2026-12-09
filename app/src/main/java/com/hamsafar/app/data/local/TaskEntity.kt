package com.hamsafar.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Legacy plaintext column is blank for all newly written and migrated rows. */
    val title: String = "",
    val dueAtMillis: Long? = null,
    val reminderAtMillis: Long? = null,
    val isDone: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val googleEventId: String? = null,
    val titleCiphertext: String? = null,
    val titleIv: String? = null
)
