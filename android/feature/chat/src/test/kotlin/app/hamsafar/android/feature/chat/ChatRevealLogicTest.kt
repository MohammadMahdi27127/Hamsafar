package app.hamsafar.android.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatRevealLogicTest {

    @Test
    fun `reveal never splits a word`() {
        val text = "سلام دنیای قشنگ"
        assertEquals(0, ChatRevealLogic.revealedLength(text, 3))
        assertEquals(4, ChatRevealLogic.revealedLength(text, 4))
        assertEquals(4, ChatRevealLogic.revealedLength(text, 5))
        assertEquals(4, ChatRevealLogic.revealedLength(text, 9))
        assertEquals(10, ChatRevealLogic.revealedLength(text, 10))
        assertEquals(15, ChatRevealLogic.revealedLength(text, 15))
    }

    @Test
    fun `reveal clamps to text bounds`() {
        val text = "کوتاه"
        assertEquals(0, ChatRevealLogic.revealedLength(text, -1))
        assertEquals(text.length, ChatRevealLogic.revealedLength(text, 99))
    }

    @Test
    fun `reveal keeps trailing whitespace hidden until the next word`() {
        val text = "یک\n\nدو"
        assertEquals(2, ChatRevealLogic.revealedLength(text, 4))
        assertEquals(6, ChatRevealLogic.revealedLength(text, 6))
    }

    @Test
    fun `reveal waits for content after a lone markdown marker`() {
        val bullet = "- ساعت خواب"
        assertEquals(0, ChatRevealLogic.revealedLength(bullet, 2))
        assertEquals(6, ChatRevealLogic.revealedLength(bullet, 6))

        val ordered = "1. اول"
        assertEquals(0, ChatRevealLogic.revealedLength(ordered, 3))
        assertEquals(6, ChatRevealLogic.revealedLength(ordered, 6))

        val heading = "## عنوان"
        assertEquals(0, ChatRevealLogic.revealedLength(heading, 3))
        assertEquals(8, ChatRevealLogic.revealedLength(heading, 8))

        val nested = "> - مورد"
        assertEquals(0, ChatRevealLogic.revealedLength(nested, 1))
        assertEquals(0, ChatRevealLogic.revealedLength(nested, 4))
        assertEquals(8, ChatRevealLogic.revealedLength(nested, 8))

        val bold = "** مهم**"
        assertEquals(0, ChatRevealLogic.revealedLength(bold, 2))
        assertEquals(8, ChatRevealLogic.revealedLength(bold, 8))

        val rule = "---\nسلام"
        assertEquals(0, ChatRevealLogic.revealedLength(rule, 3))
        assertEquals(8, ChatRevealLogic.revealedLength(rule, 8))
    }

    @Test
    fun `speed is calm at rest and capped for large backlogs`() {
        assertEquals(ChatRevealLogic.BASE_CHARS_PER_SECOND, ChatRevealLogic.speedCharsPerSecond(0), 0.001f)
        assertEquals(ChatRevealLogic.BASE_CHARS_PER_SECOND, ChatRevealLogic.speedCharsPerSecond(-5), 0.001f)
        assertEquals(42f, ChatRevealLogic.speedCharsPerSecond(100), 0.001f)
        assertEquals(ChatRevealLogic.MAX_CHARS_PER_SECOND, ChatRevealLogic.speedCharsPerSecond(10_000), 0.001f)
    }
}
