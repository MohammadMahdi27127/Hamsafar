package com.hamsafar.app.data.repository

import com.hamsafar.app.data.local.ConversationDao
import com.hamsafar.app.data.local.ConversationEntity
import com.hamsafar.app.data.local.ChatMessageEntity
import com.hamsafar.app.data.local.ConversationSummaryEntity
import com.hamsafar.app.data.local.ConversationContextLinkEntity
import com.hamsafar.app.data.local.MessageVersionEntity
import com.hamsafar.app.data.local.MessageFeedbackEntity
import com.hamsafar.app.data.security.CipherPayload
import com.hamsafar.app.data.security.LocalDataCipher
import com.hamsafar.app.domain.model.ChatMessage
import com.hamsafar.app.domain.model.Conversation
import com.hamsafar.app.domain.model.ConversationSummary
import com.hamsafar.app.domain.model.MessageProcessingState
import com.hamsafar.app.domain.model.MessageRole
import com.hamsafar.app.domain.model.ChatMessageStatus
import com.hamsafar.app.domain.model.MessageVersion
import com.hamsafar.app.domain.model.MessageFeedback
import com.hamsafar.app.domain.model.FeedbackRating
import org.json.JSONArray
import com.hamsafar.app.domain.repository.ConversationRepository
import com.hamsafar.app.domain.repository.ConversationSummaryRepository
import com.hamsafar.app.domain.repository.ChatInteractionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

class RoomConversationRepository(
    private val dao: ConversationDao,
    private val cipher: LocalDataCipher
) : ConversationRepository, ConversationSummaryRepository, ChatInteractionRepository {

    override fun observeConversations(): Flow<List<Conversation>> = observeConversations(20)

    override fun observeConversations(limit: Int): Flow<List<Conversation>> {
        require(limit in 1..100)
        return dao.observeConversations(limit).map { rows ->
            withContext(Dispatchers.IO) { rows.map(::toDomain) }
        }
    }

    override suspend fun loadConversationPage(offset: Int, limit: Int): List<Conversation> =
        withContext(Dispatchers.IO) {
            require(offset >= 0)
            require(limit in 1..100)
            dao.loadConversationPage(offset, limit).map(::toDomain)
        }

    override suspend fun getConversation(id: String): Conversation? =
        withContext(Dispatchers.IO) { dao.getConversationById(id)?.let(::toDomain) }

    override suspend fun getLatestConversation(idPrefix: String?): Conversation? =
        withContext(Dispatchers.IO) { dao.latestConversation(idPrefix)?.let(::toDomain) }

    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        dao.observeMessages(conversationId).map { rows ->
            withContext(Dispatchers.IO) { rows.map(::toDomain) }
        }

    override fun observeRecentMessages(conversationId: String, limit: Int): Flow<List<ChatMessage>> {
        require(limit in 1..200)
        return dao.observeRecentMessages(conversationId, limit).map { rows ->
            withContext(Dispatchers.IO) { rows.map(::toDomain) }
        }
    }

    override suspend fun getMessagesForSummary(
        conversationId: String,
        limit: Int
    ): List<ChatMessage> = withContext(Dispatchers.IO) {
        require(limit in 1..500)
        dao.getMessagesForSummary(conversationId, limit).map(::toDomain)
    }

    override suspend fun getMessageCount(conversationId: String): Int =
        withContext(Dispatchers.IO) { dao.countMessages(conversationId) }

    override suspend fun loadOlderMessages(
        conversationId: String,
        offset: Int,
        limit: Int
    ): List<ChatMessage> = withContext(Dispatchers.IO) {
        require(offset >= 0)
        require(limit in 1..100)
        dao.getOlderMessagesPage(conversationId, offset, limit).map(::toDomain)
    }

    override suspend fun saveConversation(conversation: Conversation) = withContext(Dispatchers.IO) {
        val encrypted = cipher.encrypt(conversation.title, titleAad(conversation.id))
        // A title or updated metadata change makes the stored summary snapshot stale.
        dao.invalidateSummariesForSource(conversation.id)
        dao.upsertConversation(
            ConversationEntity(
                id = conversation.id,
                titleCiphertext = encrypted.ciphertext,
                titleIv = encrypted.iv,
                createdAtMillis = conversation.createdAtMillis,
                updatedAtMillis = conversation.updatedAtMillis,
                isArchived = conversation.isArchived,
                isPinned = conversation.isPinned,
                pinnedAtMillis = conversation.pinnedAtMillis
            )
        )
    }

    override suspend fun saveMessage(message: ChatMessage) = withContext(Dispatchers.IO) {
        val encrypted = cipher.encrypt(message.text, messageAad(message.id, message.conversationId))
        val versionId = message.activeVersionId ?: UUID.randomUUID().toString()
        dao.saveMessageAndTouchConversation(
            ChatMessageEntity(
                id = message.id,
                conversationId = message.conversationId,
                role = message.role.name,
                textCiphertext = encrypted.ciphertext,
                textIv = encrypted.iv,
                createdAtMillis = message.createdAtMillis,
                processingState = message.processingState.name,
                status = message.status.name,
                activeVersionId = versionId,
                editedAtMillis = message.editedAtMillis,
                isDeleted = message.isDeleted,
                parentMessageId = message.parentMessageId
            )
        )
        // An empty STREAMING assistant row is only a placeholder. Do not persist it as a
        // selectable response version; the first real version is committed on DONE/STOPPED.
        if (dao.getVersions(message.id).isEmpty() &&
            (message.text.isNotBlank() || message.status != ChatMessageStatus.STREAMING)) {
            val versionCipher = cipher.encrypt(message.text, versionAad(versionId, message.id))
            dao.upsertVersion(
                MessageVersionEntity(
                    id = versionId,
                    messageId = message.id,
                    contentCiphertext = versionCipher.ciphertext,
                    contentIv = versionCipher.iv,
                    createdAtMillis = message.createdAtMillis,
                    versionIndex = 1,
                    tokenCount = message.text.split(Regex("\\s+")).count().takeIf { message.text.isNotBlank() },
                    modelId = null
                )
            )
        }
    }

    override suspend fun getMessage(id: String): ChatMessage? = withContext(Dispatchers.IO) {
        dao.getMessageById(id)?.let(::toDomain)
    }

    override suspend fun updateMessage(message: ChatMessage) = withContext(Dispatchers.IO) {
        val currentRow = dao.getMessageById(message.id)
        val activeVersionId = message.activeVersionId ?: currentRow?.activeVersionId
        val encrypted = cipher.encrypt(message.text, messageAad(message.id, message.conversationId))
        dao.upsertMessage(
            ChatMessageEntity(
                id = message.id,
                conversationId = message.conversationId,
                role = message.role.name,
                textCiphertext = encrypted.ciphertext,
                textIv = encrypted.iv,
                createdAtMillis = message.createdAtMillis,
                processingState = message.processingState.name,
                status = message.status.name,
                activeVersionId = activeVersionId,
                editedAtMillis = message.editedAtMillis,
                isDeleted = message.isDeleted,
                parentMessageId = message.parentMessageId
            )
        )
        activeVersionId?.let { versionId ->
            val currentVersion = dao.getVersionById(versionId)
            if (currentVersion != null) {
                val versionCipher = cipher.encrypt(message.text, versionAad(versionId, message.id))
                dao.upsertVersion(currentVersion.copy(
                    contentCiphertext = versionCipher.ciphertext,
                    contentIv = versionCipher.iv,
                    createdAtMillis = System.currentTimeMillis(),
                    tokenCount = message.text.split(Regex("\\s+")).count().takeIf { message.text.isNotBlank() }
                ))
            }
        }
        dao.touchConversation(message.conversationId, System.currentTimeMillis())
    }

    override suspend fun softDeleteMessage(id: String) = withContext(Dispatchers.IO) {
        dao.softDeleteMessage(id)
    }

    override suspend fun softDeleteMessagesAfter(conversationId: String, createdAtMillis: Long): List<String> =
        withContext(Dispatchers.IO) {
            val ids = dao.getActiveMessageIdsAfter(conversationId, createdAtMillis)
            if (ids.isNotEmpty()) dao.softDeleteMessagesAfter(conversationId, createdAtMillis)
            ids
        }

    override suspend fun restoreMessages(ids: List<String>) = withContext(Dispatchers.IO) {
        if (ids.isNotEmpty()) dao.restoreMessages(ids)
    }

    override suspend fun saveVersion(version: MessageVersion, activate: Boolean) = withContext(Dispatchers.IO) {
        val encrypted = cipher.encrypt(version.content, versionAad(version.id, version.messageId))
        dao.upsertVersion(
            MessageVersionEntity(
                id = version.id,
                messageId = version.messageId,
                contentCiphertext = encrypted.ciphertext,
                contentIv = encrypted.iv,
                createdAtMillis = version.createdAtMillis,
                versionIndex = version.versionIndex,
                tokenCount = version.tokenCount,
                modelId = version.modelId
            )
        )
        if (activate) {
            val message = dao.getMessageById(version.messageId)
                ?: throw IllegalArgumentException("پیام نسخه موردنظر پیدا نشد.")
            val activeCipher = cipher.encrypt(version.content, messageAad(message.id, message.conversationId))
            dao.activateVersion(
                messageId = version.messageId,
                versionId = version.id,
                ciphertext = activeCipher.ciphertext,
                iv = activeCipher.iv,
                status = ChatMessageStatus.DONE.name
            )
        }
    }

    override suspend fun getVersions(messageId: String): List<MessageVersion> = withContext(Dispatchers.IO) {
        dao.getVersions(messageId).map { row ->
            MessageVersion(
                id = row.id,
                messageId = row.messageId,
                content = cipher.decrypt(
                    CipherPayload(row.contentCiphertext, row.contentIv),
                    versionAad(row.id, row.messageId)
                ),
                createdAtMillis = row.createdAtMillis,
                versionIndex = row.versionIndex,
                tokenCount = row.tokenCount,
                modelId = row.modelId
            )
        }
    }

    override suspend fun activateVersion(messageId: String, versionId: String) = withContext(Dispatchers.IO) {
        val message = dao.getMessageById(messageId) ?: throw IllegalArgumentException("پیام پیدا نشد.")
        val version = dao.getVersionById(versionId) ?: throw IllegalArgumentException("نسخه پیام پیدا نشد.")
        require(version.messageId == messageId)
        val content = cipher.decrypt(
            CipherPayload(version.contentCiphertext, version.contentIv),
            versionAad(version.id, version.messageId)
        )
        val encrypted = cipher.encrypt(content, messageAad(message.id, message.conversationId))
        dao.activateVersion(messageId, versionId, encrypted.ciphertext, encrypted.iv, ChatMessageStatus.DONE.name)
    }

    override suspend fun saveFeedback(feedback: MessageFeedback) = withContext(Dispatchers.IO) {
        val current = dao.getFeedback(feedback.messageId, feedback.versionId)
        val persistedId = current?.id ?: feedback.id
        val reasonsJson = JSONArray().apply { feedback.reasons.forEach(::put) }.toString()
        val reasons = cipher.encrypt(reasonsJson, feedbackAad(persistedId, "reasons"))
        val comment = feedback.comment?.let { cipher.encrypt(it, feedbackAad(persistedId, "comment")) }
        dao.upsertFeedback(
            MessageFeedbackEntity(
                id = persistedId,
                messageId = feedback.messageId,
                versionId = feedback.versionId,
                rating = feedback.rating.name,
                reasonsCiphertext = reasons.ciphertext,
                reasonsIv = reasons.iv,
                commentCiphertext = comment?.ciphertext,
                commentIv = comment?.iv,
                createdAtMillis = feedback.createdAtMillis,
                synced = feedback.synced
            )
        )
    }

    override suspend fun getFeedback(messageId: String, versionId: String): MessageFeedback? = withContext(Dispatchers.IO) {
        val row = dao.getFeedback(messageId, versionId) ?: return@withContext null
        val reasonsText = cipher.decrypt(
            CipherPayload(row.reasonsCiphertext, row.reasonsIv),
            feedbackAad(row.id, "reasons")
        )
        val reasonsArray = JSONArray(reasonsText)
        val reasons = (0 until reasonsArray.length()).mapNotNull { reasonsArray.optString(it).takeIf(String::isNotBlank) }
        val comment = if (!row.commentCiphertext.isNullOrBlank() && !row.commentIv.isNullOrBlank()) {
            cipher.decrypt(
                CipherPayload(row.commentCiphertext, row.commentIv),
                feedbackAad(row.id, "comment")
            )
        } else null
        MessageFeedback(
            id = row.id,
            messageId = row.messageId,
            versionId = row.versionId,
            rating = FeedbackRating.valueOf(row.rating),
            reasons = reasons,
            comment = comment,
            createdAtMillis = row.createdAtMillis,
            synced = row.synced
        )
    }

    override suspend fun removeFeedback(messageId: String, versionId: String, rating: String) = withContext(Dispatchers.IO) {
        dao.removeFeedback(messageId, versionId, rating)
    }

    override suspend fun setPinned(id: String, pinned: Boolean, pinnedAtMillis: Long?) =
        withContext(Dispatchers.IO) {
            dao.setPinned(id, pinned, if (pinned) (pinnedAtMillis ?: System.currentTimeMillis()) else null)
        }

    override suspend fun deleteConversation(id: String) {
        withContext(Dispatchers.IO) { dao.deleteConversation(id) }
    }

    override suspend fun deleteAllConversations() {
        withContext(Dispatchers.IO) { dao.deleteAllConversations() }
    }

    override suspend fun getLatestSummary(sourceConversationId: String): ConversationSummary? =
        withContext(Dispatchers.IO) {
            val row = dao.latestSummary(sourceConversationId)
            if (row == null) null else summaryToDomain(row)
        }

    override suspend fun getSummary(summaryId: String): ConversationSummary? =
        withContext(Dispatchers.IO) {
            val row = dao.getSummaryById(summaryId)
            if (row == null) null else summaryToDomain(row)
        }

    override suspend fun saveSummary(summary: ConversationSummary) = withContext(Dispatchers.IO) {
        val encrypted = cipher.encrypt(
            summary.summaryText,
            summaryAad(summary.id, summary.sourceConversationId)
        )
        val saved = dao.saveSummaryIfSourceUnchanged(
            ConversationSummaryEntity(
                id = summary.id,
                sourceConversationId = summary.sourceConversationId,
                summaryCiphertext = encrypted.ciphertext,
                summaryIv = encrypted.iv,
                generatedAtMillis = summary.generatedAtMillis,
                sourceUpdatedAtMillis = summary.sourceUpdatedAtMillis,
                sourceMessageCount = summary.sourceMessageCount,
                summarizerVersion = summary.summarizerVersion
            )
        )
        check(saved) { "گفتگو هنگام خلاصه‌سازی تغییر کرد؛ دوباره تلاش کن." }
    }

    override suspend fun attachSummary(targetConversationId: String, summaryId: String) =
        withContext(Dispatchers.IO) {
            val target = dao.getConversationById(targetConversationId)
                ?: throw IllegalArgumentException("گفتگوی مقصد پیدا نشد.")
            val summary = dao.getSummaryById(summaryId)
                ?: throw IllegalArgumentException("خلاصه گفتگو پیدا نشد.")
            require(target.id != summary.sourceConversationId) {
                "خلاصه یک گفتگو را نمی‌توان به همان گفتگو متصل کرد."
            }
            dao.insertContextLink(
                ConversationContextLinkEntity(
                    id = UUID.randomUUID().toString(),
                    targetConversationId = targetConversationId,
                    summaryId = summaryId,
                    createdAtMillis = System.currentTimeMillis()
                )
            )
        }

    override suspend fun getAttachedSummaries(
        targetConversationId: String
    ): List<ConversationSummary> = withContext(Dispatchers.IO) {
        val result = ArrayList<ConversationSummary>()
        for (row in dao.getAttachedSummaries(targetConversationId)) {
            result += summaryToDomain(row)
        }
        result
    }

    private fun toDomain(row: ConversationEntity): Conversation {
        val title = cipher.decrypt(
            CipherPayload(row.titleCiphertext, row.titleIv),
            titleAad(row.id)
        )
        return Conversation(
            id = row.id,
            title = title,
            createdAtMillis = row.createdAtMillis,
            updatedAtMillis = row.updatedAtMillis,
            isArchived = row.isArchived,
            isPinned = row.isPinned,
            pinnedAtMillis = row.pinnedAtMillis
        )
    }

    private fun toDomain(row: ChatMessageEntity): ChatMessage {
        val text = cipher.decrypt(
            CipherPayload(row.textCiphertext, row.textIv),
            messageAad(row.id, row.conversationId)
        )
        return ChatMessage(
            id = row.id,
            conversationId = row.conversationId,
            role = MessageRole.valueOf(row.role),
            text = text,
            createdAtMillis = row.createdAtMillis,
            processingState = MessageProcessingState.valueOf(row.processingState),
            activeVersionId = row.activeVersionId,
            status = runCatching { ChatMessageStatus.valueOf(row.status) }.getOrDefault(ChatMessageStatus.DONE),
            editedAtMillis = row.editedAtMillis,
            isDeleted = row.isDeleted,
            parentMessageId = row.parentMessageId
        )
    }

    private suspend fun summaryToDomain(row: ConversationSummaryEntity): ConversationSummary {
        val source = dao.getConversationById(row.sourceConversationId)
            ?: throw IllegalStateException("گفتگوی مبدأ خلاصه وجود ندارد.")
        val sourceTitle = cipher.decrypt(
            CipherPayload(source.titleCiphertext, source.titleIv),
            titleAad(source.id)
        )
        val summaryText = cipher.decrypt(
            CipherPayload(row.summaryCiphertext, row.summaryIv),
            summaryAad(row.id, row.sourceConversationId)
        )
        return ConversationSummary(
            id = row.id,
            sourceConversationId = row.sourceConversationId,
            sourceTitle = sourceTitle,
            summaryText = summaryText,
            generatedAtMillis = row.generatedAtMillis,
            sourceUpdatedAtMillis = row.sourceUpdatedAtMillis,
            sourceMessageCount = row.sourceMessageCount,
            summarizerVersion = row.summarizerVersion
        )
    }

    private fun titleAad(id: String) = "hamsafar:conversation:$id:title"
    private fun messageAad(id: String, conversationId: String) =
        "hamsafar:conversation:$conversationId:message:$id"
    private fun summaryAad(id: String, sourceConversationId: String) =
        "hamsafar:conversation-summary:$sourceConversationId:$id"
    private fun versionAad(id: String, messageId: String) = "hamsafar:message-version:$messageId:$id"
    private fun feedbackAad(id: String, field: String) = "hamsafar:message-feedback:$id:$field"
}
