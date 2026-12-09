package com.hamsafar.app.domain.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BaleSyncCoordinatorTest {
    @Test
    fun coordinatorAllowsOnlyOneForegroundRefreshAndClearsItOnCompletion() {
        val coordinator = BaleSyncCoordinator()
        val first = coordinator.request("conversation-1", "برو بله را بررسی کن")

        assertNotNull(first)
        assertNull(coordinator.request("conversation-2", "بررسی دوباره"))
        assertEquals(first?.id, coordinator.activeRequest.value?.id)

        coordinator.complete(
            BaleSyncCompletion(
                requestId = requireNotNull(first).id,
                conversationId = "conversation-1",
                originalUserText = "برو بله را بررسی کن",
                selectedChatCount = 1,
                syncedChatCount = 1,
                insertedMessageCount = 3,
                skippedChatCount = 0,
                analysisEnabled = true,
                analysisSucceeded = true
            )
        )

        assertNull(coordinator.activeRequest.value)
        assertNull(coordinator.progress.value)
        assertTrue(coordinator.request("conversation-2", "درخواست تازه") != null)
    }
    @Test
    fun targetedAutomaticRequestRetainsExactChatAndTriggerMetadata() {
        val coordinator = BaleSyncCoordinator()
        val request = coordinator.request(
            conversationId = null,
            originalUserText = "بررسی خودکار کانال صفا ۲۷",
            targetChatId = "a".repeat(64),
            targetChatTitle = "کانال صفا ۲۷",
            isAutomatic = true
        )

        assertNotNull(request)
        assertEquals("a".repeat(64), request?.targetChatId)
        assertEquals("کانال صفا ۲۷", request?.targetChatTitle)
        assertTrue(request?.isAutomatic == true)
    }

}
