package com.hamsafar.app.domain.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class BaleSyncIdentityTest {
    @Test
    fun stableChatIdUsesProviderIdentityNotDisplayTitle() {
        val source = "provider:stable-peer-12345"
        assertEquals(BaleSyncIdentity.chatId(source), BaleSyncIdentity.chatId(source))
        assertEquals(64, BaleSyncIdentity.chatId(source).length)
        assertNotEquals(BaleSyncIdentity.chatId(source), BaleSyncIdentity.chatId("provider:stable-peer-54321"))
    }

    @Test
    fun baleChatUidRouteProducesAStableProviderIdentity() {
        val first = "provider:uid:1568465950"
        val second = "provider:uid:1710946203"
        assertTrue(BaleSyncIdentity.isStableSourceKey(first))
        assertTrue(BaleSyncIdentity.isStableSourceKey(second))
        assertNotEquals(BaleSyncIdentity.chatId(first), BaleSyncIdentity.chatId(second))
    }

    @Test
    fun displayTitleAloneIsNeverAcceptedAsStableIdentity() {
        assertFalse(BaleSyncIdentity.isStableSourceKey("گروه خانواده"))
        assertTrue(BaleSyncIdentity.isStableSourceKey("provider:stable-peer-12345"))
        assertTrue(BaleSyncIdentity.isStableSourceKey("route:/chat/12345"))
    }

    @Test
    fun onlyAuthorizedSameOriginRoutesCanBecomeWebViewUrls() {
        assertEquals(
            "https://web.bale.ai/chat?uid=1568465950",
            BaleSyncIdentity.webUrl("provider:uid:1568465950")
        )
        assertEquals(
            "https://web.bale.ai/chat/peer-123?tab=messages",
            BaleSyncIdentity.webUrl("route:/chat/peer-123?tab=messages")
        )
        assertNull(BaleSyncIdentity.webUrl("route://attacker.example/chat"))
        assertNull(BaleSyncIdentity.webUrl("provider:peer-id-without-a-route"))
    }
}
