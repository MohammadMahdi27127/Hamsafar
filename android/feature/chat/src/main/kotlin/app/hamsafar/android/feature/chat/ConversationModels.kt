package app.hamsafar.android.feature.chat

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Conversation model shared by the chat shell and the History screen.
 * [wire] strings are the persisted values (never ordinals).
 */
enum class ConversationType(val wire: String, val label: String) {
    NORMAL("NORMAL", "گفتگو"),
    PLANNER("PLANNER", "برنامه‌ریز");

    companion object {
        fun fromWire(value: String?): ConversationType =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: NORMAL
    }
}

data class StoredConversation(
    val id: String,
    val title: String,
    val type: ConversationType,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val lastMessagePreview: String,
    val messageCount: Int,
    val isArchived: Boolean,
    val isBookmarked: Boolean = false,
    val titleCustomized: Boolean,
)

/** Deterministic, provider-free title + preview generation. */
internal object ConversationText {

    private const val TITLE_MAX = 48
    private const val PREVIEW_MAX = 90

    private val fenceRegex = Regex("```[\\s\\S]*?```")
    private val markdownNoise = Regex("[#*_>`~\\[\\]()|]")
    private val whitespace = Regex("\\s+")

    fun title(firstUserText: String, type: ConversationType): String {
        val cleaned = sanitize(firstUserText)
        if (cleaned.isBlank()) {
            return if (type == ConversationType.PLANNER) "برنامه‌ریزی جدید" else "گفتگوی جدید"
        }
        return truncate(cleaned, TITLE_MAX)
    }

    fun preview(text: String): String = truncate(sanitize(text), PREVIEW_MAX)

    fun sanitize(raw: String): String = raw
        .replace(fenceRegex, " ")
        .replace(markdownNoise, " ")
        .replace(whitespace, " ")
        .trim()

    private fun truncate(text: String, max: Int): String {
        if (text.length <= max) return text
        val cut = text.take(max)
        val lastSpace = cut.lastIndexOf(' ')
        val base = if (lastSpace > max / 2) cut.take(lastSpace) else cut
        return base.trimEnd().trimEnd('،', '.', ',') + "…"
    }
}

internal object ConversationDates {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun sections(
        conversations: List<StoredConversation>,
        nowEpochMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<HistorySection> {
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zone).toLocalDate()
        val buckets = linkedMapOf(
            "امروز" to mutableListOf<StoredConversation>(),
            "دیروز" to mutableListOf(),
            "۷ روز گذشته" to mutableListOf(),
            "قدیمی‌تر" to mutableListOf(),
        )
        conversations.sortedByDescending { it.updatedAtEpochMs }.forEach { conversation ->
            val date = Instant.ofEpochMilli(conversation.updatedAtEpochMs).atZone(zone).toLocalDate()
            val days = ChronoUnit.DAYS.between(date, today)
            val key = when {
                days <= 0L -> "امروز"
                days == 1L -> "دیروز"
                days <= 7L -> "۷ روز گذشته"
                else -> "قدیمی‌تر"
            }
            buckets.getValue(key) += conversation
        }
        return buckets.filterValues { it.isNotEmpty() }
            .map { (label, items) -> HistorySection(label = label, conversations = items) }
    }

    fun timeLabel(epochMs: Long, nowEpochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val dateTime = Instant.ofEpochMilli(epochMs).atZone(zone)
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(dateTime.toLocalDate(), today)
        val time = timeFormatter.format(dateTime)
        val label = when {
            days <= 0L -> time
            days == 1L -> "دیروز"
            days <= 7L -> "$days روز پیش"
            else -> DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US).format(dateTime)
        }
        return toPersianDigits(label)
    }

    fun toPersianDigits(input: String): String = buildString(input.length) {
        for (ch in input) {
            append(
                when (ch) {
                    in '0'..'9' -> '۰' + (ch - '0')
                    else -> ch
                }
            )
        }
    }
}

data class HistorySection(
    val label: String,
    val conversations: List<StoredConversation>,
)

data class StoredQuestionAnswer(
    val messageId: String,
    val questionId: String,
    val conversationId: String,
    val selectedOptionIds: List<String>,
    val freeText: String?,
    val answerText: String,
    val answeredAtEpochMs: Long,
    val userMessageId: String? = null,
)
