package com.hamsafar.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("""
        SELECT * FROM conversations
        WHERE id NOT GLOB 'planner_*'
          AND EXISTS (
            SELECT 1 FROM chat_messages
            WHERE chat_messages.conversationId = conversations.id
              AND chat_messages.role = 'USER'
          )
        ORDER BY isPinned DESC, pinnedAtMillis DESC, updatedAtMillis DESC
        LIMIT :limit
    """)
    fun observeConversations(limit: Int): Flow<List<ConversationEntity>>

    @Query("""
        SELECT * FROM conversations
        WHERE id NOT GLOB 'planner_*'
          AND EXISTS (
            SELECT 1 FROM chat_messages
            WHERE chat_messages.conversationId = conversations.id
              AND chat_messages.role = 'USER'
          )
        ORDER BY isPinned DESC, pinnedAtMillis DESC, updatedAtMillis DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun loadConversationPage(offset: Int, limit: Int): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getConversationById(id: String): ConversationEntity?

    @Query("""
        SELECT * FROM conversations
        WHERE (:idPrefix IS NULL AND id NOT GLOB 'planner_*')
           OR (:idPrefix IS NOT NULL AND substr(id, 1, length(:idPrefix)) = :idPrefix)
        ORDER BY updatedAtMillis DESC
        LIMIT 1
    """)
    suspend fun latestConversation(idPrefix: String?): ConversationEntity?

    // @Upsert performs UPDATE for an existing row; REPLACE could delete the parent row
    // and cascade-delete its chat_messages through the foreign key.
    @Upsert
    suspend fun upsertConversation(entity: ConversationEntity)

    @Query("""
        UPDATE conversations
        SET isPinned = :isPinned, pinnedAtMillis = :pinnedAtMillis
        WHERE id = :id
    """)
    suspend fun setPinned(id: String, isPinned: Boolean, pinnedAtMillis: Long?)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Query("DELETE FROM conversations")
    suspend fun deleteAllConversations()

    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY createdAtMillis ASC, id ASC")
    fun observeMessages(conversationId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT COUNT(*) FROM chat_messages WHERE conversationId = :conversationId")
    suspend fun countMessages(conversationId: String): Int

    @Query("""
        SELECT * FROM (
            SELECT * FROM chat_messages
            WHERE conversationId = :conversationId
            ORDER BY createdAtMillis DESC, id DESC
            LIMIT :limit
        )
        ORDER BY createdAtMillis ASC, id ASC
    """)
    fun observeRecentMessages(conversationId: String, limit: Int): Flow<List<ChatMessageEntity>>

    @Query("""
        SELECT * FROM (
            SELECT * FROM chat_messages
            WHERE conversationId = :conversationId
            ORDER BY createdAtMillis DESC, id DESC
            LIMIT :limit
        )
        ORDER BY createdAtMillis ASC, id ASC
    """)
    suspend fun getMessagesForSummary(conversationId: String, limit: Int): List<ChatMessageEntity>

    @Query("""
        SELECT * FROM (
            SELECT * FROM chat_messages
            WHERE conversationId = :conversationId
            ORDER BY createdAtMillis DESC, id DESC
            LIMIT :limit OFFSET :offset
        )
        ORDER BY createdAtMillis ASC, id ASC
    """)
    suspend fun getOlderMessagesPage(
        conversationId: String,
        offset: Int,
        limit: Int
    ): List<ChatMessageEntity>

    @Upsert
    suspend fun upsertMessage(entity: ChatMessageEntity)

    @Query("SELECT * FROM chat_messages WHERE id = :id LIMIT 1")
    suspend fun getMessageById(id: String): ChatMessageEntity?

    @Query("UPDATE chat_messages SET status = :status WHERE id = :id")
    suspend fun setMessageStatus(id: String, status: String)

    @Query("UPDATE chat_messages SET isDeleted = 1 WHERE id = :id")
    suspend fun softDeleteMessage(id: String)

    @Query("SELECT id FROM chat_messages WHERE conversationId = :conversationId AND createdAtMillis > :createdAtMillis AND isDeleted = 0")
    suspend fun getActiveMessageIdsAfter(conversationId: String, createdAtMillis: Long): List<String>

    @Query("UPDATE chat_messages SET isDeleted = 1 WHERE conversationId = :conversationId AND createdAtMillis > :createdAtMillis")
    suspend fun softDeleteMessagesAfter(conversationId: String, createdAtMillis: Long)

    @Query("UPDATE chat_messages SET isDeleted = 0 WHERE id IN (:ids)")
    suspend fun restoreMessages(ids: List<String>)

    @Upsert
    suspend fun upsertVersion(entity: MessageVersionEntity)

    @Query("SELECT * FROM message_versions WHERE messageId = :messageId ORDER BY versionIndex ASC")
    suspend fun getVersions(messageId: String): List<MessageVersionEntity>

    @Query("SELECT * FROM message_versions WHERE id = :versionId LIMIT 1")
    suspend fun getVersionById(versionId: String): MessageVersionEntity?

    @Upsert
    suspend fun upsertFeedback(entity: MessageFeedbackEntity)

    @Query("SELECT * FROM message_feedback WHERE messageId = :messageId AND versionId = :versionId LIMIT 1")
    suspend fun getFeedback(messageId: String, versionId: String): MessageFeedbackEntity?

    @Query("DELETE FROM message_feedback WHERE messageId = :messageId AND versionId = :versionId AND rating = :rating")
    suspend fun removeFeedback(messageId: String, versionId: String, rating: String)

    @Query("DELETE FROM message_feedback WHERE messageId = :messageId AND versionId = :versionId")
    suspend fun clearFeedback(messageId: String, versionId: String)

    @Query("UPDATE chat_messages SET activeVersionId = :versionId, textCiphertext = :ciphertext, textIv = :iv, status = :status WHERE id = :messageId")
    suspend fun activateVersion(messageId: String, versionId: String, ciphertext: String, iv: String, status: String)

    @Query("UPDATE conversations SET updatedAtMillis = :updatedAtMillis WHERE id = :conversationId")
    suspend fun touchConversation(conversationId: String, updatedAtMillis: Long)

    @Query("DELETE FROM conversation_summaries WHERE sourceConversationId = :conversationId")
    suspend fun invalidateSummariesForSource(conversationId: String)

    @Transaction
    suspend fun saveMessageAndTouchConversation(entity: ChatMessageEntity) {
        upsertMessage(entity)
        touchConversation(entity.conversationId, entity.createdAtMillis)
        // A summary is a snapshot. A new message invalidates it and its dependent links.
        invalidateSummariesForSource(entity.conversationId)
    }

    @Query("""
        SELECT * FROM conversation_summaries
        WHERE sourceConversationId = :conversationId
        ORDER BY generatedAtMillis DESC
        LIMIT 1
    """)
    suspend fun latestSummary(conversationId: String): ConversationSummaryEntity?

    @Query("SELECT * FROM conversation_summaries WHERE id = :id LIMIT 1")
    suspend fun getSummaryById(id: String): ConversationSummaryEntity?

    @Upsert
    suspend fun upsertSummary(entity: ConversationSummaryEntity)

    @Transaction
    suspend fun saveSummaryIfSourceUnchanged(entity: ConversationSummaryEntity): Boolean {
        val source = getConversationById(entity.sourceConversationId) ?: return false
        val currentMessageCount = countMessages(entity.sourceConversationId)
        if (
            source.updatedAtMillis != entity.sourceUpdatedAtMillis ||
            currentMessageCount != entity.sourceMessageCount
        ) {
            return false
        }
        invalidateSummariesForSource(entity.sourceConversationId)
        upsertSummary(entity)
        return true
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertContextLink(entity: ConversationContextLinkEntity)

    @Query("""
        SELECT s.* FROM conversation_summaries AS s
        INNER JOIN conversation_context_links AS l ON l.summaryId = s.id
        WHERE l.targetConversationId = :targetConversationId
        ORDER BY l.createdAtMillis ASC
    """)
    suspend fun getAttachedSummaries(targetConversationId: String): List<ConversationSummaryEntity>
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_records WHERE recordType = :type ORDER BY updatedAtMillis DESC")
    fun observeByType(type: String): Flow<List<MemoryRecordEntity>>

    @Query("SELECT * FROM memory_records WHERE recordType = :type ORDER BY updatedAtMillis DESC")
    suspend fun getByType(type: String): List<MemoryRecordEntity>

    @Query("SELECT * FROM memory_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MemoryRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MemoryRecordEntity)

    @Query("DELETE FROM memory_records WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM memory_records WHERE recordType = :type")
    suspend fun deleteByType(type: String)

    @Query("DELETE FROM memory_records")
    suspend fun clearAll()
}
