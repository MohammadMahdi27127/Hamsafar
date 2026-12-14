package app.hamsafar.android.feature.chat

import app.hamsafar.android.core.database.ChatMessageEntity
import app.hamsafar.android.core.database.ConversationDao
import app.hamsafar.android.core.database.ConversationEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationRepositoryTest {

    private fun repo(dao: ConversationDao, now: Long = 1_000L) =
        ConversationRepository(dao, clock = { now })

    @Test
    fun `first user message creates conversation with title and preview`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)

        repository.recordUserMessage(
            conversationId = "c1",
            type = ConversationType.PLANNER,
            messageId = "m1",
            text = "  برنامهٔ  فردا را بچین  ",
            timestamp = 100L,
        )

        val conversation = repository.loadConversation("c1")
        assertNotNull(conversation)
        assertEquals("برنامهٔ فردا را بچین", conversation!!.title)
        assertEquals(ConversationType.PLANNER, conversation.type)
        assertEquals(1, conversation.messageCount)
        assertEquals("برنامهٔ فردا را بچین", conversation.lastMessagePreview)

        val messages = repository.loadMessages("c1")
        assertEquals(1, messages.size)
        val user = messages.single() as ChatMessage.User
        assertEquals("برنامهٔ  فردا را بچین", user.text)
    }

    @Test
    fun `conversations are isolated from each other`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)

        repository.recordUserMessage("c1", ConversationType.NORMAL, "a1", "پیام اول", 10L)
        repository.recordAssistantMessage("c1", "a2", "پاسخ اول", 11L, null)
        repository.recordUserMessage("c2", ConversationType.PLANNER, "b1", "پیام دوم", 20L)

        assertEquals(listOf("پیام اول", "پاسخ اول"), repository.loadMessages("c1").map { textOf(it) })
        assertEquals(listOf("پیام دوم"), repository.loadMessages("c2").map { textOf(it) })
        assertEquals(ConversationType.NORMAL, repository.loadConversation("c1")!!.type)
        assertEquals(ConversationType.PLANNER, repository.loadConversation("c2")!!.type)
    }

    @Test
    fun `assistant message appends and updates preview and count`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)
        repository.recordUserMessage("c1", ConversationType.NORMAL, "u1", "سؤال", 10L)

        repository.recordAssistantMessage("c1", "a1", "پاسخ کامل", 20L, null)

        val conversation = repository.loadConversation("c1")!!
        assertEquals(2, conversation.messageCount)
        assertEquals("پاسخ کامل", conversation.lastMessagePreview)
        assertEquals(20L, conversation.updatedAtEpochMs)
        assertEquals(listOf("u1", "a1"), repository.loadMessages("c1").map { idOf(it) })
    }

    @Test
    fun `retried assistant write is idempotent`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)
        repository.recordUserMessage("c1", ConversationType.NORMAL, "u1", "سؤال", 10L)

        repository.recordAssistantMessage("c1", "a1", "پاسخ", 20L, null)
        repository.recordAssistantMessage("c1", "a1", "پاسخ", 20L, null)

        assertEquals(2, repository.loadConversation("c1")!!.messageCount)
        assertEquals(2, repository.loadMessages("c1").size)
    }

    @Test
    fun `blank assistant text is never stored`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)
        repository.recordUserMessage("c1", ConversationType.NORMAL, "u1", "سؤال", 10L)

        repository.recordAssistantMessage("c1", "a1", "   ", 20L, null)

        assertEquals(1, repository.loadMessages("c1").size)
    }

    @Test
    fun `rename persists custom title and marks it customized`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)
        repository.recordUserMessage("c1", ConversationType.NORMAL, "u1", "موضوع قدیمی", 10L)

        repository.renameConversation("c1", "  عنوان  دلخواه  ")

        val renamed = repository.loadConversation("c1")!!
        assertEquals("عنوان دلخواه", renamed.title)
        assertTrue(renamed.titleCustomized)
        assertTrue(dao.rows.getValue("c1").titleCustomized)
    }

    @Test
    fun `delete removes only the selected conversation and its messages`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)
        repository.recordUserMessage("c1", ConversationType.NORMAL, "u1", "اول", 10L)
        repository.recordAssistantMessage("c1", "a1", "پاسخ", 11L, null)
        repository.recordUserMessage("c2", ConversationType.PLANNER, "u2", "دوم", 20L)

        repository.deleteConversation("c1")

        assertNull(repository.loadConversation("c1"))
        assertTrue(repository.loadMessages("c1").isEmpty())
        assertTrue(dao.messages.values.none { it.conversationId == "c1" })
        assertNotNull(repository.loadConversation("c2"))
        assertEquals(1, repository.loadMessages("c2").size)
    }

    @Test
    fun `delete message updates conversation count and preview`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)
        repository.recordUserMessage("c1", ConversationType.NORMAL, "u1", "یکی", 10L)
        repository.recordUserMessage("c1", ConversationType.NORMAL, "u2", "دو", 20L)

        repository.deleteMessage("c1", "u2")

        val conversation = repository.loadConversation("c1")!!
        assertEquals(1, conversation.messageCount)
        assertEquals("یکی", conversation.lastMessagePreview)
    }

    @Test
    fun `list is ordered by last activity and search covers message content`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)
        repository.recordUserMessage("c1", ConversationType.NORMAL, "u1", "قرارداد اجاره", 10L)
        repository.recordUserMessage("c2", ConversationType.NORMAL, "u2", "خرید نان", 20L)

        val all = repository.listConversations()
        assertEquals(listOf("c2", "c1"), all.map { it.id })

        val found = repository.searchConversations("قرارداد")
        assertEquals(listOf("c1"), found.map { it.id })

        assertTrue(repository.searchConversations("ناموجود").isEmpty())
    }

    @Test
    fun `empty query returns full list`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)
        repository.recordUserMessage("c1", ConversationType.NORMAL, "u1", "سلام", 10L)

        assertEquals(1, repository.searchConversations("   ").size)
    }

    @Test
    fun `structured payload is stored with assistant message`() = runBlocking {
        val dao = FakeConversationDao()
        val repository = repo(dao)
        repository.recordUserMessage("c1", ConversationType.PLANNER, "u1", "برنامه", 10L)

        repository.recordAssistantMessage("c1", "a1", "برنامه پیشنهادی", 20L, "[{\"id\":\"q1\"}]")

        val stored = dao.messages.getValue("a1")
        assertEquals("structured_question", stored.messageType)
        assertEquals("[{\"id\":\"q1\"}]", stored.structuredPayload)
        assertFalse(repository.loadMessages("c1").single { idOf(it) == "a1" } !is ChatMessage.Assistant)
    }

    private fun textOf(message: ChatMessage): String = when (message) {
        is ChatMessage.User -> message.text
        is ChatMessage.Assistant -> message.text
        is ChatMessage.System -> message.text
    }

    private fun idOf(message: ChatMessage): String = when (message) {
        is ChatMessage.User -> message.id
        is ChatMessage.Assistant -> message.id
        is ChatMessage.System -> message.timestamp.toString()
    }
}

/** In-memory [ConversationDao] mirroring the Room contract. */
private class FakeConversationDao : ConversationDao {

    val rows = LinkedHashMap<String, ConversationEntity>()
    val messages = LinkedHashMap<String, ChatMessageEntity>()

    override fun listVisible(): List<ConversationEntity> =
        rows.values.filter { !it.isDeleted && !it.isArchived }
            .sortedWith(compareByDescending<ConversationEntity> { it.updatedAtEpochMs }.thenByDescending { it.id })

    override fun search(query: String): List<ConversationEntity> {
        val needle = query.removeSurrounding("%").replace("\\", "").lowercase()
        return rows.values.filter { row ->
            !row.isDeleted && (
                row.title.lowercase().contains(needle) ||
                    row.lastMessagePreview.lowercase().contains(needle) ||
                    messages.values.any { it.conversationId == row.id && it.content.lowercase().contains(needle) }
                )
        }.sortedByDescending { it.updatedAtEpochMs }
    }

    override fun getConversation(id: String): ConversationEntity? = rows[id]

    override fun messagesFor(conversationId: String): List<ChatMessageEntity> =
        messages.values.filter { it.conversationId == conversationId }.sortedBy { it.sequence }

    override fun maxSequence(conversationId: String): Int =
        messagesFor(conversationId).maxOfOrNull { it.sequence } ?: -1

    override fun sequenceOf(id: String): Int? = messages[id]?.sequence

    override fun messageCount(conversationId: String): Int =
        messages.values.count { it.conversationId == conversationId }

    override fun insertConversation(conversation: ConversationEntity) {
        rows[conversation.id] = conversation
    }

    override fun insertMessage(message: ChatMessageEntity): Long {
        if (messages.containsKey(message.id)) return -1L
        messages[message.id] = message
        return messages.size.toLong()
    }

    override fun updateMessageContent(
        id: String,
        content: String,
        structuredPayload: String?,
        editedAtEpochMs: Long?,
    ) {
        messages[id]?.let {
            messages[id] = it.copy(
                content = content,
                structuredPayload = structuredPayload,
                editedAtEpochMs = editedAtEpochMs,
                syncVersion = it.syncVersion + 1,
            )
        }
    }

    override fun deleteMessageById(id: String) {
        messages.remove(id)
    }

    override fun setCustomTitle(id: String, title: String, updatedAtEpochMs: Long) {
        rows[id]?.let {
            rows[id] = it.copy(title = title, titleCustomized = true, updatedAtEpochMs = updatedAtEpochMs)
        }
    }

    override fun setAutoTitle(id: String, title: String) {
        rows[id]?.let {
            if (!it.titleCustomized) rows[id] = it.copy(title = title)
        }
    }

    override fun bumpConversation(id: String, preview: String, updatedAtEpochMs: Long) {
        rows[id]?.let {
            rows[id] = it.copy(
                lastMessagePreview = preview,
                updatedAtEpochMs = updatedAtEpochMs,
                messageCount = it.messageCount + 1,
                syncVersion = it.syncVersion + 1,
            )
        }
    }

    override fun setPreview(id: String, preview: String) {
        rows[id]?.let { rows[id] = it.copy(lastMessagePreview = preview) }
    }

    override fun deleteConversationById(id: String) {
        rows.remove(id)
        messages.values.filter { it.conversationId == id }.map { it.id }.forEach { messages.remove(it) }
    }

    override fun updateCount(id: String, count: Int) {
        rows[id]?.let { rows[id] = it.copy(messageCount = count) }
    }
}
