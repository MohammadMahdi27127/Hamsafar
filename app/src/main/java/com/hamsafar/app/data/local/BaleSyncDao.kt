package com.hamsafar.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BaleSyncDao {
    @Query("""
        SELECT c.*, COUNT(m.id) AS messageCount
        FROM bale_chats AS c
        LEFT JOIN bale_messages AS m ON m.chatId = c.id
        GROUP BY c.id
        ORDER BY c.isSelected DESC, c.discoveredAtMillis DESC
    """)
    fun observeChatsWithCount(): Flow<List<BaleChatWithCount>>

    @Query("SELECT COUNT(*) FROM bale_chats WHERE isSelected = 1")
    fun observeSelectedChatCount(): Flow<Int>

    @Query("SELECT * FROM bale_chats WHERE id = :id LIMIT 1")
    suspend fun getChat(id: String): BaleChatEntity?

    @Query("SELECT * FROM bale_chats WHERE isSelected = 1 ORDER BY COALESCE(lastSuccessfulSyncAtMillis, 0) ASC, discoveredAtMillis ASC")
    suspend fun getSelectedChats(): List<BaleChatEntity>

    @Upsert
    suspend fun upsertChat(entity: BaleChatEntity)

    @Query("UPDATE bale_chats SET isSelected = :selected WHERE id = :id")
    suspend fun setSelected(id: String, selected: Boolean)

    @Query("DELETE FROM bale_messages WHERE chatId = :chatId")
    suspend fun deleteMessagesForChat(chatId: String): Int

    @Transaction
    suspend fun setSelectedAndPurgePending(chatId: String, selected: Boolean) {
        setSelected(chatId, selected)
        if (!selected) deleteMessagesForChat(chatId)
    }

    @Transaction
    suspend fun upsertChatAndPurgePendingIfRevoked(entity: BaleChatEntity) {
        upsertChat(entity)
        if (!entity.isSelected) deleteMessagesForChat(entity.id)
    }

    @Query("DELETE FROM bale_chats WHERE id = :id")
    suspend fun deleteChat(id: String)

    /** Foreign-key cascade also removes imported messages and compact insights for this chat. */
    @Query("DELETE FROM bale_chats")
    suspend fun deleteAllChats()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessages(entities: List<BaleMessageEntity>): List<Long>

    @Query("""
        UPDATE bale_chats
        SET lastMessageTimestampMillis = CASE
                WHEN :latestTimestampMillis > lastMessageTimestampMillis THEN :latestTimestampMillis
                ELSE lastMessageTimestampMillis
            END,
            lastSuccessfulSyncAtMillis = :syncAtMillis
        WHERE id = :chatId
    """)
    suspend fun advanceCursor(chatId: String, latestTimestampMillis: Long, syncAtMillis: Long)

    @Transaction
    suspend fun insertBatchAndAdvanceCursor(
        chatId: String,
        entities: List<BaleMessageEntity>,
        latestTimestampMillis: Long,
        syncAtMillis: Long
    ): Int {
        val inserted = if (entities.isEmpty()) emptyList() else insertMessages(entities)
        advanceCursor(chatId, latestTimestampMillis, syncAtMillis)
        return inserted.count { it != -1L }
    }

    @Query("""
        SELECT m.* FROM bale_messages AS m
        INNER JOIN bale_chats AS c ON c.id = m.chatId
        WHERE m.chatId = :chatId AND c.isSelected = 1
        ORDER BY m.timestampMillis DESC LIMIT :limit
    """)
    suspend fun getMessagesForChat(chatId: String, limit: Int): List<BaleMessageEntity>

    /** Only selected chats are made available to a future model analyzer. */
    @Query("""
        SELECT m.* FROM bale_messages AS m
        INNER JOIN bale_chats AS c ON c.id = m.chatId
        WHERE c.isSelected = 1 AND m.chatId = :chatId
        ORDER BY m.timestampMillis DESC, m.importedAtMillis DESC
        LIMIT :limit
    """)
    suspend fun getUnanalyzedMessages(chatId: String, limit: Int): List<BaleMessageEntity>

    @Query("""
        SELECT COUNT(*) FROM bale_messages AS m
        INNER JOIN bale_chats AS c ON c.id = m.chatId
        WHERE c.isSelected = 1 AND m.chatId = :chatId
    """)
    suspend fun countUnanalyzedMessages(chatId: String): Int

    @Query("SELECT COUNT(*) FROM bale_messages WHERE chatId = :chatId AND id IN (:messageIds)")
    suspend fun countExistingMessageIds(chatId: String, messageIds: List<String>): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertInsights(entities: List<BaleInsightEntity>): List<Long>

    @Query("""
        SELECT i.* FROM bale_insights AS i
        INNER JOIN bale_chats AS c ON c.id = i.chatId
        WHERE i.chatId = :chatId AND c.isSelected = 1
          AND (i.expiresAtMillis IS NULL OR i.expiresAtMillis > :nowMillis)
        ORDER BY i.createdAtMillis DESC LIMIT :limit
    """)
    suspend fun getSelectedInsightsForChat(chatId: String, nowMillis: Long, limit: Int): List<BaleInsightEntity>

    @Query("""
        SELECT
            i.id AS id,
            i.chatId AS chatId,
            i.type AS type,
            i.payloadCiphertext AS payloadCiphertext,
            i.payloadIv AS payloadIv,
            i.createdAtMillis AS createdAtMillis,
            i.expiresAtMillis AS expiresAtMillis,
            i.sourceMessageCount AS sourceMessageCount,
            c.titleCiphertext AS chatTitleCiphertext,
            c.titleIv AS chatTitleIv
        FROM bale_insights AS i
        INNER JOIN bale_chats AS c ON c.id = i.chatId
        WHERE c.isSelected = 1
          AND (i.expiresAtMillis IS NULL OR i.expiresAtMillis > :nowMillis)
        ORDER BY i.createdAtMillis DESC, i.id DESC
        LIMIT :limit
    """)
    fun observeSelectedInsights(nowMillis: Long, limit: Int): Flow<List<BaleInsightWithChatEntity>>

    @Query("""
        SELECT
            i.id AS id,
            i.chatId AS chatId,
            i.type AS type,
            i.payloadCiphertext AS payloadCiphertext,
            i.payloadIv AS payloadIv,
            i.createdAtMillis AS createdAtMillis,
            i.expiresAtMillis AS expiresAtMillis,
            i.sourceMessageCount AS sourceMessageCount,
            c.titleCiphertext AS chatTitleCiphertext,
            c.titleIv AS chatTitleIv
        FROM bale_insights AS i
        INNER JOIN bale_chats AS c ON c.id = i.chatId
        WHERE c.isSelected = 1
          AND (i.expiresAtMillis IS NULL OR i.expiresAtMillis > :nowMillis)
        ORDER BY i.createdAtMillis DESC, i.id DESC
        LIMIT :limit OFFSET :offset
    """)
    fun observeSelectedInsightsPage(nowMillis: Long, limit: Int, offset: Int): Flow<List<BaleInsightWithChatEntity>>

    @Query("""
        SELECT
            i.id AS id,
            i.chatId AS chatId,
            i.type AS type,
            i.payloadCiphertext AS payloadCiphertext,
            i.payloadIv AS payloadIv,
            i.createdAtMillis AS createdAtMillis,
            i.expiresAtMillis AS expiresAtMillis,
            i.sourceMessageCount AS sourceMessageCount,
            c.titleCiphertext AS chatTitleCiphertext,
            c.titleIv AS chatTitleIv
        FROM bale_insights AS i
        INNER JOIN bale_chats AS c ON c.id = i.chatId
        WHERE c.isSelected = 1
          AND (i.expiresAtMillis IS NULL OR i.expiresAtMillis > :nowMillis)
        ORDER BY i.createdAtMillis DESC, i.id DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun loadSelectedInsightsPage(nowMillis: Long, limit: Int, offset: Int): List<BaleInsightWithChatEntity>

    @Query("""
        SELECT COUNT(*) FROM bale_insights AS i
        INNER JOIN bale_chats AS c ON c.id = i.chatId
        WHERE c.isSelected = 1
          AND i.type IN ('TASK_CANDIDATE', 'REMINDER', 'COMMITMENT', 'DECISION', 'FOLLOW_UP')
          AND (i.expiresAtMillis IS NULL OR i.expiresAtMillis > :nowMillis)
    """)
    fun observeSelectedActionableInsightCount(nowMillis: Long): Flow<Int>

    @Query("DELETE FROM bale_insights WHERE expiresAtMillis IS NOT NULL AND expiresAtMillis <= :nowMillis")
    suspend fun deleteExpiredInsights(nowMillis: Long): Int

    @Query("DELETE FROM bale_messages WHERE chatId = :chatId AND id IN (:messageIds)")
    suspend fun deleteProcessedMessages(chatId: String, messageIds: List<String>): Int

    @Query("UPDATE bale_chats SET lastAnalyzedAtMillis = :analyzedAtMillis WHERE id = :chatId")
    suspend fun markChatAnalyzed(chatId: String, analyzedAtMillis: Long)

    /** Save encrypted insights, purge raw source rows and advance fair-analysis cursor atomically. */
    @Transaction
    suspend fun commitAnalysisBatch(
        chatId: String,
        insights: List<BaleInsightEntity>,
        processedMessageIds: List<String>,
        analyzedAtMillis: Long
    ): Int {
        if (insights.isNotEmpty()) insertInsights(insights)
        if (processedMessageIds.isEmpty()) return 0
        val deleted = deleteProcessedMessages(chatId, processedMessageIds)
        if (deleted == processedMessageIds.size) markChatAnalyzed(chatId, analyzedAtMillis)
        return deleted
    }

    @Query("SELECT COUNT(*) FROM bale_messages WHERE chatId = :chatId")
    suspend fun countMessages(chatId: String): Int

    @Query("SELECT COUNT(*) FROM bale_messages")
    suspend fun countAllMessages(): Int
}
