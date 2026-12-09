package com.hamsafar.app.feature.messages

import com.hamsafar.app.domain.plugins.BaleInsightType
import com.hamsafar.app.domain.plugins.BaleSelectedInsight
import com.hamsafar.app.domain.plugins.BaleSyncRepository
import com.hamsafar.app.feature.calendar.CalendarEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ImportantMessageType(val label: String) {
    URGENT("فوری"),
    COMMITMENT("تعهد"),
    REQUEST("درخواست"),
    DECISION("تصمیم")
}

enum class MessagePlatform(val label: String) {
    BALE("بله"),
    TELEGRAM("تلگرام"),
    EITAA("ایتا"),
    EMAIL("ایمیل")
}

data class ImportantMessage(
    val id: Int,
    val platform: MessagePlatform,
    val sender: String,
    val time: String,
    val type: ImportantMessageType,
    val text: String,
    val deadlineLabel: String?,
    val suggestedTaskTitle: String,
    val deadlineAtMillis: Long? = null
)

data class ImportantMessagesPage(
    val messages: List<ImportantMessage>,
    /** Number of raw insight rows consumed, including non-inbox insight types. */
    val rawCount: Int
)

interface ImportantMessagesRepository {
    fun observeFirstPage(pageSize: Int): Flow<ImportantMessagesPage>
    suspend fun loadPage(offset: Int, pageSize: Int): ImportantMessagesPage
}

/** Maps only compact AI insights from chats the user has explicitly selected. */
class BaleImportantMessagesRepository(
    private val baleSyncRepository: BaleSyncRepository
) : ImportantMessagesRepository {
    override fun observeFirstPage(pageSize: Int): Flow<ImportantMessagesPage> =
        baleSyncRepository.observeSelectedInsightsPage(offset = 0, limit = pageSize).map(::toPage)

    override suspend fun loadPage(offset: Int, pageSize: Int): ImportantMessagesPage =
        toPage(baleSyncRepository.loadSelectedInsightsPage(offset, pageSize))

    private fun toPage(insights: List<BaleSelectedInsight>) = ImportantMessagesPage(
        messages = insights.mapNotNull(::toImportantMessage),
        rawCount = insights.size
    )

    private fun toImportantMessage(insight: BaleSelectedInsight): ImportantMessage? {
        val type = when (insight.type) {
            BaleInsightType.TASK_CANDIDATE -> {
                val priority = runCatching { JSONObject(insight.payloadJson).optString("priority") }
                    .getOrDefault("")
                    .lowercase()
                if (priority in setOf("urgent", "high", "فوری")) {
                    ImportantMessageType.URGENT
                } else ImportantMessageType.REQUEST
            }
            BaleInsightType.REMINDER -> ImportantMessageType.URGENT
            BaleInsightType.COMMITMENT -> ImportantMessageType.COMMITMENT
            BaleInsightType.DECISION -> ImportantMessageType.DECISION
            BaleInsightType.FOLLOW_UP -> ImportantMessageType.REQUEST
            BaleInsightType.MESSAGE_SUMMARY,
            BaleInsightType.USER_BEHAVIOR,
            BaleInsightType.USER_PREFERENCE -> return null
        }
        val payload = runCatching { JSONObject(insight.payloadJson) }.getOrNull() ?: return null
        val title = payload.optString("title").trim()
        val body = sequenceOf(
            payload.optString("description"),
            payload.optString("decision"),
            payload.optString("value"),
            payload.optString("pattern"),
            title
        ).firstOrNull { it.isNotBlank() }
            ?: "یک مورد نیازمند توجه از این گفتگو شناسایی شده، اما جزئیات کافی برای نمایش ذخیره نشده است."

        val dueAt = payload.optLong("due_at_millis", 0L).takeIf { it > 0L }
            ?: payload.optLong("follow_up_at_millis", 0L).takeIf { it > 0L }
        val deadlineLabel = dueAt?.let(::formatDateTime)
        val analyzedAt = Instant.ofEpochMilli(insight.createdAtMillis).atZone(ZoneId.systemDefault())
        val analyzedLabel = "تحلیل ${CalendarEngine.fullDate(analyzedAt.toLocalDate())} · " +
            CalendarEngine.digits(analyzedAt.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US)))

        return ImportantMessage(
            id = insight.id.hashCode() and Int.MAX_VALUE,
            platform = MessagePlatform.BALE,
            sender = insight.chatTitle,
            time = analyzedLabel,
            type = type,
            text = body.take(600),
            deadlineLabel = deadlineLabel,
            suggestedTaskTitle = title,
            deadlineAtMillis = dueAt
        )
    }

    private fun formatDateTime(millis: Long): String {
        val dateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        return "${CalendarEngine.fullDate(dateTime.toLocalDate())} · " +
            CalendarEngine.digits(dateTime.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US)))
    }
}
