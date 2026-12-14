package app.hamsafar.android.feature.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatAutoScrollLogicTest {

    @Test
    fun `at bottom when last item visible within threshold`() {
        assertTrue(
            ChatAutoScrollLogic.isAtBottom(
                lastVisibleIndex = 9,
                lastItemEndPx = 1000,
                viewportEndPx = 980,
                totalItemCount = 10,
            )
        )
    }

    @Test
    fun `not at bottom when earlier item is last visible`() {
        assertFalse(
            ChatAutoScrollLogic.isAtBottom(
                lastVisibleIndex = 4,
                lastItemEndPx = 900,
                viewportEndPx = 980,
                totalItemCount = 10,
            )
        )
    }

    @Test
    fun `not at bottom when last item extends far below viewport`() {
        assertFalse(
            ChatAutoScrollLogic.isAtBottom(
                lastVisibleIndex = 9,
                lastItemEndPx = 3000,
                viewportEndPx = 980,
                totalItemCount = 10,
            )
        )
    }

    @Test
    fun `empty list counts as at bottom`() {
        assertTrue(
            ChatAutoScrollLogic.isAtBottom(
                lastVisibleIndex = -1,
                lastItemEndPx = 0,
                viewportEndPx = 0,
                totalItemCount = 0,
            )
        )
    }

    @Test
    fun `shouldAutoScroll follows follow flag or force`() {
        assertTrue(ChatAutoScrollLogic.shouldAutoScroll(follow = true, force = false))
        assertFalse(ChatAutoScrollLogic.shouldAutoScroll(follow = false, force = false))
        assertTrue(ChatAutoScrollLogic.shouldAutoScroll(follow = false, force = true))
    }
}
