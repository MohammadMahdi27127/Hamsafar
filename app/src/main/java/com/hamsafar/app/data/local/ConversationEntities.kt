package com.hamsafar.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "conversations",
    indices = [Index(value = ["isPinned", "pinnedAtMillis", "updatedAtMillis"])]
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val titleCiphertext: String,
    val titleIv: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val isArchived: Boolean = false,
    @ColumnInfo(defaultValue = "0") val isPinned: Boolean = false,
    val pinnedAtMillis: Long? = null
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["conversationId", "createdAtMillis"])]
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val textCiphertext: String,
    val textIv: String,
    val createdAtMillis: Long,
    val processingState: String,
    @androidx.room.ColumnInfo(defaultValue = "'DONE'") val status: String = "DONE",
    val activeVersionId: String? = null,
    val editedAtMillis: Long? = null,
    @ColumnInfo(defaultValue = "0") val isDeleted: Boolean = false,
    val parentMessageId: String? = null
)

@Entity(
    tableName = "conversation_summaries",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceConversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sourceConversationId", "generatedAtMillis"])]
)
data class ConversationSummaryEntity(
    @PrimaryKey val id: String,
    val sourceConversationId: String,
    val summaryCiphertext: String,
    val summaryIv: String,
    val generatedAtMillis: Long,
    val sourceUpdatedAtMillis: Long,
    val sourceMessageCount: Int,
    val summarizerVersion: String
)

@Entity(
    tableName = "conversation_context_links",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["targetConversationId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ConversationSummaryEntity::class,
            parentColumns = ["id"],
            childColumns = ["summaryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["targetConversationId", "summaryId"], unique = true)]
)
data class ConversationContextLinkEntity(
    @PrimaryKey val id: String,
    val targetConversationId: String,
    val summaryId: String,
    val createdAtMillis: Long
)

@Entity(tableName = "memory_records", indices = [Index(value = ["recordType"])])
data class MemoryRecordEntity(
    @PrimaryKey val id: String,
    val recordType: String,
    val payloadCiphertext: String,
    val payloadIv: String,
    val updatedAtMillis: Long,
    val isEnabled: Boolean = true
)


@Entity(
    tableName = "message_versions",
    foreignKeys = [
        ForeignKey(
            entity = ChatMessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["messageId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["messageId", "versionIndex"], unique = true)]
)
data class MessageVersionEntity(
    @PrimaryKey val id: String,
    val messageId: String,
    val contentCiphertext: String,
    val contentIv: String,
    val createdAtMillis: Long,
    val versionIndex: Int,
    val tokenCount: Int? = null,
    val modelId: String? = null
)

@Entity(
    tableName = "message_feedback",
    foreignKeys = [
        ForeignKey(
            entity = ChatMessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["messageId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MessageVersionEntity::class,
            parentColumns = ["id"],
            childColumns = ["versionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["messageId", "versionId"], unique = true)]
)
data class MessageFeedbackEntity(
    @PrimaryKey val id: String,
    val messageId: String,
    val versionId: String,
    val rating: String,
    val reasonsCiphertext: String,
    val reasonsIv: String,
    val commentCiphertext: String?,
    val commentIv: String?,
    val createdAtMillis: Long,
    @ColumnInfo(defaultValue = "0") val synced: Boolean = false
)
