package com.hamsafar.app.domain.usecase

import com.hamsafar.app.domain.repository.AuthSessionRepository
import com.hamsafar.app.domain.security.AuthSessionDecision
import com.hamsafar.app.domain.security.AuthSessionPolicy

/** Evaluates the local inactivity policy. OTP verification itself is not performed here. */
class EvaluateAuthSession(
    private val repository: AuthSessionRepository,
    private val policy: AuthSessionPolicy = AuthSessionPolicy()
) {
    suspend operator fun invoke(nowMillis: Long = System.currentTimeMillis()): AuthSessionDecision {
        val hasVerifiedOtp = repository.hasCompletedOtpOnThisDevice()
        val lastActive = repository.lastActiveAtMillis()
        return policy.evaluate(
            hasCompletedOtpOnThisDevice = hasVerifiedOtp,
            lastActiveAtMillis = lastActive,
            nowMillis = nowMillis
        )
    }
}

/**
 * Must be called only after the backend/identity provider has verified the OTP successfully.
 * The verification timestamp must come from the server; the local activity timestamp is recorded separately.
 */
class RecordOtpVerification(private val repository: AuthSessionRepository) {
    suspend operator fun invoke(
        serverVerifiedAtMillis: Long,
        localRecordedAtMillis: Long = System.currentTimeMillis()
    ) {
        repository.recordOtpVerifiedAt(serverVerifiedAtMillis, localRecordedAtMillis)
    }
}

/** Refreshes activity only while the current session satisfies the seven-day policy. */
class RecordValidSessionActivity(
    private val repository: AuthSessionRepository,
    private val evaluateAuthSession: EvaluateAuthSession
) {
    suspend operator fun invoke(nowMillis: Long = System.currentTimeMillis()): AuthSessionDecision {
        val decision = evaluateAuthSession(nowMillis)
        if (!decision.requiresOtp) repository.updateLastActiveAt(nowMillis)
        return decision
    }
}
