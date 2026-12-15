package app.hamsafar.android.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuredQuestionParserTest {

    private val singleJson = """
        {"type":"hamsafar_question","id":"q1","question":"کدام روز؟","selectionMode":"single","allowFreeText":true,"options":[{"id":"a","label":"شنبه"},{"id":"b","label":"یکشنبه"}]}
    """.trimIndent()

    @Test
    fun `parses single question block and removes it from display text`() {
        val raw = "سلام!\n\n```hamsafar-question\n$singleJson\n```\n"
        val parsed = StructuredQuestionParser.parse(raw, "m1")
        assertEquals("سلام!", parsed.displayText)
        assertEquals(1, parsed.questions.size)
        val q = parsed.questions.single()
        assertEquals("q1", q.id)
        assertEquals("کدام روز؟", q.question)
        assertEquals(QuestionSelectionMode.SINGLE, q.selectionMode)
        assertTrue(q.allowFreeText)
        assertEquals(listOf("a", "b"), q.options.map { it.id })
    }

    @Test
    fun `parses questions array with multiple mode`() {
        val raw = "```json\n{\"type\":\"hamsafar_question\",\"questions\":[" +
            "{\"question\":\"الف؟\",\"selectionMode\":\"multiple\",\"options\":[\"یک\",\"دو\",\"سه\"]}," +
            "{\"question\":\"ب؟\",\"options\":[{\"label\":\"بله\"},{\"label\":\"خیر\"}]}" +
            "]}\n```"
        val parsed = StructuredQuestionParser.parse(raw, "m2")
        assertEquals(2, parsed.questions.size)
        assertEquals(QuestionSelectionMode.MULTIPLE, parsed.questions[0].selectionMode)
        assertEquals(QuestionSelectionMode.SINGLE, parsed.questions[1].selectionMode)
        assertEquals("", parsed.displayText)
    }

    @Test
    fun `prose without block is unchanged`() {
        val parsed = StructuredQuestionParser.parse("متن ساده بدون سؤال", "m3")
        assertEquals("متن ساده بدون سؤال", parsed.displayText)
        assertTrue(parsed.questions.isEmpty())
    }

    @Test
    fun `malformed json keeps raw text and extracts nothing`() {
        val raw = "```hamsafar-question\n{not json\n```"
        val parsed = StructuredQuestionParser.parse(raw, "m4")
        assertTrue(parsed.questions.isEmpty())
        assertEquals(raw, parsed.displayText)
    }

    @Test
    fun `block with fewer than two options is rejected`() {
        val raw = "```hamsafar-question\n{\"question\":\"؟\",\"options\":[{\"label\":\"فقط\"}]}\n```"
        val parsed = StructuredQuestionParser.parse(raw, "m5")
        assertTrue(parsed.questions.isEmpty())
        assertEquals(raw, parsed.displayText)
    }

    @Test
    fun `incomplete streaming fence extracts nothing`() {
        val raw = "```hamsafar-question\n{\"type\":\"hamsafar_question\",\"question\":\"؟"
        val parsed = StructuredQuestionParser.parse(raw, "m6")
        assertTrue(parsed.questions.isEmpty())
        assertEquals(raw, parsed.displayText)
    }

    @Test
    fun `whole-message unfenced json is accepted`() {
        val parsed = StructuredQuestionParser.parse(singleJson, "m7")
        assertEquals(1, parsed.questions.size)
        assertEquals("", parsed.displayText)
    }

    @Test
    fun `canSubmit rules single vs multiple`() {
        val single = StructuredQuestion(
            "q", "؟", QuestionSelectionMode.SINGLE, allowFreeText = true,
            options = listOf(QuestionOption("a", "A"), QuestionOption("b", "B")),
        )
        assertTrue(single.canSubmit(1, ""))
        assertTrue(single.canSubmit(0, "متن آزاد"))
        assertFalse(single.canSubmit(0, "  "))
        assertFalse(single.canSubmit(2, ""))

        val multi = single.copy(selectionMode = QuestionSelectionMode.MULTIPLE)
        assertTrue(multi.canSubmit(2, ""))
        assertFalse(multi.canSubmit(0, "فقط متن"))
    }

    @Test
    fun `formatAnswer is deterministic`() {
        val q = StructuredQuestion(
            "q", "کدام روز؟", QuestionSelectionMode.MULTIPLE, allowFreeText = true,
            options = listOf(QuestionOption("a", "شنبه"), QuestionOption("b", "یکشنبه")),
        )
        val answer = StructuredQuestionParser.formatAnswer(q, listOf(q.options[0]), "  صبح  ")
        assertEquals("پاسخ به سؤال: کدام روز؟ شنبه — صبح", answer)
    }

    @Test
    fun `parses canonical question type shape`() {
        val raw = "```hamsafar-question\n" +
            "{\"type\":\"question\",\"text\":\"برنامهٔ اصلی فردا از چه ساعتی شروع می‌شود؟\",\"options\":[\"۸ صبح\",\"۹ صبح\",\"۱۰ صبح\"],\"allowFreeText\":true}\n```"
        val parsed = StructuredQuestionParser.parse(raw, "m8")
        assertEquals(1, parsed.questions.size)
        val q = parsed.questions.single()
        assertEquals("برنامهٔ اصلی فردا از چه ساعتی شروع می‌شود؟", q.question)
        assertEquals(QuestionSelectionMode.SINGLE, q.selectionMode)
        assertTrue(q.allowFreeText)
        assertEquals(listOf("۸ صبح", "۹ صبح", "۱۰ صبح"), q.options.map { it.label })
        assertEquals("", parsed.displayText)
    }

    @Test
    fun `invalid canonical question shape falls back to plain text`() {
        val raw = "```hamsafar-question\n{\"type\":\"question\",\"text\":\"؟\",\"options\":[\"فقط یکی\"]}\n```"
        val parsed = StructuredQuestionParser.parse(raw, "m9")
        assertTrue(parsed.questions.isEmpty())
        assertEquals(raw, parsed.displayText)
    }

    @Test
    fun `submission carries selected ids labels and trimmed free text`() {
        val q = StructuredQuestion(
            "q", "کدام روز؟", QuestionSelectionMode.SINGLE, allowFreeText = true,
            options = listOf(QuestionOption("a", "شنبه"), QuestionOption("b", "یکشنبه")),
        )
        val submission = StructuredQuestionParser.submission(q, listOf(q.options[1]), "  صبح  ")
        assertEquals(listOf("b"), submission.selectedOptionIds)
        assertEquals(listOf("یکشنبه"), submission.selectedOptionLabels)
        assertEquals("صبح", submission.freeText)
        assertEquals("پاسخ به سؤال: کدام روز؟ یکشنبه — صبح", submission.answerText)
    }

    @Test
    fun `appendUserText sends preset text and clears input`() {
        val state = ChatScreenState(inputText = "پیش‌نویس")
        val next = ChatStateLogic.appendUserText(state, id = "u9", timestamp = 42L, text = "پاسخ آماده")
        val user = next.messages.single() as ChatMessage.User
        assertEquals("پاسخ آماده", user.text)
        assertEquals("", next.inputText)
        assertTrue(next.isSending)
    }
}
