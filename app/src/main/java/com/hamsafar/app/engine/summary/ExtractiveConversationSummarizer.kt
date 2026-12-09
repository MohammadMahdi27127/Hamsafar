package com.hamsafar.app.engine.summary

import com.hamsafar.app.domain.engine.ConversationSummarizer
import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.domain.model.ConversationSummaryDraft

/**
 * Deterministic, fully local extractive baseline.
 * It selects sentences from the conversation; it does not invent facts or claim LLM reasoning.
 */
class ExtractiveConversationSummarizer : ConversationSummarizer {
    override val version: String = VERSION

    override suspend fun summarize(
        conversation: Conversation,
        messages: List<ChatMessage>
    ): ConversationSummaryDraft {
        val selectedMessages = messages
            .sortedBy { it.createdAtMillis }
            .takeLast(MAX_MESSAGES)

        val sentences = selectedMessages
            .flatMap { message ->
                message.text
                    .split(SENTENCE_SPLITTER)
                    .map { it.trim().replace(WHITESPACE, " ") }
                    .filter { it.length >= MIN_SENTENCE_LENGTH }
                    .map { sentence ->
                        val speaker = if (message.role.name == "USER") "کاربر" else "هم‌سفر"
                        "$speaker: ${sentence.take(MAX_SENTENCE_CHARS)}"
                    }
            }
            .distinctBy { normalize(it) }

        val decisions = sentences.filter { DECISION_WORDS.containsMatchIn(it) }
        val actions = sentences.filter { ACTION_WORDS.containsMatchIn(it) }
        val openQuestions = sentences.filter { QUESTION_WORDS.containsMatchIn(it) }
        val recent = sentences.takeLast(RECENT_SENTENCE_COUNT)

        val summary = buildString {
            append("موضوع گفتگو: ")
            append(conversation.title.ifBlank { "گفتگوی بدون عنوان" })
            append("\nتعداد پیام‌های بررسی‌شده: ")
            append(selectedMessages.size)

            appendSection("تصمیم‌ها و توافق‌ها", decisions)
            appendSection("کارها و پیگیری‌ها", actions)
            appendSection("پرسش‌ها و موارد باز", openQuestions)
            appendSection("آخرین نکات گفتگو", recent)

            if (decisions.isEmpty() && actions.isEmpty() && openQuestions.isEmpty() && recent.isEmpty()) {
                append("\n\nمتن کافی برای استخراج نکته مشخص وجود نداشت.")
            }
            if (messages.size > MAX_MESSAGES) {
                append("\n\nیادداشت: برای کنترل مصرف حافظه، فقط ")
                append(MAX_MESSAGES)
                append(" پیام اخیر بررسی شده‌اند.")
            }
            append("\n\nاین خلاصه به‌صورت محلی و استخراجی ساخته شده و ممکن است همه ظرافت‌های گفتگو را پوشش ندهد.")
        }

        return ConversationSummaryDraft(
            summaryText = summary.take(MAX_SUMMARY_CHARS),
            summarizerVersion = VERSION
        )
    }

    private fun StringBuilder.appendSection(title: String, values: List<String>) {
        if (values.isEmpty()) return
        append("\n\n")
        append(title)
        values.distinctBy { normalize(it) }.take(MAX_ITEMS_PER_SECTION).forEach {
            append("\n- ").append(it)
        }
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(WHITESPACE, "").replace("ي", "ی").replace("ك", "ک")

    private companion object {
        const val VERSION = "extractive-v1"
        const val MAX_MESSAGES = 300
        const val MAX_ITEMS_PER_SECTION = 4
        const val MAX_SENTENCE_CHARS = 280
        const val MAX_SUMMARY_CHARS = 3_000
        const val MIN_SENTENCE_LENGTH = 8
        const val RECENT_SENTENCE_COUNT = 3
        val SENTENCE_SPLITTER = Regex("(?<=[.!?؟؛])\\s+|\\n+")
        val WHITESPACE = Regex("\\s+")
        val DECISION_WORDS = Regex("تصمیم|قرار شد|توافق|انتخاب کرد|نهایی شد|موافق")
        val ACTION_WORDS = Regex("باید|لازم است|انجام بده|ارسال کن|تماس بگیر|پیگیری|وظیفه|کار بعدی")
        val QUESTION_WORDS = Regex("؟|\\?$|چه زمانی|چطور|چگونه|کدام")
    }
}
