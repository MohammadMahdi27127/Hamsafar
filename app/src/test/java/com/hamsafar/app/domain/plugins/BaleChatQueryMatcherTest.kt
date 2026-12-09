package com.hamsafar.app.domain.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BaleChatQueryMatcherTest {
    private fun chat(id: String, title: String, selected: Boolean = true) = BaleChatSummary(
        id = id,
        title = title,
        isSelected = selected,
        lastMessageTimestampMillis = 0L,
        lastSuccessfulSyncAtMillis = null
    )

    @Test
    fun matchesNamedChannelAcrossPersianAndLatinDigits() {
        val selected = chat("chat-27", "کانال صفا ۲۷")
        val result = BaleChatQueryMatcher.findMentionedChat(
            "در کانال صفا 27 چه پیامی آمده؟",
            listOf(selected)
        )
        assertEquals("chat-27", result?.id)
    }

    @Test
    fun choosesLongestMatchingChatTitle() {
        val short = chat("short", "صفا")
        val long = chat("long", "کانال صفا ۲۷")
        val result = BaleChatQueryMatcher.findMentionedChat(
            "در کانال صفا ۲۷ چه پیام جدیدی آمده؟",
            listOf(short, long)
        )
        assertEquals("long", result?.id)
    }

    @Test
    fun pendingQueueStopsAtPerChatAndGlobalCapsWithoutOverwritingRows() {
        assertTrue(BalePendingQueuePolicy.canAccept(499, 1_999, 1))
        assertFalse(BalePendingQueuePolicy.canAccept(500, 1_000, 1))
        assertFalse(BalePendingQueuePolicy.canAccept(100, 2_000, 1))
    }

    @Test
    fun recognizesTargetedConversationQuestion() {
        assertTrue(BaleChatQueryMatcher.isTargetedMessageQuestion("در کانال صفا ۲۷ چه پیامی آمده؟"))
        assertTrue(BaleChatQueryMatcher.isTargetedMessageQuestion("در کانال صفا ۲۷ چی اومده؟"))
        assertNull(BaleChatQueryMatcher.findMentionedChat("سلام هم‌سفر", listOf(chat("x", "کانال صفا ۲۷"))))
    }
}
