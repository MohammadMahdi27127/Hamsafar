package app.hamsafar.android.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownSpeechTest {

    @Test
    fun `code fences including question payload are never spoken`() {
        val markdown = """
            پاسخ کوتاه است.
            ```hamsafar-question
            {"questions":[]}
            ```
        """.trimIndent()
        val clean = MarkdownSpeech.clean(markdown)
        assertEquals("پاسخ کوتاه است.", clean)
        assertFalse(clean.contains("questions"))
        assertFalse(clean.contains("```"))
    }

    @Test
    fun `links keep text and drop urls`() {
        assertEquals(
            "برای جزئیات اینجا را ببینید.",
            MarkdownSpeech.clean("برای جزئیات [اینجا](https://example.com) را ببینید."),
        )
    }

    @Test
    fun `tables become readable wording without pipes or dividers`() {
        val clean = MarkdownSpeech.clean(
            """
            | نام | ساعت |
            | --- | --- |
            | جلسه | ۱۰:۰۰ |
            """.trimIndent(),
        )
        assertFalse(clean.contains("|"))
        assertFalse(clean.contains("---"))
        assertTrue(clean.contains("جلسه"))
        assertTrue(clean.contains("۱۰:۰۰"))
    }

    @Test
    fun `headings emphasis and list markers are stripped`() {
        val clean = MarkdownSpeech.clean(
            """
            ## برنامه فردا
            - **کار مهم** را انجام بده
            1. اول _تمرین_
            """.trimIndent(),
        )
        assertEquals("برنامه فردا\nکار مهم را انجام بده\nاول تمرین", clean)
    }

    @Test
    fun `blank input stays blank`() {
        assertEquals("", MarkdownSpeech.clean(""))
        assertEquals("", MarkdownSpeech.clean("```\n```"))
    }
}
