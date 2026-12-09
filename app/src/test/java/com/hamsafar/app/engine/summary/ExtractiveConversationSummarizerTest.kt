package com.hamsafar.app.engine.summary

import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.domain.model.MessageRole
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractiveConversationSummarizerTest {
    @Test
    fun summaryIncludesConversationTopicAndExtractedDecisionAndAction() = runBlocking {
        val conversation = Conversation(
            id = "c1",
            title = "برنامه‌ریزی پروژه",
            createdAtMillis = 1L,
            updatedAtMillis = 3L
        )
        val messages = listOf(
            ChatMessage("m1", "c1", MessageRole.USER, "تصمیم گرفتیم جلسه را سه‌شنبه برگزار کنیم.", 1L),
            ChatMessage("m2", "c1", MessageRole.ASSISTANT, "باید گزارش نهایی را تا فردا ارسال کنی.", 2L)
        )

        val summary = ExtractiveConversationSummarizer().summarize(conversation, messages)

        assertTrue(summary.summaryText.contains("برنامه‌ریزی پروژه"))
        assertTrue(summary.summaryText.contains("تصمیم گرفتیم جلسه"))
        assertTrue(summary.summaryText.contains("باید گزارش نهایی"))
        assertTrue(summary.summaryText.contains("محلی و استخراجی"))
    }

    @Test
    fun summaryDoesNotExceedConfiguredOutputLimit() = runBlocking {
        val conversation = Conversation("c2", "گفتگوی طولانی", 1L, 2L)
        val messages = (1..500).map { index ->
            ChatMessage(
                id = "m$index",
                conversationId = "c2",
                role = MessageRole.USER,
                text = "برای کار شماره $index باید گزارش مربوط به پروژه بررسی و ارسال شود.",
                createdAtMillis = index.toLong()
            )
        }

        val summary = ExtractiveConversationSummarizer().summarize(conversation, messages)

        assertTrue(summary.summaryText.length <= 3_000)
        assertTrue(summary.summarizerVersion == "extractive-v1")
    }
}
