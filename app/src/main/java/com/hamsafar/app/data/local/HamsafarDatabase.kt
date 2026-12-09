package com.hamsafar.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TaskEntity::class,
        ConversationEntity::class,
        ChatMessageEntity::class,
        MessageVersionEntity::class,
        MessageFeedbackEntity::class,
        ConversationSummaryEntity::class,
        ConversationContextLinkEntity::class,
        MemoryRecordEntity::class,
        BaleChatEntity::class,
        BaleMessageEntity::class,
        BaleInsightEntity::class,
        TelemetryEventEntity::class
    ],
    version = 10,
    exportSchema = false
)
abstract class HamsafarDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun conversationDao(): ConversationDao
    abstract fun memoryDao(): MemoryDao
    abstract fun baleSyncDao(): BaleSyncDao
    abstract fun telemetryDao(): TelemetryDao

    companion object {
        @Volatile private var INSTANCE: HamsafarDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN titleCiphertext TEXT")
                db.execSQL("ALTER TABLE tasks ADD COLUMN titleIv TEXT")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS conversations (
                        id TEXT NOT NULL PRIMARY KEY,
                        titleCiphertext TEXT NOT NULL,
                        titleIv TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL,
                        isArchived INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS chat_messages (
                        id TEXT NOT NULL PRIMARY KEY,
                        conversationId TEXT NOT NULL,
                        role TEXT NOT NULL,
                        textCiphertext TEXT NOT NULL,
                        textIv TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        processingState TEXT NOT NULL,
                        FOREIGN KEY(conversationId) REFERENCES conversations(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_chat_messages_conversationId_createdAtMillis " +
                        "ON chat_messages(conversationId, createdAtMillis)"
                )
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS memory_records (
                        id TEXT NOT NULL PRIMARY KEY,
                        recordType TEXT NOT NULL,
                        payloadCiphertext TEXT NOT NULL,
                        payloadIv TEXT NOT NULL,
                        updatedAtMillis INTEGER NOT NULL,
                        isEnabled INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_memory_records_recordType " +
                        "ON memory_records(recordType)"
                )
            }
        }

        /**
         * Adds history pinning and encrypted conversation summaries without deleting
         * existing conversations or messages.
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE conversations ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE conversations ADD COLUMN pinnedAtMillis INTEGER"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_conversations_isPinned_pinnedAtMillis_updatedAtMillis " +
                        "ON conversations(isPinned, pinnedAtMillis, updatedAtMillis)"
                )
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS conversation_summaries (
                        id TEXT NOT NULL PRIMARY KEY,
                        sourceConversationId TEXT NOT NULL,
                        summaryCiphertext TEXT NOT NULL,
                        summaryIv TEXT NOT NULL,
                        generatedAtMillis INTEGER NOT NULL,
                        sourceUpdatedAtMillis INTEGER NOT NULL,
                        sourceMessageCount INTEGER NOT NULL,
                        summarizerVersion TEXT NOT NULL,
                        FOREIGN KEY(sourceConversationId) REFERENCES conversations(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_conversation_summaries_sourceConversationId_generatedAtMillis " +
                        "ON conversation_summaries(sourceConversationId, generatedAtMillis)"
                )
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS conversation_context_links (
                        id TEXT NOT NULL PRIMARY KEY,
                        targetConversationId TEXT NOT NULL,
                        summaryId TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        FOREIGN KEY(targetConversationId) REFERENCES conversations(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(summaryId) REFERENCES conversation_summaries(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_conversation_context_links_targetConversationId_summaryId " +
                        "ON conversation_context_links(targetConversationId, summaryId)"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS bale_chats (
                        id TEXT NOT NULL PRIMARY KEY,
                        titleCiphertext TEXT NOT NULL,
                        titleIv TEXT NOT NULL,
                        isSelected INTEGER NOT NULL DEFAULT 0,
                        lastMessageTimestampMillis INTEGER NOT NULL DEFAULT 0,
                        lastSuccessfulSyncAtMillis INTEGER,
                        discoveredAtMillis INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS bale_messages (
                        id TEXT NOT NULL PRIMARY KEY,
                        chatId TEXT NOT NULL,
                        senderCiphertext TEXT NOT NULL,
                        senderIv TEXT NOT NULL,
                        bodyCiphertext TEXT NOT NULL,
                        bodyIv TEXT NOT NULL,
                        timestampMillis INTEGER NOT NULL,
                        isOutgoing INTEGER NOT NULL,
                        importedAtMillis INTEGER NOT NULL,
                        FOREIGN KEY(chatId) REFERENCES bale_chats(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_bale_messages_chatId_timestampMillis " +
                        "ON bale_messages(chatId, timestampMillis)"
                )
            }
        }

        /** Adds an opt-in metadata-only telemetry queue; existing app data is untouched. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS telemetry_events (
                        id TEXT NOT NULL PRIMARY KEY,
                        installationId TEXT NOT NULL,
                        sessionId TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        hub TEXT NOT NULL,
                        action TEXT NOT NULL,
                        source TEXT NOT NULL,
                        code TEXT,
                        severity TEXT,
                        metricValue INTEGER,
                        appVersion TEXT NOT NULL,
                        webViewVersion TEXT,
                        androidApiLevel INTEGER NOT NULL DEFAULT 0,
                        networkType TEXT NOT NULL DEFAULT 'unknown',
                        createdAtMillis INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_telemetry_events_createdAtMillis ON telemetry_events(createdAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_telemetry_events_installationId_createdAtMillis ON telemetry_events(installationId, createdAtMillis)")
                // Old selections used a title-dependent fallback key. Require users to reselect
                // chats after upgrading; imported messages remain untouched.
                db.execSQL("UPDATE bale_chats SET isSelected = 0")
            }
        }

        /** Adds encrypted compact Bale insights. Existing chats and raw messages are preserved. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS bale_insights (
                        id TEXT NOT NULL PRIMARY KEY,
                        chatId TEXT NOT NULL,
                        type TEXT NOT NULL,
                        payloadCiphertext TEXT NOT NULL,
                        payloadIv TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        expiresAtMillis INTEGER,
                        sourceMessageCount INTEGER NOT NULL,
                        FOREIGN KEY(chatId) REFERENCES bale_chats(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_bale_insights_chatId_createdAtMillis ON bale_insights(chatId, createdAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_bale_insights_type_expiresAtMillis ON bale_insights(type, expiresAtMillis)")
            }
        }

        /** Stores an encrypted same-origin route for each explicitly selected Bale chat. */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE bale_chats ADD COLUMN sourceKeyCiphertext TEXT")
                db.execSQL("ALTER TABLE bale_chats ADD COLUMN sourceKeyIv TEXT")
            }
        }

        /** Tracks successful AI analysis per chat so the periodic worker can rotate fairly. */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE bale_chats ADD COLUMN lastAnalyzedAtMillis INTEGER")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_bale_chats_isSelected_lastAnalyzedAtMillis " +
                        "ON bale_chats(isSelected, lastAnalyzedAtMillis)"
                )
            }
        }

        /** Adds editable/versioned chat messages and device-local feedback without touching old rows. */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN status TEXT NOT NULL DEFAULT 'DONE'")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN activeVersionId TEXT")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN editedAtMillis INTEGER")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN parentMessageId TEXT")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS message_versions (
                        id TEXT NOT NULL PRIMARY KEY,
                        messageId TEXT NOT NULL,
                        contentCiphertext TEXT NOT NULL,
                        contentIv TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        versionIndex INTEGER NOT NULL,
                        tokenCount INTEGER,
                        modelId TEXT,
                        FOREIGN KEY(messageId) REFERENCES chat_messages(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_message_versions_messageId_versionIndex ON message_versions(messageId, versionIndex)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS message_feedback (
                        id TEXT NOT NULL PRIMARY KEY,
                        messageId TEXT NOT NULL,
                        versionId TEXT NOT NULL,
                        rating TEXT NOT NULL,
                        reasonsCiphertext TEXT NOT NULL,
                        reasonsIv TEXT NOT NULL,
                        commentCiphertext TEXT,
                        commentIv TEXT,
                        createdAtMillis INTEGER NOT NULL,
                        synced INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(messageId) REFERENCES chat_messages(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(versionId) REFERENCES message_versions(id)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_message_feedback_messageId_versionId ON message_feedback(messageId, versionId)")
                // Keep chat_messages indexes aligned with ChatMessageEntity. The previous
                // migration created a status index that was not declared in the Room entity.
            }
        }

        /**
         * Removes the undeclared legacy index introduced by MIGRATION_8_9.
         * This is a schema-only change: no conversation or message rows are modified.
         */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "DROP INDEX IF EXISTS index_chat_messages_conversationId_createdAtMillis_status"
                )
            }
        }

        fun getInstance(context: Context): HamsafarDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HamsafarDatabase::class.java,
                    "hamsafar_local.db"
                )
                    .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
                    .addCallback(object : RoomDatabase.Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            // PRAGMA returns a row, so use query() and always close its cursor.
                            db.query("PRAGMA secure_delete=ON").close()
                        }
                    })
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
