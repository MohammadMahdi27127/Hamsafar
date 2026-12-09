package com.hamsafar.app.domain.plugins

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first

data class BaleChatCandidate(
    val sourceKey: String,
    val title: String,
    val subtitle: String = ""
)

data class BaleChatSummary(
    val id: String,
    val title: String,
    val isSelected: Boolean,
    val lastMessageTimestampMillis: Long,
    val lastSuccessfulSyncAtMillis: Long?,
    val lastAnalyzedAtMillis: Long? = null,
    val messageCount: Int = 0,
    val hasStoredRoute: Boolean = false
)

/** A selected chat route is decrypted only in memory immediately before foreground WebView use. */
data class BaleChatTarget(
    val id: String,
    val title: String,
    val sourceKey: String?
)

data class BaleVisibleMessage(
    val providerMessageId: String?,
    val sender: String,
    val body: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean
)

data class BaleStoredMessage(
    val id: String,
    val chatId: String,
    val sender: String,
    val body: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean,
    val importedAtMillis: Long
)

data class BaleSyncResult(
    val insertedCount: Int,
    val ignoredCount: Int,
    val cursorTimestampMillis: Long
)

enum class BaleInsightType {
    MESSAGE_SUMMARY,
    TASK_CANDIDATE,
    REMINDER,
    COMMITMENT,
    DECISION,
    USER_BEHAVIOR,
    USER_PREFERENCE,
    FOLLOW_UP
}

/** Structured compact JSON object produced by a future model adapter; payloadJson is encrypted at rest. */
data class BaleInsightDraft(
    val dedupeKey: String,
    val type: BaleInsightType,
    val payloadJson: String,
    val expiresAtMillis: Long? = null
)

/** A successful analysis batch is committed atomically: save useful insights, then purge source text. */
data class BaleAnalysisBatch(
    val chatId: String,
    val processedMessageIds: List<String>,
    val insights: List<BaleInsightDraft>
)

data class BaleStoredInsight(
    val id: String,
    val chatId: String,
    val type: BaleInsightType,
    val payloadJson: String,
    val createdAtMillis: Long,
    val expiresAtMillis: Long?
)

data class BaleSelectedInsight(
    val id: String,
    val chatId: String,
    val chatTitle: String,
    val type: BaleInsightType,
    val payloadJson: String,
    val createdAtMillis: Long,
    val expiresAtMillis: Long?
)

val BaleInsightType.isActionableForInbox: Boolean
    get() = this in setOf(
        BaleInsightType.TASK_CANDIDATE,
        BaleInsightType.REMINDER,
        BaleInsightType.COMMITMENT,
        BaleInsightType.DECISION,
        BaleInsightType.FOLLOW_UP
    )

/** Future model implementations can implement this without changing the WebView or Room layer. */
interface BaleMessageAnalyzer {
    /** The input batch belongs to one permitted chat; return that same chatId in the result. */
    suspend fun analyze(messages: List<BaleStoredMessage>): BaleAnalysisBatch
}

interface BaleSyncRepository {
    fun observeChats(): Flow<List<BaleChatSummary>>

    /** Count only; implementations should avoid decrypting chat titles for a dashboard/status query. */
    fun observeSelectedChatCount(): Flow<Int> =
        observeChats().map { chats -> chats.count { it.isSelected } }

    /** Latest non-expired insights from explicitly selected chats, decrypted only in memory. */
    fun observeSelectedInsights(): Flow<List<BaleSelectedInsight>> = flowOf(emptyList())

    /** Bounded page for the important-messages inbox; offset is over raw insight rows. */
    fun observeSelectedInsightsPage(offset: Int, limit: Int): Flow<List<BaleSelectedInsight>> =
        observeSelectedInsights().map { it.drop(offset).take(limit) }

    /** One-shot page used when the user reaches the end of the currently rendered list. */
    suspend fun loadSelectedInsightsPage(offset: Int, limit: Int): List<BaleSelectedInsight> =
        observeSelectedInsights().first().drop(offset).take(limit)

    /**
     * Searches compact, already-analyzed database insights on-device. It never searches the
     * provider WebView and never returns insights from chats whose permission was revoked.
     */
    suspend fun searchSelectedInsights(
        query: String,
        targetChatId: String? = null,
        limit: Int = 30
    ): List<BaleSelectedInsight> {
        require(limit in 1..100)
        val selectedChats = observeChats().first()
            .asSequence()
            .filter { it.isSelected && (targetChatId == null || it.id == targetChatId) }
            .take(if (targetChatId == null) 20 else 1)
            .toList()
        val all: List<BaleSelectedInsight> = buildList {
            for (chat in selectedChats) {
                loadInsights(chat.id, if (targetChatId == null) 12 else 30).forEach { insight ->
                    add(
                        BaleSelectedInsight(
                            id = insight.id,
                            chatId = insight.chatId,
                            chatTitle = chat.title,
                            type = insight.type,
                            payloadJson = insight.payloadJson,
                            createdAtMillis = insight.createdAtMillis,
                            expiresAtMillis = insight.expiresAtMillis
                        )
                    )
                }
            }
        }
        val stopWords = setOf("بله", "پیام", "پیامها", "پیامهای", "کانال", "گروه", "گفتگو", "چت", "من", "در", "از", "به", "چه", "چی", "را", "رو", "برای", "و", "که", "امروز", "جدید", "خلاصه", "مهم", "چه", "چی", "آمده", "های", "کن", "کنید", "بده", "بدهید", "رو")
        val terms = BaleChatQueryMatcher.normalize(query)
            .split(' ')
            .filter { it.length >= 2 && it !in stopWords }
            .distinct()
        if (terms.isEmpty()) return all.sortedByDescending { it.createdAtMillis }.take(limit)
        val ranked = all.map { insight ->
            val searchable = BaleChatQueryMatcher.normalize(insight.chatTitle + " " + insight.payloadJson)
            val score: Int = terms.count { term -> searchable.contains(term) }
            insight to score
        }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<BaleSelectedInsight, Int>> { it.second }
                .thenByDescending { it.first.createdAtMillis })
            .take(limit)
            .map { it.first }
        // If no token matches, still provide a small recent window. The model must then state
        // that the requested detail was not present instead of treating an imperfect local search
        // as proof that no messages exist.
        return ranked.ifEmpty { all.sortedByDescending { it.createdAtMillis }.take(limit) }
    }

    /** Selected, explicitly authorized chat routes for a foreground WebView refresh. */
    suspend fun loadSelectedChatTargets(): List<BaleChatTarget> = emptyList()

    /** Live count for the home dashboard; derived from the selected-chat insight stream. */
    fun observeSelectedActionableInsightCount(): Flow<Int> =
        observeSelectedInsights().map { insights -> insights.count { it.type.isActionableForInbox } }
    suspend fun saveDiscoveredChats(candidates: List<BaleChatCandidate>)
    suspend fun toggleChatSelection(candidate: BaleChatCandidate): Boolean
    suspend fun setChatSelected(chatId: String, selected: Boolean)
    suspend fun syncVisibleMessages(chatId: String, messages: List<BaleVisibleMessage>): BaleSyncResult
    suspend fun loadStoredMessages(chatId: String, limit: Int = 100): List<BaleStoredMessage>
    suspend fun loadUnanalyzedMessages(chatId: String, limit: Int = 200): List<BaleStoredMessage>
    suspend fun countUnanalyzedMessages(chatId: String): Int = loadUnanalyzedMessages(chatId, 200).size
    suspend fun loadInsights(chatId: String, limit: Int = 100): List<BaleStoredInsight>
    suspend fun purgeExpiredInsights(nowMillis: Long = System.currentTimeMillis()): Int
    /** Only call after a model has successfully classified every ID in this batch. */
    suspend fun applyAnalysisBatch(batch: BaleAnalysisBatch): Int
    suspend fun deleteChat(chatId: String)
    suspend fun deleteAllChats()
}

/** Shared stable identity algorithm. Chat titles are never used as IDs. */
object BaleSyncIdentity {
    fun isStableSourceKey(sourceKey: String): Boolean =
        sourceKey.length in 10..500 &&
            (sourceKey.startsWith("provider:") ||
                (sourceKey.startsWith("route:/") && sourceKey.removePrefix("route:").length >= 10))

    fun chatId(sourceKey: String): String {
        require(isStableSourceKey(sourceKey)) { "شناسه پایدار گفتگو معتبر نیست." }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest("bale-chat|$sourceKey".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    /**
     * Converts only a previously authorized same-origin Bale route into a WebView URL.
     * Arbitrary URLs, schemes, authorities, protocol-relative paths and traversal are rejected.
     */
    fun webUrl(sourceKey: String): String? {
        if (!isStableSourceKey(sourceKey)) return null
        if (sourceKey.startsWith("provider:uid:")) {
            val uid = sourceKey.removePrefix("provider:uid:")
            return if (uid.matches(Regex("[A-Za-z0-9_-]{1,120}"))) {
                "https://web.bale.ai/chat?uid=$uid"
            } else null
        }
        if (sourceKey.startsWith("route:")) {
            val route = sourceKey.removePrefix("route:")
            if (!route.startsWith("/") || route.startsWith("//") || '\\' in route ||
                route.any { it == '\n' || it == '\r' }
            ) return null
            val parsed = runCatching { java.net.URI(route) }.getOrNull() ?: return null
            if (parsed.isAbsolute || parsed.rawAuthority != null || parsed.path.isNullOrBlank() ||
                !parsed.path.startsWith("/") || parsed.path.split('/').any { it == ".." }
            ) return null
            return "https://web.bale.ai$route"
        }
        return null
    }
}



object BalePendingQueuePolicy {
    const val MAX_PER_CHAT = 500
    const val MAX_TOTAL = 2_000

    fun canAccept(currentChatRows: Int, currentTotalRows: Int, newRows: Int): Boolean {
        if (currentChatRows < 0 || currentTotalRows < 0 || newRows < 0) return false
        return currentChatRows + newRows <= MAX_PER_CHAT && currentTotalRows + newRows <= MAX_TOTAL
    }
}

/**
 * Matches a user-mentioned chat against already discovered chats. A display title is only a
 * transient search key; the returned stable local ID is what the sync pipeline receives.
 */
object BaleChatQueryMatcher {
    fun normalize(value: String): String = value.lowercase()
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .replace('‌', ' ')
        .map { ch ->
            when (ch) {
                in '۰'..'۹' -> ('0'.code + (ch.code - '۰'.code)).toChar()
                in '٠'..'٩' -> ('0'.code + (ch.code - '٠'.code)).toChar()
                else -> ch
            }
        }
        .joinToString("")
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun findMentionedChat(text: String, chats: List<BaleChatSummary>): BaleChatSummary? {
        val normalizedText = normalize(text)
        if (normalizedText.isBlank()) return null
        return chats.asSequence()
            .map { chat -> chat to normalize(chat.title) }
            .filter { (_, title) -> title.length >= 2 && normalizedText.contains(title) }
            .maxByOrNull { (_, title) -> title.length }
            ?.first
    }

    fun isTargetedMessageQuestion(text: String): Boolean {
        val normalized = normalize(text)
        val namesConversation = listOf("کانال", "گروه", "گفتگو", "چت", "مکالمه").any(normalized::contains)
        val asksAboutContent = listOf(
            "چه پیام", "چه نوشته", "چی نوشته", "چی گفت", "چه گفته", "چی اومده", "چه اومده", "چه خبر", "آخرین پیام",
            "پیام آمده", "پیام اومده", "پیام جدید", "پیام ها", "پیامهای", "بررسی", "چک کن",
            "ببین", "بخوان", "جستجو", "جست وجو", "بگرد", "پیدا کن", "خلاصه"
        ).any(normalized::contains)
        return namesConversation && asksAboutContent
    }
}

/**
 * The first pass is deliberately bounded to messages currently rendered by Bale.
 * Later passes re-check a short overlap window and rely on a stable local hash for de-duplication.
 */
object BaleIncrementalSyncPolicy {
    const val INITIAL_VISIBLE_MESSAGE_LIMIT = 30
    const val MAX_VISIBLE_MESSAGES_PER_PASS = 100
    const val MAX_MESSAGES_FOR_ANALYSIS = 200
    const val OVERLAP_WINDOW_MILLIS = 5L * 60L * 1000L

    fun eligibleMessages(
        messages: List<BaleVisibleMessage>,
        lastCursorMillis: Long
    ): List<BaleVisibleMessage> {
        val valid = messages.asSequence()
            .filter { it.timestampMillis > 0L && it.body.isNotBlank() }
            .distinctBy { message ->
                message.providerMessageId?.takeIf { it.isNotBlank() }
                    ?: "${message.timestampMillis}|${message.sender}|${message.body}|${message.isOutgoing}"
            }
            .sortedBy { it.timestampMillis }
            .toList()
        val afterCursor = if (lastCursorMillis <= 0L) valid else {
            valid.filter { it.timestampMillis >= lastCursorMillis - OVERLAP_WINDOW_MILLIS }
        }
        return if (lastCursorMillis <= 0L) {
            afterCursor.takeLast(INITIAL_VISIBLE_MESSAGE_LIMIT)
        } else {
            afterCursor.takeLast(MAX_VISIBLE_MESSAGES_PER_PASS)
        }
    }
}
