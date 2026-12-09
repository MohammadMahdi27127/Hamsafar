package com.hamsafar.app.domain.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthSessionPolicyTest {
    private val policy = AuthSessionPolicy()
    private val day = 24L * 60 * 60 * 1000

    @Test
    fun firstUseOnDeviceRequiresOtp() {
        val result = policy.evaluate(false, null, 1000L)
        assertTrue(result.requiresOtp)
        assertEquals(ReauthenticationReason.FIRST_LOGIN_ON_DEVICE, result.reason)
    }

    @Test
    fun activeWithinSevenDaysDoesNotRequireOtp() {
        val result = policy.evaluate(true, 10 * day, 16 * day - 1)
        assertFalse(result.requiresOtp)
        assertEquals(ReauthenticationReason.VALID_SESSION, result.reason)
    }

    @Test
    fun inactivityOfSevenDaysRequiresOtp() {
        val result = policy.evaluate(true, 10 * day, 17 * day)
        assertTrue(result.requiresOtp)
        assertEquals(ReauthenticationReason.INACTIVITY_TIMEOUT, result.reason)
    }

    @Test
    fun missingActivityTimestampRequiresOtp() {
        val result = policy.evaluate(true, null, 20 * day)
        assertTrue(result.requiresOtp)
        assertEquals(ReauthenticationReason.CLOCK_CHANGED_OR_INVALID_SESSION, result.reason)
    }

    @Test
    fun clockRollbackRequiresOtp() {
        val result = policy.evaluate(true, 20 * day, 19 * day)
        assertTrue(result.requiresOtp)
        assertEquals(ReauthenticationReason.CLOCK_CHANGED_OR_INVALID_SESSION, result.reason)
    }
}
