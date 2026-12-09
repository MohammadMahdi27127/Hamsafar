package com.hamsafar.app.domain.plugins

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSessionPolicyTest {
    private val now = 1_800_000_000_000L

    @Test
    fun sessionIsValidBeforeSevenDays() {
        assertFalse(PluginSessionPolicy.isExpired(now - PluginSessionPolicy.IDLE_TIMEOUT_MILLIS + 1L, now))
    }

    @Test
    fun sessionExpiresAtSevenDays() {
        assertTrue(PluginSessionPolicy.isExpired(now - PluginSessionPolicy.IDLE_TIMEOUT_MILLIS, now))
    }

    @Test
    fun clockRollbackExpiresSession() {
        assertTrue(PluginSessionPolicy.isExpired(now + 1L, now))
    }

    @Test
    fun invalidTimestampExpiresSession() {
        assertTrue(PluginSessionPolicy.isExpired(0L, now))
    }
}
