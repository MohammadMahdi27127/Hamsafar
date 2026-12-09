package com.hamsafar.app.data.repository

import com.hamsafar.app.data.local.BaleChatEntity
import com.hamsafar.app.data.local.BaleInsightEntity
import com.hamsafar.app.data.local.BaleInsightWithChatEntity
import com.hamsafar.app.data.local.BaleMessageEntity
import com.hamsafar.app.data.local.BaleSyncDao
import com.hamsafar.app.data.security.CipherPayload
import com.hamsafar.app.data.security.LocalDataCipher
import com.hamsafar.app.domain.plugins.BaleAnalysisBatch
import com.hamsafar.app.domain.plugins.BaleChatCandidate
import com.hamsafar.app.domain.plugins.BaleChatSummary
import com.hamsafar.app.domain.plugins.BaleChatTarget
import com.hamsafar.app.domain.plugins.BaleIncrementalSyncPolicy
import com.hamsafar.app.domain.plugins.BalePendingQueuePolicy
import com.hamsafar.app.domain.plugins.BaleStoredMessage
import com.hamsafar.app.domain.plugins.BaleStoredInsight
import com.hamsafar.app.domain.plugins.BaleSelectedInsight
import com.hamsafar.app.domain.plugins.BaleInsightType
import com.hamsafar.app.domain.plugins.BaleSyncIdentity
import com.hamsafar.app.domain.plugins.BaleSyncRepository
import com.hamsafar.app.domain.plugins.BaleSyncResult
import com.hamsafar.app.domain.plugins.BaleVisibleMessage
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.security.MessageDigest

private const val MAX_DASHBOARD_INSIGHTS = 500

class RoomBaleSyncRepository(
    private val dao: BaleSyncDao,
    private val cipher: LocalDataCipher
) : BaleSyncRepository {

    override fun observeChats(): Flow<List<BaleChatSummary>> = dao.observeChatsWithCount().map { rows ->
        withContext(Dispatchers.IO) {
            rows.map { result ->
                val row = result.chat
                val title = runCatching {
                    cipher.decrypt(
                        CipherPayload(row.titleCiphertext, row.titleIv),
                        chatTitleAad(row.id)
                    )
                }.getOrDefault("گفتگوی رمزگذاری‌شده")
                val storedSourceKey = if (!row.sourceKeyCiphertext.isNullOrBlank() && !row.sourceKeyIv.isNullOrBlank()) {
                    runCatching {
                        cipher.decrypt(
                            CipherPayload(row.sourceKeyCiphertext, row.sourceKeyIv),
                            chatSourceKeyAad(row.id)
                        )
                    }.getOrNull()
                } else null
                BaleChatSummary(
                    id = row.id,
                    title = title,
                    isSelected = row.isSelected,
                    lastMessageTimestampMillis = row.lastMessageTimestampMillis,
                    lastSuccessfulSyncAtMillis = row.lastSuccessfulSyncAtMillis,
                    lastAnalyzedAtMillis = row.lastAnalyzedAtMillis,
                    messageCount = result.messageCount,
                    hasStoredRoute = storedSourceKey?.let(BaleSyncIdentity::webUrl) != null
                )
            }
        }
    }

    override fun observeSelectedChatCount(): Flow<Int> = dao.observeSelectedChatCount()

    override fun observeSelectedActionableInsightCount(): Flow<Int> =
        dao.observeSelectedActionableInsightCount(System.currentTimeMillis())

    override fun observeSelectedInsights(): Flow<List<BaleSelectedInsight>> =
        dao.observeSelectedInsights(System.currentTimeMillis(), MAX_DASHBOARD_INSIGHTS).map { rows ->
            withContext(Dispatchers.IO) { decryptInsights(rows) }
        }

    override fun observeSelectedInsightsPage(offset: Int, limit: Int): Flow<List<BaleSelectedInsight>> {
        require(offset >= 0 && limit in 1..100)
        return dao.observeSelectedInsightsPage(System.currentTimeMillis(), limit, offset).map { rows ->
            withContext(Dispatchers.IO) { decryptInsights(rows) }
        }
    }

    override suspend fun loadSelectedInsightsPage(offset: Int, limit: Int): List<BaleSelectedInsight> =
        withContext(Dispatchers.IO) {
            require(offset >= 0 && limit in 1..100)
            decryptInsights(dao.loadSelectedInsightsPage(System.currentTimeMillis(), limit, offset))
        }

    private fun decryptInsights(rows: List<BaleInsightWithChatEntity>): List<BaleSelectedInsight> {
        val chatTitles = mutableMapOf<String, String>()
        return rows.mapNotNull { row ->
            runCatching {
                val chatTitle = chatTitles.getOrPut(row.chatId) {
                    cipher.decrypt(
                        CipherPayload(row.chatTitleCiphertext, row.chatTitleIv),
                        chatTitleAad(row.chatId)
                    )
                }
                BaleSelectedInsight(
                    id = row.id,
                    chatId = row.chatId,
                    chatTitle = chatTitle,
                    type = BaleInsightType.valueOf(row.type),
                    payloadJson = cipher.decrypt(
                        CipherPayload(row.payloadCiphertext, row.payloadIv),
                        insightAad(row.chatId, row.id)
                    ),
                    createdAtMillis = row.createdAtMillis,
                    expiresAtMillis = row.expiresAtMillis
                )
            }.getOrNull()
        }
    }

    override suspend fun loadSelectedChatTargets(): List<BaleChatTarget> = withContext(Dispatchers.IO) {
        dao.getSelectedChats().map { row ->
            val title = runCatching {
                cipher.decrypt(
                    CipherPayload(row.titleCiphertext, row.titleIv),
                    chatTitleAad(row.id)
                )
            }.getOrDefault("گفتگوی رمزگذاری‌شده")
            val sourceKey = if (!row.sourceKeyCiphertext.isNullOrBlank() && !row.sourceKeyIv.isNullOrBlank()) {
                runCatching {
                    cipher.decrypt(
                        CipherPayload(row.sourceKeyCiphertext, row.sourceKeyIv),
                        chatSourceKeyAad(row.id)
                    )
                }.getOrNull()?.takeIf(BaleSyncIdentity::isStableSourceKey)
            } else null
            BaleChatTarget(id = row.id, title = title, sourceKey = sourceKey)
        }
    }

    override suspend fun saveDiscoveredChats(candidates: List<BaleChatCandidate>) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        candidates.asSequence()
            .filter { it.title.isNotBlank() && BaleSyncIdentity.isStableSourceKey(it.sourceKey) }
            .distinctBy { BaleSyncIdentity.chatId(it.sourceKey) }
            .take(100)
            .forEach { candidate ->
                val id = BaleSyncIdentity.chatId(candidate.sourceKey)
                val existing = dao.getChat(id)
                val existingTitle = existing?.let { row ->
                    runCatching { cipher.decrypt(CipherPayload(row.titleCiphertext, row.titleIv), chatTitleAad(id)) }.getOrNull()
                }
                val resolvedTitle = resolveChatTitle(candidate.title, existingTitle)
                val encryptedTitle = cipher.encrypt(resolvedTitle.take(120), chatTitleAad(id))
                val encryptedSourceKey = cipher.encrypt(candidate.sourceKey, chatSourceKeyAad(id))
                dao.upsertChat(
                    BaleChatEntity(
                        id = id,
                        titleCiphertext = encryptedTitle.ciphertext,
                        titleIv = encryptedTitle.iv,
                        isSelected = existing?.isSelected ?: false,
                        lastMessageTimestampMillis = existing?.lastMessageTimestampMillis ?: 0L,
                        lastSuccessfulSyncAtMillis = existing?.lastSuccessfulSyncAtMillis,
                        discoveredAtMillis = existing?.discoveredAtMillis ?: now,
                        sourceKeyCiphertext = encryptedSourceKey.ciphertext,
                        sourceKeyIv = encryptedSourceKey.iv,
                        lastAnalyzedAtMillis = existing?.lastAnalyzedAtMillis
                    )
                )
            }
    }

    override suspend fun toggleChatSelection(candidate: BaleChatCandidate): Boolean = withContext(Dispatchers.IO) {
        require(BaleSyncIdentity.isStableSourceKey(candidate.sourceKey)) { "شناسه پایدار گفتگو پیدا نشد." }
        require(candidate.title.isNotBlank() && candidate.title.length <= 120)
        val id = BaleSyncIdentity.chatId(candidate.sourceKey)
        val existing = dao.getChat(id)
        val nextSelected = !(existing?.isSelected ?: false)
        upsertCandidate(candidate, id, existing, nextSelected)
        nextSelected
    }

    /**
     * Persist a discovered chat while preserving its sync cursor and timestamps.
     * Revoking consent also purges queued raw messages through the DAO transaction.
     */
    private suspend fun upsertCandidate(
        candidate: BaleChatCandidate,
        id: String,
        existing: BaleChatEntity?,
        selected: Boolean
    ) {
        val now = System.currentTimeMillis()
        val existingTitle = existing?.let { row ->
            runCatching { cipher.decrypt(CipherPayload(row.titleCiphertext, row.titleIv), chatTitleAad(id)) }.getOrNull()
        }
        val resolvedTitle = resolveChatTitle(candidate.title, existingTitle)
        val encryptedTitle = cipher.encrypt(resolvedTitle.take(120), chatTitleAad(id))
        val encryptedSourceKey = cipher.encrypt(candidate.sourceKey, chatSourceKeyAad(id))
        dao.upsertChatAndPurgePendingIfRevoked(
            BaleChatEntity(
                id = id,
                titleCiphertext = encryptedTitle.ciphertext,
                titleIv = encryptedTitle.iv,
                isSelected = selected,
                lastMessageTimestampMillis = existing?.lastMessageTimestampMillis ?: 0L,
                lastSuccessfulSyncAtMillis = existing?.lastSuccessfulSyncAtMillis,
                discoveredAtMillis = existing?.discoveredAtMillis ?: now,
                sourceKeyCiphertext = encryptedSourceKey.ciphertext,
                sourceKeyIv = encryptedSourceKey.iv,
                lastAnalyzedAtMillis = existing?.lastAnalyzedAtMillis
            )
        )
    }


    override suspend fun setChatSelected(chatId: String, selected: Boolean) = withContext(Dispatchers.IO) {
        require(isHash(chatId))
        dao.setSelectedAndPurgePending(chatId, selected)
    }

    override suspend fun syncVisibleMessages(
        chatId: String,
        messages: List<BaleVisibleMessage>
    ): BaleSyncResult = withContext(Dispatchers.IO) {
        require(isHash(chatId))
        val chat = dao.getChat(chatId) ?: error("گفتگو در فهرست محلی وجود ندارد.")
        require(chat.isSelected) { "ابتدا این گفتگو را مجاز کن." }

        val eligible = BaleIncrementalSyncPolicy.eligibleMessages(messages, chat.lastMessageTimestampMillis)
        val now = System.currentTimeMillis()
        val entities = eligible.map { message ->
            val messageId = stableMessageId(chatId, message)
            val sender = cipher.encrypt(message.sender.take(100), messageAad(chatId, messageId, "sender"))
            val body = cipher.encrypt(message.body.take(8_000), messageAad(chatId, messageId, "body"))
            BaleMessageEntity(
                id = messageId,
                chatId = chatId,
                senderCiphertext = sender.ciphertext,
                senderIv = sender.iv,
                bodyCiphertext = body.ciphertext,
                bodyIv = body.iv,
                timestampMillis = message.timestampMillis,
                isOutgoing = message.isOutgoing,
                importedAtMillis = now
            )
        }
        // Raw rows are a temporary analysis queue. Bound it so a disabled/offline cloud analyzer
        // cannot let private message text accumulate without limit.
        if (entities.isNotEmpty()) {
            val entityIds = entities.map { it.id }.distinct()
            val alreadyQueued = dao.countExistingMessageIds(chatId, entityIds)
            val newRows = (entities.size - alreadyQueued).coerceAtLeast(0)
            val chatQueueSize = dao.countMessages(chatId)
            val totalQueueSize = dao.countAllMessages()
            if (!BalePendingQueuePolicy.canAccept(chatQueueSize, totalQueueSize, newRows)) {
                error("صف موقت پیام‌های بله به سقف امن رسیده است. پیام‌های قبلی را با اتصال شبکه و تحلیل‌گر فعال پردازش کن یا داده‌های غیرضروری را آگاهانه حذف کن؛ هیچ پیام موجودی بازنویسی یا حذف نشد.")
            }
        }
        val latest = eligible.maxOfOrNull { it.timestampMillis } ?: chat.lastMessageTimestampMillis
        val inserted = dao.insertBatchAndAdvanceCursor(chatId, entities, latest, now)
        val validUnique = messages.count { it.timestampMillis > 0L && it.body.isNotBlank() }
        BaleSyncResult(
            insertedCount = inserted,
            ignoredCount = (validUnique - inserted).coerceAtLeast(0),
            cursorTimestampMillis = maxOf(chat.lastMessageTimestampMillis, latest)
        )
    }

    override suspend fun loadStoredMessages(chatId: String, limit: Int): List<BaleStoredMessage> = withContext(Dispatchers.IO) {
        require(isHash(chatId))
        require(limit in 1..200)
        dao.getMessagesForChat(chatId, limit).asReversed().map(::decryptMessage)
    }

    override suspend fun loadUnanalyzedMessages(chatId: String, limit: Int): List<BaleStoredMessage> = withContext(Dispatchers.IO) {
        require(isHash(chatId))
        require(limit in 1..BaleIncrementalSyncPolicy.MAX_MESSAGES_FOR_ANALYSIS)
        val chat = dao.getChat(chatId) ?: error("گفتگوی مبدأ پیدا نشد.")
        require(chat.isSelected) { "مجوز این گفتگو لغو شده است؛ پیام‌ها برای تحلیل ارائه نمی‌شوند." }
        // Select the newest bounded batch, then restore chronological order for model context.
        dao.getUnanalyzedMessages(chatId, limit).asReversed().map(::decryptMessage)
    }

    override suspend fun countUnanalyzedMessages(chatId: String): Int = withContext(Dispatchers.IO) {
        require(isHash(chatId))
        dao.countUnanalyzedMessages(chatId)
    }

    override suspend fun loadInsights(chatId: String, limit: Int): List<BaleStoredInsight> = withContext(Dispatchers.IO) {
        require(isHash(chatId))
        require(limit in 1..200)
        dao.getSelectedInsightsForChat(chatId, System.currentTimeMillis(), limit).map { row ->
            BaleStoredInsight(
                id = row.id,
                chatId = row.chatId,
                type = BaleInsightType.valueOf(row.type),
                payloadJson = cipher.decrypt(
                    CipherPayload(row.payloadCiphertext, row.payloadIv),
                    insightAad(row.chatId, row.id)
                ),
                createdAtMillis = row.createdAtMillis,
                expiresAtMillis = row.expiresAtMillis
            )
        }
    }

    override suspend fun purgeExpiredInsights(nowMillis: Long): Int = withContext(Dispatchers.IO) {
        dao.deleteExpiredInsights(nowMillis)
    }

    /**
     * Call only after model analysis succeeded. Useful outputs are stored as encrypted compact
     * insights; messages with no useful output are simply deleted. Raw source text is then purged.
     */
    override suspend fun applyAnalysisBatch(batch: BaleAnalysisBatch): Int = withContext(Dispatchers.IO) {
        require(isHash(batch.chatId))
        require(batch.processedMessageIds.size in 1..BaleIncrementalSyncPolicy.MAX_MESSAGES_FOR_ANALYSIS)
        require(batch.processedMessageIds.all(::isHash))
        require(batch.processedMessageIds.distinct().size == batch.processedMessageIds.size)
        require(batch.insights.size <= 100)
        require(batch.insights.all {
            it.dedupeKey.isNotBlank() && it.dedupeKey.length <= 180 &&
                it.payloadJson.length in 2..12_000 && runCatching { JSONObject(it.payloadJson) }.isSuccess
        }) { "خروجی insight باید JSON معتبر و در محدوده حجم مجاز باشد." }
        val sourceChat = dao.getChat(batch.chatId) ?: error("گفتگوی مبدأ پیدا نشد.")
        require(sourceChat.isSelected) { "مجوز این گفتگو لغو شده است؛ تحلیل جدید پذیرفته نمی‌شود." }
        val existingCount = dao.countExistingMessageIds(batch.chatId, batch.processedMessageIds)
        require(existingCount == batch.processedMessageIds.size) { "همه پیام‌های این بسته در گفتگوی مبدأ موجود نیستند." }

        val now = System.currentTimeMillis()
        val encryptedInsights = batch.insights.distinctBy { "${it.type.name}|${it.dedupeKey}" }.map { draft ->
            val insightId = sha256("bale-insight|${batch.chatId}|${draft.type.name}|${draft.dedupeKey}")
            val payload = cipher.encrypt(draft.payloadJson, insightAad(batch.chatId, insightId))
            BaleInsightEntity(
                id = insightId,
                chatId = batch.chatId,
                type = draft.type.name,
                payloadCiphertext = payload.ciphertext,
                payloadIv = payload.iv,
                createdAtMillis = now,
                expiresAtMillis = draft.expiresAtMillis,
                sourceMessageCount = batch.processedMessageIds.size
            )
        }
        val deleted = dao.commitAnalysisBatch(batch.chatId, encryptedInsights, batch.processedMessageIds, now)
        check(deleted == batch.processedMessageIds.size) { "پاک‌سازی پیام‌های پردازش‌شده کامل نشد." }
        deleted
    }

    override suspend fun deleteChat(chatId: String) = withContext(Dispatchers.IO) {
        require(isHash(chatId))
        dao.deleteChat(chatId)
    }

    override suspend fun deleteAllChats() = withContext(Dispatchers.IO) {
        dao.deleteAllChats()
    }

    private fun decryptMessage(row: BaleMessageEntity): BaleStoredMessage = BaleStoredMessage(
        id = row.id,
        chatId = row.chatId,
        sender = cipher.decrypt(
            CipherPayload(row.senderCiphertext, row.senderIv),
            messageAad(row.chatId, row.id, "sender")
        ),
        body = cipher.decrypt(
            CipherPayload(row.bodyCiphertext, row.bodyIv),
            messageAad(row.chatId, row.id, "body")
        ),
        timestampMillis = row.timestampMillis,
        isOutgoing = row.isOutgoing,
        importedAtMillis = row.importedAtMillis
    )

    private fun resolveChatTitle(candidateTitle: String, existingTitle: String?): String {
        val candidate = candidateTitle.trim().take(120)
        val existing = existingTitle?.trim().orEmpty()
        fun generic(value: String): Boolean = value.matches(
            Regex("(?i)^(?:bale(?:\\s+web)?(?:\\s*\\(\\d+\\))?|web\\s+bale(?:\\s*\\(\\d+\\))?|گفتگوی بله|پیام‌رسان بله|پیام رسان بله)$")
        )
        return when {
            candidate.isBlank() -> existing.ifBlank { "گفتگوی بله" }
            generic(candidate) && existing.isNotBlank() && !generic(existing) -> existing
            generic(candidate) -> "گفتگوی بله"
            else -> candidate
        }
    }

    private fun stableMessageId(chatId: String, message: BaleVisibleMessage): String {
        val identity = message.providerMessageId?.takeIf { it.isNotBlank() }?.let { "provider|$it" }
            ?: "fallback|${message.timestampMillis}|${message.sender}|${message.body}|${message.isOutgoing}"
        return sha256("bale-message|$chatId|$identity")
    }

    private fun isHash(value: String): Boolean = value.matches(Regex("^[a-f0-9]{64}$"))
    private fun chatTitleAad(id: String) = "hamsafar:bale:chat:$id:title:v1"
    private fun chatSourceKeyAad(id: String) = "hamsafar:bale:chat:$id:source-key:v1"
    private fun messageAad(chatId: String, messageId: String, field: String) =
        "hamsafar:bale:chat:$chatId:message:$messageId:$field:v1"
    private fun insightAad(chatId: String, insightId: String) =
        "hamsafar:bale:chat:$chatId:insight:$insightId:payload:v1"

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }
}
