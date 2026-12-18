package app.hamsafar.android.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatStateLogicTest {

    private fun state(text: String = "") = ChatScreenState(inputText = text)

    @Test
    fun `canSend requires text and no in-flight send`() {
        assertFalse(ChatStateLogic.canSend(state("")))
        assertTrue(ChatStateLogic.canSend(state("hi")))
        assertFalse(ChatStateLogic.canSend(state("hi").copy(isSending = true)))
    }

    @Test
    fun `appendUser adds message clears input and marks sending`() {
        val next = ChatStateLogic.appendUser(state("  hi  "), id = "u1", timestamp = 10L)
        assertEquals(1, next.messages.size)
        val user = next.messages.single() as ChatMessage.User
        assertEquals("hi", user.text)
        assertEquals("", next.inputText)
        assertTrue(next.isSending)
        assertEquals(null, next.errorMessage)
    }

    @Test
    fun `duplicate submission is prevented once sending`() {
        val first = ChatStateLogic.appendUser(state("hi"), id = "u1", timestamp = 10L)
        val second = ChatStateLogic.appendUser(first, id = "u2", timestamp = 11L)
        assertSame(first, second)
        assertEquals(1, second.messages.size)
    }

    @Test
    fun `beginAssistant appends streaming placeholder`() {
        val next = ChatStateLogic.beginAssistant(state(), id = "a1", timestamp = 20L)
        val assistant = next.messages.single() as ChatMessage.Assistant
        assertEquals("a1", assistant.id)
        assertTrue(assistant.isStreaming)
        assertEquals("", assistant.text)
    }

    @Test
    fun `appendDelta accumulates on the matching assistant only`() {
        var current = ChatStateLogic.beginAssistant(state(), id = "a1", timestamp = 20L)
        current = ChatStateLogic.appendDelta(current, "a1", "سلام")
        current = ChatStateLogic.appendDelta(current, "a1", " دنیا")
        current = ChatStateLogic.appendDelta(current, "other", "!")
        val assistant = current.messages.single() as ChatMessage.Assistant
        assertEquals("سلام دنیا", assistant.text)
    }

    @Test
    fun `succeed clears streaming and send flag`() {
        var current = ChatStateLogic.beginAssistant(state(), id = "a1", timestamp = 20L)
        current = ChatStateLogic.appendDelta(current, "a1", "ok")
        val done = ChatStateLogic.succeed(current, "a1")
        val assistant = done.messages.single() as ChatMessage.Assistant
        assertFalse(assistant.isStreaming)
        assertFalse(done.isSending)
        assertEquals(null, done.errorMessage)
    }

    @Test
    fun `fail removes empty placeholder and surfaces error`() {
        val current = ChatStateLogic.beginAssistant(state(), id = "a1", timestamp = 20L)
        val failed = ChatStateLogic.fail(current, "a1", "boom")
        assertTrue(failed.messages.isEmpty())
        assertFalse(failed.isSending)
        assertEquals("boom", failed.errorMessage)
    }

    @Test
    fun `fail keeps partial streamed text but stops streaming`() {
        var current = ChatStateLogic.beginAssistant(state(), id = "a1", timestamp = 20L)
        current = ChatStateLogic.appendDelta(current, "a1", "partial")
        val failed = ChatStateLogic.fail(current, "a1", "boom")
        val assistant = failed.messages.single() as ChatMessage.Assistant
        assertEquals("partial", assistant.text)
        assertFalse(assistant.isStreaming)
        assertEquals("boom", failed.errorMessage)
    }

    @Test
    fun `composer action switches between voice send and stop`() {
        assertEquals(ChatComposerAction.VOICE, ChatStateLogic.composerAction(isSending = false, text = ""))
        assertEquals(ChatComposerAction.VOICE, ChatStateLogic.composerAction(isSending = false, text = "   "))
        assertEquals(ChatComposerAction.SEND, ChatStateLogic.composerAction(isSending = false, text = "سلام"))
        assertEquals(ChatComposerAction.STOP, ChatStateLogic.composerAction(isSending = true, text = "سلام"))
        assertEquals(ChatComposerAction.STOP, ChatStateLogic.composerAction(isSending = true, text = ""))
    }

    @Test
    fun `greeting follows the local hour`() {
        assertEquals("شب بخیر", ChatStateLogic.greetingForHour(0))
        assertEquals("شب بخیر", ChatStateLogic.greetingForHour(4))
        assertEquals("صبح بخیر", ChatStateLogic.greetingForHour(5))
        assertEquals("صبح بخیر", ChatStateLogic.greetingForHour(8))
        assertEquals("صبح بخیر", ChatStateLogic.greetingForHour(11))
        assertEquals("ظهر بخیر", ChatStateLogic.greetingForHour(12))
        assertEquals("ظهر بخیر", ChatStateLogic.greetingForHour(13))
        assertEquals("ظهر بخیر", ChatStateLogic.greetingForHour(15))
        assertEquals("عصر بخیر", ChatStateLogic.greetingForHour(16))
        assertEquals("عصر بخیر", ChatStateLogic.greetingForHour(18))
        assertEquals("شب بخیر", ChatStateLogic.greetingForHour(19))
        assertEquals("شب بخیر", ChatStateLogic.greetingForHour(23))
    }

    @Test
    fun `composer send appends attachments and clears composer list`() {
        val attachment = ChatAttachment(
            id = "att1",
            displayName = "report.pdf",
            mimeType = "application/pdf",
            byteSize = 1024L,
            localUri = "content://x/1",
        )
        val current = state("ببین").copy(attachments = listOf(attachment))
        val next = ChatStateLogic.appendUser(current, id = "u1", timestamp = 10L)
        val user = next.messages.single() as ChatMessage.User
        assertEquals(listOf(attachment), user.attachments)
        assertTrue(next.attachments.isEmpty())
    }

    @Test
    fun `non composer send does not attach pending composer files`() {
        val attachment = ChatAttachment("att1", "a.png", "image/png", 10L, "content://x/2")
        val current = state().copy(inputText = "", attachments = listOf(attachment))
        val next = ChatStateLogic.appendUserText(
            state = current,
            id = "u2",
            timestamp = 11L,
            text = "پاسخ صوتی",
            attachments = emptyList(),
            clearComposerAttachments = false,
        )
        val user = next.messages.single() as ChatMessage.User
        assertTrue(user.attachments.isEmpty())
        assertEquals(listOf(attachment), next.attachments)
    }

    @Test
    fun `stopStreaming keeps partial text and marks stopped`() {
        var current = ChatStateLogic.beginAssistant(state(), id = "a1", timestamp = 20L)
        current = ChatStateLogic.appendDelta(current, "a1", "نیمه‌کاره")
        val stopped = ChatStateLogic.stopStreaming(current)
        val assistant = stopped.messages.single() as ChatMessage.Assistant
        assertEquals("نیمه‌کاره", assistant.text)
        assertFalse(assistant.isStreaming)
        assertTrue(assistant.isStopped)
        assertFalse(stopped.isSending)
    }

    @Test
    fun `stream buffer coalesces tokens in order and drains once`() {
        val buffer = ChatStreamBuffer()
        assertEquals(null, buffer.drain())
        buffer.append("سلام")
        buffer.append("")
        buffer.append(" دنیا")
        buffer.append("!")
        assertEquals("سلام دنیا!", buffer.drain())
        assertEquals(null, buffer.drain())
    }

    @Test
    fun `stream buffer flush interval is about one frame`() {
        assertEquals(33L, ChatStreamBuffer.FLUSH_INTERVAL_MS)
    }
}
