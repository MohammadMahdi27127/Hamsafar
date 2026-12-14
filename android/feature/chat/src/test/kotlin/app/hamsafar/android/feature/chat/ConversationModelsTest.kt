package app.hamsafar.android.feature.chat

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationModelsTest {

    private fun conversation(
        id: String,
        type: ConversationType = ConversationType.NORMAL,
        updatedAt: Long,
    ) = StoredConversation(
        id = id,
        title = "t-$id",
        type = type,
        createdAtEpochMs = updatedAt,
        updatedAtEpochMs = updatedAt,
        lastMessagePreview = "p",
        messageCount = 1,
        isArchived = false,
        titleCustomized = false,
    )

    @Test
    fun `title collapses whitespace and markdown fences`() {
        val title = ConversationText.title(
            "  ```json\n{\"a\":1}\n```\n\n  سلام   دنیا  \n برنامه فردا  ",
            ConversationType.NORMAL,
        )
        assertEquals("سلام دنیا برنامه فردا", title)
    }

    @Test
    fun `title truncates long text with ellipsis`() {
        val long = (1..40).joinToString(" ") { "کلمه$it" }
        val title = ConversationText.title(long, ConversationType.NORMAL)
        assertTrue(title.length <= 49)
        assertTrue(title.endsWith("…"))
    }

    @Test
    fun `title falls back per conversation type`() {
        assertEquals("گفتگوی جدید", ConversationText.title("   ", ConversationType.NORMAL))
        assertEquals("برنامه‌ریزی جدید", ConversationText.title("   ", ConversationType.PLANNER))
    }

    @Test
    fun `wire values round trip and unknown defaults to normal`() {
        assertEquals(ConversationType.PLANNER, ConversationType.fromWire("PLANNER"))
        assertEquals(ConversationType.PLANNER, ConversationType.fromWire("planner"))
        assertEquals(ConversationType.NORMAL, ConversationType.fromWire("nope"))
        assertEquals(ConversationType.NORMAL, ConversationType.fromWire(null))
    }

    @Test
    fun `sections group by local day and order newest first`() {
        val zone = ZoneId.of("UTC")
        val now = 1_700_000_000_000L
        val day = 86_400_000L
        val list = listOf(
            conversation("today", updatedAt = now - 1_000),
            conversation("yesterday", updatedAt = now - day),
            conversation("recent", updatedAt = now - 3 * day),
            conversation("old", type = ConversationType.PLANNER, updatedAt = now - 30 * day),
        )
        val sections = ConversationDates.sections(list, now, zone)
        assertEquals(listOf("امروز", "دیروز", "۷ روز گذشته", "قدیمی‌تر"), sections.map { it.label })
        assertEquals("today", sections[0].conversations.single().id)
        assertEquals("yesterday", sections[1].conversations.single().id)
        assertEquals("recent", sections[2].conversations.single().id)
        assertEquals(ConversationType.PLANNER, sections[3].conversations.single().type)
    }

    @Test
    fun `section ordering stays descending within a bucket`() {
        val now = 1_700_000_000_000L
        val sections = ConversationDates.sections(
            listOf(
                conversation("older", updatedAt = now - 5_000),
                conversation("newer", updatedAt = now - 1_000),
            ),
            now,
            ZoneId.of("UTC"),
        )
        assertEquals(listOf("newer", "older"), sections.single().conversations.map { it.id })
    }

    @Test
    fun `persian digits helper`() {
        assertEquals("۱۲۳", ConversationDates.toPersianDigits("123"))
        assertEquals("روز ۵", ConversationDates.toPersianDigits("روز 5"))
    }
}
