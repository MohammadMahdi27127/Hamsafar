package app.hamsafar.android.feature.chat

import app.hamsafar.android.core.database.AttachmentDao
import app.hamsafar.android.core.database.ChatAttachmentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentRepositoryTest {

    private fun picked(name: String = "report.pdf", mime: String = "application/pdf", size: Long = 1024L) =
        PickedAttachment(
            displayName = name,
            mimeType = mime,
            byteSize = size,
            localUri = "content://picked/$name",
            persistable = true,
        )

    @Test
    fun `picked attachment is stored unbound then bound to sent message`() = runBlocking {
        val dao = FakeAttachmentDao()
        val repository = AttachmentRepository(dao, Dispatchers.Unconfined)

        val attachment = repository.addPending(picked())
        assertEquals(attachment.id, dao.rows.single().id)
        assertNull(dao.rows.single().conversationId)
        assertNull(dao.rows.single().messageId)
        assertEquals("local", dao.rows.single().uploadStatus)

        repository.bindToMessage(listOf(attachment.id), "c1", "m1")
        val restored = repository.byConversation("c1")
        assertEquals(listOf(attachment), restored["m1"])
    }

    @Test
    fun `unbound attachments are not returned for a conversation`() = runBlocking {
        val dao = FakeAttachmentDao()
        val repository = AttachmentRepository(dao, Dispatchers.Unconfined)
        repository.addPending(picked())
        assertTrue(repository.byConversation("c1").isEmpty())
    }

    @Test
    fun `removing an attachment deletes its metadata`() = runBlocking {
        val dao = FakeAttachmentDao()
        val repository = AttachmentRepository(dao, Dispatchers.Unconfined)
        val attachment = repository.addPending(picked(name = "photo.png", mime = "image/png"))
        repository.delete(attachment.id)
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun `metadata survives fake reload in insertion order`() = runBlocking {
        val dao = FakeAttachmentDao()
        val repository = AttachmentRepository(dao, Dispatchers.Unconfined)
        val first = repository.addPending(picked(name = "a.pdf"))
        val second = repository.addPending(picked(name = "b.png", mime = "image/png"))
        repository.bindToMessage(listOf(first.id, second.id), "c9", "m9")
        val restored = repository.byConversation("c9").getValue("m9")
        assertEquals(listOf("a.pdf", "b.png"), restored.map { it.displayName })
    }
}

private class FakeAttachmentDao : AttachmentDao {
    val rows = mutableListOf<ChatAttachmentEntity>()

    override fun insert(attachment: ChatAttachmentEntity): Long {
        if (rows.any { it.id == attachment.id }) return -1L
        rows += attachment
        return rows.size.toLong()
    }

    override fun bindToMessage(ids: List<String>, conversationId: String, messageId: String) {
        rows.replaceAll { row ->
            if (row.id in ids) row.copy(conversationId = conversationId, messageId = messageId) else row
        }
    }

    override fun forConversation(conversationId: String): List<ChatAttachmentEntity> =
        rows.filter { it.conversationId == conversationId && it.messageId != null }
            .sortedBy { it.createdAtEpochMs }

    override fun deleteById(id: String) {
        rows.removeAll { it.id == id }
    }

    override fun deleteStalePending(beforeEpochMs: Long) {
        rows.removeAll { it.conversationId == null && it.createdAtEpochMs < beforeEpochMs }
    }
}
