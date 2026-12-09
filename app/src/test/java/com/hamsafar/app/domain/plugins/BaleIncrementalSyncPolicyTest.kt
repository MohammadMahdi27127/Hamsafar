package com.hamsafar.app.domain.plugins

import org.junit.Assert.assertEquals
import org.junit.Test

class BaleIncrementalSyncPolicyTest {
    private fun message(time: Long, text: String = "پیام $time") = BaleVisibleMessage(
        providerMessageId = "id-$time",
        sender = "فرستنده",
        body = text,
        timestampMillis = time,
        isOutgoing = false
    )

    @Test
    fun firstSyncIsBoundedToThirtyNewestVisibleMessages() {
        val input = (1L..45L).map { message(it * 1_000L) }
        val result = BaleIncrementalSyncPolicy.eligibleMessages(input, 0L)
        assertEquals(30, result.size)
        assertEquals(16_000L, result.first().timestampMillis)
        assertEquals(45_000L, result.last().timestampMillis)
    }

    @Test
    fun laterSyncUsesOnlyFiveMinuteOverlapAroundCursor() {
        val cursor = 1_000_000L
        val input = listOf(
            message(cursor - 300_001L),
            message(cursor - 300_000L),
            message(cursor),
            message(cursor + 1_000L)
        )
        val result = BaleIncrementalSyncPolicy.eligibleMessages(input, cursor)
        assertEquals(listOf(cursor - 300_000L, cursor, cursor + 1_000L), result.map { it.timestampMillis })
    }

    @Test
    fun blankBodiesAndMissingTimestampsAreIgnored() {
        val input = listOf(
            message(1_000L, " "),
            message(0L, "بدون زمان"),
            message(2_000L, "معتبر")
        )
        val result = BaleIncrementalSyncPolicy.eligibleMessages(input, 0L)
        assertEquals(listOf(2_000L), result.map { it.timestampMillis })
    }
    @Test
    fun laterSyncIsBoundedToAtMostOneHundredVisibleMessages() {
        val cursor = 1_000_000L
        val input = (1L..180L).map { message(cursor + it * 1_000L) }
        val result = BaleIncrementalSyncPolicy.eligibleMessages(input, cursor)
        assertEquals(100, result.size)
        assertEquals(cursor + 81_000L, result.first().timestampMillis)
        assertEquals(cursor + 180_000L, result.last().timestampMillis)
    }

    @Test
    fun repeatedProviderIdsInOneDomPassAreDeduplicatedBeforePersistence() {
        val original = message(5_000L, "یک پیام")
        val duplicate = original.copy(body = "متن تکراری DOM")
        val result = BaleIncrementalSyncPolicy.eligibleMessages(listOf(original, duplicate), 0L)
        assertEquals(1, result.size)
    }

}
