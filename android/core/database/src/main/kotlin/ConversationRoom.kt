package app.hamsafar.android.core.database

/**
 * Room persistence boundary (:core:database) — conversation history.
 *
 * Local-first conversation store (no production backend yet). Design
 * choices for future sync compatibility:
 * - Stable UUID primary keys (client-generated).
 * - Explicit epoch-millis timestamps + per-row `syncVersion` stamp.
 * - Idempotent writes: message inserts use `IGNORE` on the primary key,
 *   so retries can never duplicate a message.
 * - Conversation deletion cascades to its messages only; Planner tasks,
 *   proposals and schedules live in unrelated tables and are untouched.
 *
 * Enum fields are stored as canonical wire strings (never ordinals).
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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(
    tableName = "chat_conversations",
    indices = [
        Index(value = ["updatedAtEpochMs"]),
        Index(value = ["type"]),
        Index(value = ["isDeleted", "updatedAtEpochMs"]),
    ],
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    /** "NORMAL" | "PLANNER" (typed at the feature layer). */
    val type: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val lastMessagePreview: String,
    val messageCount: Int,
    val isArchived: Boolean,
    val isDeleted: Boolean,
    /** True when the user bookmarked (نشان) this conversation from the chat menu. */
    val isBookmarked: Boolean,
    /** True once the user renamed it; automatic title updates must not override. */
    val titleCustomized: Boolean,
    val schemaVersion: Int,
    val syncVersion: Long,
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [ForeignKey(
        entity = ConversationEntity::class,
        parentColumns = ["id"],
        childColumns = ["conversationId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [
        Index(value = ["conversationId", "sequence"]),
    ],
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    /** "user" | "assistant" | "system" */
    val role: String,
    /** Original content (Markdown source preserved verbatim). */
    val content: String,
    /** "text" | "structured_question" | "system" */
    val messageType: String,
    /** JSON array of structured question definitions (nullable). */
    val structuredPayload: String?,
    val sequence: Int,
    val createdAtEpochMs: Long,
    /** "complete" (streaming is never persisted). */
    val status: String,
    val editedAtEpochMs: Long?,
    val syncVersion: Long,
)

/**
 * Locally selected attachment metadata. File bytes are never copied
 * here: [localUri] is a content URI with persisted read permission
 * (or an app-private reference once a stable copy is required).
 * `conversationId`/`messageId` stay null while the attachment sits in
 * the composer and are bound atomically when the user message is sent.
 */
@Entity(
    tableName = "chat_attachments",
    foreignKeys = [ForeignKey(
        entity = ConversationEntity::class,
        parentColumns = ["id"],
        childColumns = ["conversationId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [
        Index(value = ["conversationId"]),
        Index(value = ["messageId"]),
    ],
)
data class ChatAttachmentEntity(
    @PrimaryKey val id: String,
    val conversationId: String?,
    val messageId: String?,
    val displayName: String,
    val mimeType: String,
    val byteSize: Long,
    val localUri: String,
    val createdAtEpochMs: Long,
    /** "local" now; future: "pending_upload" | "uploaded" | "failed". */
    val uploadStatus: String,
    val checksum: String?,
)

/**
 * Durable answer to one structured question in an assistant message.
 * [messageId] is the assistant message that carried the question;
 * [selectedOptionIds] is a JSON string array. The row is keyed by
 * (messageId, questionId) so re-submission can never duplicate it, and
 * cascades with its conversation.
 */
@Entity(
    tableName = "question_answers",
    primaryKeys = ["messageId", "questionId"],
    foreignKeys = [ForeignKey(
        entity = ConversationEntity::class,
        parentColumns = ["id"],
        childColumns = ["conversationId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [
        Index(value = ["conversationId"]),
        Index(value = ["messageId"]),
    ],
)
data class QuestionAnswerEntity(
    val messageId: String,
    val questionId: String,
    val conversationId: String,
    /** JSON array of selected option ids (empty array when none). */
    val selectedOptionIds: String,
    val freeText: String?,
    /** Full formatted answer text sent as the user message. */
    val answerText: String,
    val answeredAtEpochMs: Long,
    /** Id of the user message carrying [answerText] (nullable for legacy rows). */
    val userMessageId: String?,
)

@Dao
interface QuestionAnswerDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(answer: QuestionAnswerEntity): Long

    @Query(
        "SELECT * FROM question_answers WHERE conversationId = :conversationId " +
            "ORDER BY answeredAtEpochMs ASC, messageId ASC, questionId ASC"
    )
    fun forConversation(conversationId: String): List<QuestionAnswerEntity>

    @Query("SELECT * FROM question_answers WHERE messageId = :messageId ORDER BY answeredAtEpochMs ASC")
    fun forMessage(messageId: String): List<QuestionAnswerEntity>
}

@Dao
interface AttachmentDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(attachment: ChatAttachmentEntity): Long

    @Query(
        "UPDATE chat_attachments SET conversationId = :conversationId, " +
            "messageId = :messageId WHERE id IN (:ids)"
    )
    fun bindToMessage(ids: List<String>, conversationId: String, messageId: String)

    @Query(
        "SELECT * FROM chat_attachments WHERE conversationId = :conversationId " +
            "AND messageId IS NOT NULL ORDER BY createdAtEpochMs ASC"
    )
    fun forConversation(conversationId: String): List<ChatAttachmentEntity>

    @Query("DELETE FROM chat_attachments WHERE id = :id")
    fun deleteById(id: String)

    @Query(
        "DELETE FROM chat_attachments WHERE conversationId IS NULL " +
            "AND createdAtEpochMs < :beforeEpochMs"
    )
    fun deleteStalePending(beforeEpochMs: Long)
}

@Dao
interface ConversationDao {

    @Query(
        "SELECT * FROM chat_conversations WHERE isDeleted = 0 AND isArchived = 0 " +
            "ORDER BY updatedAtEpochMs DESC, id DESC"
    )
    fun listVisible(): List<ConversationEntity>

    @Query(
        "SELECT * FROM chat_conversations WHERE isDeleted = 0 " +
            "AND (title LIKE :query ESCAPE '\\' " +
            "OR lastMessagePreview LIKE :query ESCAPE '\\' " +
            "OR id IN (SELECT conversationId FROM chat_messages WHERE content LIKE :query ESCAPE '\\')) " +
            "ORDER BY updatedAtEpochMs DESC, id DESC"
    )
    fun search(query: String): List<ConversationEntity>

    @Query("SELECT * FROM chat_conversations WHERE id = :id LIMIT 1")
    fun getConversation(id: String): ConversationEntity?

    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY sequence ASC")
    fun messagesFor(conversationId: String): List<ChatMessageEntity>

    @Query("SELECT COALESCE(MAX(sequence), -1) FROM chat_messages WHERE conversationId = :conversationId")
    fun maxSequence(conversationId: String): Int

    @Query("SELECT sequence FROM chat_messages WHERE id = :id LIMIT 1")
    fun sequenceOf(id: String): Int?

    @Query("SELECT COUNT(*) FROM chat_messages WHERE conversationId = :conversationId")
    fun messageCount(conversationId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insertConversation(conversation: ConversationEntity)

    /** Returns the rowId, or -1 when the id was already stored (retry-safe). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertMessage(message: ChatMessageEntity): Long

    @Query(
        "UPDATE chat_messages SET content = :content, structuredPayload = :structuredPayload, " +
            "editedAtEpochMs = :editedAtEpochMs, syncVersion = syncVersion + 1 WHERE id = :id"
    )
    fun updateMessageContent(id: String, content: String, structuredPayload: String?, editedAtEpochMs: Long?)

    @Query("DELETE FROM chat_messages WHERE id = :id")
    fun deleteMessageById(id: String)

    /**
     * Removes every message that follows `sequence` in the conversation.
     * Used when an earlier user message is edited: the obsolete branch is
     * dropped so the regenerated reply is appended after the edited turn.
     */
    @Query("DELETE FROM chat_messages WHERE conversationId = :conversationId AND sequence > :sequence")
    fun deleteMessagesAfter(conversationId: String, sequence: Int)

    @Query(
        "UPDATE chat_conversations SET title = :title, titleCustomized = 1, " +
            "updatedAtEpochMs = :updatedAtEpochMs, syncVersion = syncVersion + 1 WHERE id = :id"
    )
    fun setCustomTitle(id: String, title: String, updatedAtEpochMs: Long)

    @Query(
        "UPDATE chat_conversations SET title = :title, syncVersion = syncVersion + 1 " +
            "WHERE id = :id AND titleCustomized = 0"
    )
    fun setAutoTitle(id: String, title: String)

    @Query(
        "UPDATE chat_conversations SET updatedAtEpochMs = :updatedAtEpochMs, " +
            "lastMessagePreview = :preview, messageCount = messageCount + 1, " +
            "syncVersion = syncVersion + 1 WHERE id = :id"
    )
    fun bumpConversation(id: String, preview: String, updatedAtEpochMs: Long)

    @Query(
        "UPDATE chat_conversations SET lastMessagePreview = :preview, syncVersion = syncVersion + 1 " +
            "WHERE id = :id"
    )
    fun setPreview(id: String, preview: String)

    @Query(
        "UPDATE chat_conversations SET isBookmarked = :bookmarked, syncVersion = syncVersion + 1 " +
            "WHERE id = :id"
    )
    fun setBookmarked(id: String, bookmarked: Boolean)

    @Query("DELETE FROM chat_conversations WHERE id = :id")
    fun deleteConversationById(id: String)

    /** Create a conversation and its first message atomically. */
    @Transaction
    fun createWithFirstMessage(conversation: ConversationEntity, firstMessage: ChatMessageEntity) {
        insertConversation(conversation)
        insertMessage(firstMessage)
    }

    /**
     * Idempotent append: a duplicate message id (retry) is ignored and
     * the conversation counters are only bumped for a real insert.
     */
    @Transaction
    fun appendMessage(message: ChatMessageEntity, preview: String, updatedAtEpochMs: Long) {
        val rowId = insertMessage(message)
        if (rowId != -1L) {
            bumpConversation(message.conversationId, preview, updatedAtEpochMs)
        }
    }

    @Transaction
    fun deleteMessageAndDecrement(messageId: String, conversationId: String) {
        deleteMessageById(messageId)
        val remaining = messageCount(conversationId)
        updateCount(conversationId, remaining)
    }

    /** Deletes the trailing branch after an edited message and keeps the count in sync. */
    @Transaction
    fun deleteMessagesAfterAndSyncCount(conversationId: String, sequence: Int) {
        deleteMessagesAfter(conversationId, sequence)
        updateCount(conversationId, messageCount(conversationId))
    }

    @Query("UPDATE chat_conversations SET messageCount = :count, syncVersion = syncVersion + 1 WHERE id = :id")
    fun updateCount(id: String, count: Int)
}

/**
 * v2 -> v3: adds conversation history tables. Existing Planner and
 * Scanner tables/data are preserved; no destructive fallback.
 */
val MIGRATION_2_3_CONVERSATIONS: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chat_conversations` (" +
                "`id` TEXT NOT NULL, `title` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                "`createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, " +
                "`lastMessagePreview` TEXT NOT NULL, `messageCount` INTEGER NOT NULL, " +
                "`isArchived` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL, " +
                "`titleCustomized` INTEGER NOT NULL, `schemaVersion` INTEGER NOT NULL, " +
                "`syncVersion` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_conversations_updatedAtEpochMs` ON `chat_conversations` (`updatedAtEpochMs`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_conversations_type` ON `chat_conversations` (`type`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_conversations_isDeleted_updatedAtEpochMs` ON `chat_conversations` (`isDeleted`, `updatedAtEpochMs`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chat_messages` (" +
                "`id` TEXT NOT NULL, `conversationId` TEXT NOT NULL, `role` TEXT NOT NULL, " +
                "`content` TEXT NOT NULL, `messageType` TEXT NOT NULL, `structuredPayload` TEXT, " +
                "`sequence` INTEGER NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, `editedAtEpochMs` INTEGER, `syncVersion` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`), FOREIGN KEY(`conversationId`) REFERENCES `chat_conversations`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_messages_conversationId_sequence` ON `chat_messages` (`conversationId`, `sequence`)")
    }
}

/**
 * v3 -> v4: adds attachment metadata. Bytes stay in their original
 * content URIs; existing conversations/messages are untouched.
 */
val MIGRATION_3_4_ATTACHMENTS: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chat_attachments` (" +
                "`id` TEXT NOT NULL, `conversationId` TEXT, `messageId` TEXT, " +
                "`displayName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, " +
                "`byteSize` INTEGER NOT NULL, `localUri` TEXT NOT NULL, " +
                "`createdAtEpochMs` INTEGER NOT NULL, `uploadStatus` TEXT NOT NULL, " +
                "`checksum` TEXT, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`conversationId`) REFERENCES `chat_conversations`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_attachments_conversationId` ON `chat_attachments` (`conversationId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_attachments_messageId` ON `chat_attachments` (`messageId`)")
    }
}

/**
 * v4 -> v5: adds durable structured-question answers. Existing
 * conversations/messages are untouched; answers recorded before this
 * schema simply have no row and their cards stay unanswered.
 */
val MIGRATION_4_5_QUESTION_ANSWERS: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `question_answers` (" +
                "`messageId` TEXT NOT NULL, `questionId` TEXT NOT NULL, " +
                "`conversationId` TEXT NOT NULL, `selectedOptionIds` TEXT NOT NULL, " +
                "`freeText` TEXT, `answerText` TEXT NOT NULL, " +
                "`answeredAtEpochMs` INTEGER NOT NULL, `userMessageId` TEXT, " +
                "PRIMARY KEY(`messageId`, `questionId`), " +
                "FOREIGN KEY(`conversationId`) REFERENCES `chat_conversations`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_question_answers_conversationId` ON `question_answers` (`conversationId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_question_answers_messageId` ON `question_answers` (`messageId`)")
    }
}

/**
 * v5 -> v6: adds the conversation bookmark flag (نشان کردن چت).
 * Existing conversations default to not bookmarked.
 */
val MIGRATION_5_6_BOOKMARKED_CONVERSATIONS: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `chat_conversations` ADD COLUMN `isBookmarked` INTEGER NOT NULL DEFAULT 0"
        )
    }
}
