package com.hamsafar.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Chat identifiers are one-way hashes; human-readable titles are encrypted at rest. */
@Entity(
    tableName = "bale_chats",
    indices = [Index(value = ["isSelected", "lastAnalyzedAtMillis"])]
)
data class BaleChatEntity(
    @PrimaryKey val id: String,
    val titleCiphertext: String,
    val titleIv: String,
    @ColumnInfo(defaultValue = "0") val isSelected: Boolean = false,
    @ColumnInfo(defaultValue = "0") val lastMessageTimestampMillis: Long = 0L,
    val lastSuccessfulSyncAtMillis: Long? = null,
    val discoveredAtMillis: Long,
    /** Encrypted provider route; nullable for chats saved by older app versions. */
    val sourceKeyCiphertext: String? = null,
    val sourceKeyIv: String? = null,
    val lastAnalyzedAtMillis: Long? = null
)

@Entity(
    tableName = "bale_messages",
    foreignKeys = [
        ForeignKey(
            entity = BaleChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["chatId", "timestampMillis"])]
)
data class BaleMessageEntity(
    @PrimaryKey val id: String,
    val chatId: String,
    val senderCiphertext: String,
    val senderIv: String,
    val bodyCiphertext: String,
    val bodyIv: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean,
    val importedAtMillis: Long
)


data class BaleChatWithCount(
    @Embedded val chat: BaleChatEntity,
    val messageCount: Int
)


/** Compact model-derived facts only. Payload is encrypted; kind and expiry are non-content metadata. */
@Entity(
    tableName = "bale_insights",
    foreignKeys = [
        ForeignKey(
            entity = BaleChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["chatId", "createdAtMillis"]), Index(value = ["type", "expiresAtMillis"])]
)
data class BaleInsightEntity(
    @PrimaryKey val id: String,
    val chatId: String,
    val type: String,
    val payloadCiphertext: String,
    val payloadIv: String,
    val createdAtMillis: Long,
    val expiresAtMillis: Long?,
    val sourceMessageCount: Int
)


data class BaleInsightWithChatEntity(
    val id: String,
    val chatId: String,
    val type: String,
    val payloadCiphertext: String,
    val payloadIv: String,
    val createdAtMillis: Long,
    val expiresAtMillis: Long?,
    val sourceMessageCount: Int,
    val chatTitleCiphertext: String,
    val chatTitleIv: String
)
