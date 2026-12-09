package com.hamsafar.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hamsafar.app.data.local.HamsafarDatabase
import com.hamsafar.app.data.security.AndroidKeystoreDataCipher
import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.domain.model.MessageRole
import com.hamsafar.app.domain.usecase.GenerateConversationSummary
import com.hamsafar.app.engine.summary.ExtractiveConversationSummarizer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ConversationSummaryEncryptionTest {

    @Test
    fun summaryIsEncryptedAtRestAndCanBeReadBackLocally() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(
            context,
            HamsafarDatabase::class.java
        ).allowMainThreadQueries().build()
        val repository = RoomConversationRepository(
            database.conversationDao(),
            AndroidKeystoreDataCipher("hamsafar.test.summary.${System.nanoTime()}")
        )

        try {
            val conversationId = UUID.randomUUID().toString()
            repository.saveConversation(
                Conversation(
                    id = conversationId,
                    title = "گفتگوی خصوصی",
                    createdAtMillis = 1L,
                    updatedAtMillis = 2L
                )
            )
            repository.saveMessage(
                ChatMessage(
                    id = UUID.randomUUID().toString(),
                    conversationId = conversationId,
                    role = MessageRole.USER,
                    text = "عبارت محرمانه برای آزمون رمزنگاری",
                    createdAtMillis = 3L
                )
            )

            val summary = GenerateConversationSummary(
                conversations = repository,
                summaries = repository,
                summarizer = ExtractiveConversationSummarizer()
            )(conversationId)

            val ciphertext = database.openHelper.readableDatabase
                .query(
                    "SELECT summaryCiphertext FROM conversation_summaries WHERE id = ?",
                    arrayOf(summary.id)
                )
                .use { cursor ->
                    cursor.moveToFirst()
                    cursor.getString(0)
                }

            assertFalse(ciphertext.contains("عبارت محرمانه"))
            assertEquals(
                summary.summaryText,
                repository.getLatestSummary(conversationId)?.summaryText
            )
        } finally {
            database.close()
        }
    }
}
