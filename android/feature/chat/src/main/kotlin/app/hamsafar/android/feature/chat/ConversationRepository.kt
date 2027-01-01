package app.hamsafar.android.feature.chat

import app.hamsafar.android.core.database.ChatMessageEntity
import app.hamsafar.android.core.database.ConversationDao
import app.hamsafar.android.core.database.ConversationEntity
import app.hamsafar.android.core.database.QuestionAnswerDao
import app.hamsafar.android.core.database.QuestionAnswerEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * Local-first conversation repository over the Room [ConversationDao].
 *
 * - All Room access happens off the main thread (Dispatchers.IO).
 * - Writes are serialized by a Mutex so concurrent user/assistant
 *   persistence can never race the per-conversation sequence counter.
 * - Writes are idempotent at the entity level (primary-key IGNORE) so
 *   retries never duplicate messages.
 * - Markdown source text and structured-question payloads are stored
 *   verbatim; only conversation metadata is derived.
 */
class ConversationRepository(
    private val dao: ConversationDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val questionAnswerDao: QuestionAnswerDao? = null,
) {
    private val writeMutex = Mutex()

    private val schemaVersion = 1
    private val initialSyncVersion = 1L

    suspend fun listConversations(): List<StoredConversation> = io {
        dao.listVisible().map { it.toModel() }
    }

    suspend fun searchConversations(query: String): List<StoredConversation> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return listConversations()
        val pattern = "%${escapeLike(trimmed)}%"
        return io { dao.search(pattern).map { it.toModel() } }
    }

    suspend fun loadConversation(conversationId: String): StoredConversation? = io {
        dao.getConversation(conversationId)?.toModel()
    }

    suspend fun loadMessages(conversationId: String): List<ChatMessage> = io {
        val answersByMessage = questionAnswerDao
            ?.forConversation(conversationId)
            .orEmpty()
            .groupBy { it.messageId }
        dao.messagesFor(conversationId).mapNotNull { entity ->
            val message = entity.toChatMessage()
            if (message is ChatMessage.Assistant) {
                val answers = answersByMessage[message.id].orEmpty().map { it.toModel() }
                if (answers.isEmpty()) message else message.copy(questionAnswers = answers)
            } else {
                message
            }
        }
    }

    suspend fun loadQuestionAnswers(conversationId: String): List<StoredQuestionAnswer> = io {
        questionAnswerDao?.forConversation(conversationId).orEmpty().map { it.toModel() }
    }

    /**
     * Persists a user message; creates the conversation on the first
     * meaningful message (never an empty conversation).
     */
    suspend fun recordUserMessage(
        conversationId: String,
        type: ConversationType,
        messageId: String,
        text: String,
        timestamp: Long,
    ) = writeMutex.withLock {
        val clean = text.trim()
        if (clean.isEmpty()) return@withLock
        io {
            val existing = dao.getConversation(conversationId)
            val message = ChatMessageEntity(
                id = messageId,
                conversationId = conversationId,
                role = ROLE_USER,
                content = clean,
                messageType = TYPE_TEXT,
                structuredPayload = null,
                sequence = 0,
                createdAtEpochMs = timestamp,
                status = STATUS_COMPLETE,
                editedAtEpochMs = null,
                syncVersion = initialSyncVersion,
            )
            if (existing == null) {
                val conversation = ConversationEntity(
                    id = conversationId,
                    title = ConversationText.title(clean, type),
                    type = type.wire,
                    createdAtEpochMs = timestamp,
                    updatedAtEpochMs = timestamp,
                    lastMessagePreview = ConversationText.preview(clean),
                    messageCount = 1,
                    isArchived = false,
                    isDeleted = false,
                    isBookmarked = false,
                    titleCustomized = false,
                    schemaVersion = schemaVersion,
                    syncVersion = initialSyncVersion,
                )
                dao.createWithFirstMessage(conversation, message.copy(sequence = 0))
            } else {
                val next = dao.maxSequence(conversationId) + 1
                dao.appendMessage(
                    message = message.copy(sequence = next),
                    preview = ConversationText.preview(clean),
                    updatedAtEpochMs = timestamp,
                )
            }
        }
    }

    /** Persists a completed assistant message (streaming never reaches disk). */
    suspend fun recordAssistantMessage(
        conversationId: String,
        messageId: String,
        text: String,
        timestamp: Long,
        structuredPayload: String?,
    ) = writeMutex.withLock {
        val clean = text.trim()
        if (clean.isEmpty()) return@withLock
        io {
            val next = dao.maxSequence(conversationId) + 1
            dao.appendMessage(
                message = ChatMessageEntity(
                    id = messageId,
                    conversationId = conversationId,
                    role = ROLE_ASSISTANT,
                    content = text,
                    messageType = if (structuredPayload != null) TYPE_STRUCTURED else TYPE_TEXT,
                    structuredPayload = structuredPayload,
                    sequence = next,
                    createdAtEpochMs = timestamp,
                    status = STATUS_COMPLETE,
                    editedAtEpochMs = null,
                    syncVersion = initialSyncVersion,
                ),
                preview = ConversationText.preview(clean),
                updatedAtEpochMs = timestamp,
            )
        }
    }

    /**
     * Persists the answer submitted for one structured question in the
     * assistant [messageId]. Idempotent per (messageId, questionId): a
     * retry or double submit never duplicates the row.
     */
    suspend fun recordQuestionAnswer(
        conversationId: String,
        messageId: String,
        questionId: String,
        selectedOptionIds: List<String>,
        freeText: String?,
        answerText: String,
        answeredAtEpochMs: Long,
        userMessageId: String? = null,
    ) = writeMutex.withLock {
        val answerDao = questionAnswerDao ?: return@withLock
        val cleanAnswer = answerText.trim()
        if (cleanAnswer.isEmpty() || messageId.isBlank() || questionId.isBlank()) return@withLock
        io {
            answerDao.insert(
                QuestionAnswerEntity(
                    messageId = messageId,
                    questionId = questionId,
                    conversationId = conversationId,
                    selectedOptionIds = JSONArray(selectedOptionIds).toString(),
                    freeText = freeText?.trim()?.ifBlank { null },
                    answerText = cleanAnswer,
                    answeredAtEpochMs = answeredAtEpochMs,
                    userMessageId = userMessageId,
                )
            )
        }
    }

    suspend fun updateUserMessage(
        conversationId: String,
        messageId: String,
        text: String,
        editedAt: Long,
    ) = writeMutex.withLock {
        val clean = text.trim()
        if (clean.isEmpty()) return@withLock
        io {
            dao.updateMessageContent(messageId, clean, null, editedAt)
            val sequence = dao.sequenceOf(messageId)
            if (sequence != null && sequence == dao.maxSequence(conversationId)) {
                dao.setPreview(conversationId, ConversationText.preview(clean))
            }
        }
    }

    /**
     * Applies an edit to a user message and removes every message that
     * followed it (the obsolete reply branch), then refreshes the preview so
     * a regenerated reply can be appended cleanly after the edited turn.
     * Idempotent: re-running with the same edit yields the same transcript.
     */
    suspend fun editUserMessageAndTruncate(
        conversationId: String,
        messageId: String,
        text: String,
        editedAt: Long,
    ) = writeMutex.withLock {
        val clean = text.trim()
        if (clean.isEmpty()) return@withLock
        io {
            dao.updateMessageContent(messageId, clean, null, editedAt)
            val sequence = dao.sequenceOf(messageId)
            if (sequence != null) {
                dao.deleteMessagesAfterAndSyncCount(conversationId, sequence)
            }
            val remaining = dao.messagesFor(conversationId)
            dao.setPreview(conversationId, remaining.lastOrNull()?.let { ConversationText.preview(it.content) } ?: "")
        }
    }

    suspend fun deleteMessage(conversationId: String, messageId: String) = writeMutex.withLock {
        io {
            dao.deleteMessageAndDecrement(messageId, conversationId)
            val remaining = dao.messagesFor(conversationId)
            val last = remaining.lastOrNull()
            dao.setPreview(conversationId, last?.let { ConversationText.preview(it.content) } ?: "")
        }
    }

    suspend fun renameConversation(conversationId: String, title: String) = writeMutex.withLock {
        val clean = ConversationText.sanitize(title)
        if (clean.isBlank()) return@withLock
        io { dao.setCustomTitle(conversationId, clean.take(80), clock()) }
    }

    /** Deletes only this conversation and (by FK cascade) its messages. */
    suspend fun deleteConversation(conversationId: String) = writeMutex.withLock {
        io { dao.deleteConversationById(conversationId) }
    }

    /** Marks or unmarks (نشان) a conversation; the flag drives the star in History. */
    suspend fun setBookmarked(conversationId: String, bookmarked: Boolean) = writeMutex.withLock {
        io { dao.setBookmarked(conversationId, bookmarked) }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(ioDispatcher) { block() }

    private fun escapeLike(value: String): String = value
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")

    private companion object {
        const val ROLE_USER = "user"
        const val ROLE_ASSISTANT = "assistant"
        const val ROLE_SYSTEM = "system"
        const val TYPE_TEXT = "text"
        const val TYPE_STRUCTURED = "structured_question"
        const val TYPE_SYSTEM = "system"
        const val STATUS_COMPLETE = "complete"
    }
}

private fun ConversationEntity.toModel(): StoredConversation = StoredConversation(
    id = id,
    title = title,
    type = ConversationType.fromWire(type),
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    lastMessagePreview = lastMessagePreview,
    messageCount = messageCount,
    isArchived = isArchived,
    isBookmarked = isBookmarked,
    titleCustomized = titleCustomized,
)

private fun ChatMessageEntity.toChatMessage(): ChatMessage? = when (role) {
    "user" -> ChatMessage.User(
        id = id,
        text = content,
        timestamp = createdAtEpochMs,
        editedAt = editedAtEpochMs,
    )
    "assistant" -> ChatMessage.Assistant(
        id = id,
        text = content,
        timestamp = createdAtEpochMs,
        isStreaming = false,
    )
    "system" -> ChatMessage.System(text = content, timestamp = createdAtEpochMs)
    else -> null
}

private fun QuestionAnswerEntity.toModel(): StoredQuestionAnswer = StoredQuestionAnswer(
    messageId = messageId,
    questionId = questionId,
    conversationId = conversationId,
    selectedOptionIds = decodeOptionIds(selectedOptionIds),
    freeText = freeText,
    answerText = answerText,
    answeredAtEpochMs = answeredAtEpochMs,
    userMessageId = userMessageId,
)

private fun decodeOptionIds(raw: String): List<String> = runCatching {
    val array = JSONArray(raw)
    buildList {
        for (index in 0 until array.length()) {
            val value = array.optString(index, "")
            if (value.isNotBlank()) add(value)
        }
    }
}.getOrDefault(emptyList())
