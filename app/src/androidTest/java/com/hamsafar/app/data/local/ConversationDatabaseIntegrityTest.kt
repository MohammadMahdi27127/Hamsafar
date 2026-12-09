package com.hamsafar.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ConversationDatabaseIntegrityTest {


    @Test
    fun chatMessagesSchemaDoesNotContainUndeclaredStatusIndex() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(
            context,
            HamsafarDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val indexNames = database.openHelper.readableDatabase
                .query("PRAGMA index_list('chat_messages')")
                .use { cursor ->
                    buildSet {
                        val nameColumn = cursor.getColumnIndexOrThrow("name")
                        while (cursor.moveToNext()) add(cursor.getString(nameColumn))
                    }
                }

            assertFalse(
                "The legacy status index must not exist in the Room entity schema",
                "index_chat_messages_conversationId_createdAtMillis_status" in indexNames
            )
            assertTrue(
                "The declared conversation/time index must exist",
                "index_chat_messages_conversationId_createdAtMillis" in indexNames
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun updatingConversationDoesNotCascadeDeleteItsMessages() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(
            context,
            HamsafarDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val dao = database.conversationDao()
            val conversationId = UUID.randomUUID().toString()
            val conversation = ConversationEntity(
                id = conversationId,
                titleCiphertext = "cipher",
                titleIv = "iv",
                createdAtMillis = 1L,
                updatedAtMillis = 1L
            )
            dao.upsertConversation(conversation)
            dao.upsertMessage(
                ChatMessageEntity(
                    id = UUID.randomUUID().toString(),
                    conversationId = conversationId,
                    role = "USER",
                    textCiphertext = "cipher",
                    textIv = "iv",
                    createdAtMillis = 2L,
                    processingState = "PROCESSED"
                )
            )

            dao.upsertConversation(conversation.copy(titleCiphertext = "new-cipher"))

            assertEquals(1, dao.observeMessages(conversationId).first().size)
        } finally {
            database.close()
        }
    }

    @Test
    fun deletingSourceConversationCascadesToSummaryAndContextLinks() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(
            context,
            HamsafarDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val dao = database.conversationDao()
            val sourceId = UUID.randomUUID().toString()
            val targetId = UUID.randomUUID().toString()
            val summaryId = UUID.randomUUID().toString()

            fun conversation(id: String) = ConversationEntity(
                id = id,
                titleCiphertext = "cipher",
                titleIv = "iv",
                createdAtMillis = 1L,
                updatedAtMillis = 1L
            )

            dao.upsertConversation(conversation(sourceId))
            dao.upsertConversation(conversation(targetId))
            dao.upsertSummary(
                ConversationSummaryEntity(
                    id = summaryId,
                    sourceConversationId = sourceId,
                    summaryCiphertext = "cipher",
                    summaryIv = "iv",
                    generatedAtMillis = 3L,
                    sourceUpdatedAtMillis = 2L,
                    sourceMessageCount = 1,
                    summarizerVersion = "test"
                )
            )
            dao.insertContextLink(
                ConversationContextLinkEntity(
                    id = UUID.randomUUID().toString(),
                    targetConversationId = targetId,
                    summaryId = summaryId,
                    createdAtMillis = 4L
                )
            )

            dao.deleteConversation(sourceId)

            val summaries = database.openHelper.readableDatabase
                .query("SELECT COUNT(*) FROM conversation_summaries")
                .use { cursor -> cursor.moveToFirst(); cursor.getInt(0) }
            val links = database.openHelper.readableDatabase
                .query("SELECT COUNT(*) FROM conversation_context_links")
                .use { cursor -> cursor.moveToFirst(); cursor.getInt(0) }

            assertEquals(0, summaries)
            assertEquals(0, links)
        } finally {
            database.close()
        }
    }

    @Test
    fun historyHidesEmptyAndAssistantOnlyConversations() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(
            context,
            HamsafarDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val dao = database.conversationDao()
            fun conversation(id: String) = ConversationEntity(
                id = id,
                titleCiphertext = "cipher",
                titleIv = "iv",
                createdAtMillis = 1L,
                updatedAtMillis = 1L
            )
            val emptyId = "empty"
            val assistantOnlyId = "assistant-only"
            val userChatId = "user-chat"

            dao.upsertConversation(conversation(emptyId))
            dao.upsertConversation(conversation(assistantOnlyId))
            dao.upsertConversation(conversation(userChatId))

            dao.upsertMessage(
                ChatMessageEntity(
                    id = "assistant-message",
                    conversationId = assistantOnlyId,
                    role = "ASSISTANT",
                    textCiphertext = "cipher",
                    textIv = "iv",
                    createdAtMillis = 2L,
                    processingState = "PROCESSED"
                )
            )
            dao.upsertMessage(
                ChatMessageEntity(
                    id = "user-message",
                    conversationId = userChatId,
                    role = "USER",
                    textCiphertext = "cipher",
                    textIv = "iv",
                    createdAtMillis = 3L,
                    processingState = "PROCESSED"
                )
            )

            val visibleIds = dao.observeConversations(20).first().map { it.id }
            val pageIds = dao.loadConversationPage(offset = 0, limit = 20).map { it.id }

            assertEquals(listOf(userChatId), visibleIds)
            assertEquals(listOf(userChatId), pageIds)
        } finally {
            database.close()
        }
    }
}
