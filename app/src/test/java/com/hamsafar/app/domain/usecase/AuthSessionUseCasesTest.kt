package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.repository.AuthSessionRepository
import com.hamsafar.app.domain.security.AuthSessionPolicy
import com.hamsafar.app.domain.security.ReauthenticationReason
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthSessionUseCasesTest {

    @Test
    fun validSessionRefreshesActivityTimestamp() = runBlocking {
        val repository = FakeAuthSessionRepository(
            verified = true,
            lastActive = 1_000L
        )
        val evaluate = EvaluateAuthSession(repository, AuthSessionPolicy(inactivityTimeoutMillis = 7_000L))
        val refresh = RecordValidSessionActivity(repository, evaluate)

        val decision = refresh(nowMillis = 2_000L)

        assertFalse(decision.requiresOtp)
        assertEquals(2_000L, repository.lastActive)
    }

    @Test
    fun expiredSessionDoesNotRefreshItsTimestamp() = runBlocking {
        val repository = FakeAuthSessionRepository(
            verified = true,
            lastActive = 1_000L
        )
        val evaluate = EvaluateAuthSession(repository, AuthSessionPolicy(inactivityTimeoutMillis = 7_000L))
        val refresh = RecordValidSessionActivity(repository, evaluate)

        val decision = refresh(nowMillis = 8_000L)

        assertTrue(decision.requiresOtp)
        assertEquals(ReauthenticationReason.INACTIVITY_TIMEOUT, decision.reason)
        assertEquals(1_000L, repository.lastActive)
    }

    private class FakeAuthSessionRepository(
        var verified: Boolean,
        var lastActive: Long?
    ) : AuthSessionRepository {
        override suspend fun hasCompletedOtpOnThisDevice() = verified
        override suspend fun lastActiveAtMillis() = lastActive
        override suspend fun updateLastActiveAt(millis: Long) { lastActive = millis }
        override suspend fun recordOtpVerifiedAt(serverVerifiedAtMillis: Long, localRecordedAtMillis: Long) {
            verified = true
            lastActive = localRecordedAtMillis
        }
        override suspend fun getOrCreateInstallationId() = "test-install"
        override suspend fun clearSession() {
            verified = false
            lastActive = null
        }
    }
}
