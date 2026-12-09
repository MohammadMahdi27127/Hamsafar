package com.hamsafar.app.domain.security

enum class ReauthenticationReason {
    FIRST_LOGIN_ON_DEVICE,
    INACTIVITY_TIMEOUT,
    CLOCK_CHANGED_OR_INVALID_SESSION,
    VALID_SESSION
}

data class AuthSessionDecision(
    val requiresOtp: Boolean,
    val reason: ReauthenticationReason
)

/**
 * Policy only. OTP verification and server-issued credentials are deliberately deferred
 * to the final authentication milestone.
 */
class AuthSessionPolicy(
    private val inactivityTimeoutMillis: Long = DEFAULT_INACTIVITY_TIMEOUT_MILLIS
) {
    init {
        require(inactivityTimeoutMillis > 0)
    }

    fun evaluate(
        hasCompletedOtpOnThisDevice: Boolean,
        lastActiveAtMillis: Long?,
        nowMillis: Long
    ): AuthSessionDecision {
        if (!hasCompletedOtpOnThisDevice) {
            return AuthSessionDecision(true, ReauthenticationReason.FIRST_LOGIN_ON_DEVICE)
        }
        if (lastActiveAtMillis == null || nowMillis < lastActiveAtMillis) {
            return AuthSessionDecision(true, ReauthenticationReason.CLOCK_CHANGED_OR_INVALID_SESSION)
        }
        if (nowMillis - lastActiveAtMillis >= inactivityTimeoutMillis) {
            return AuthSessionDecision(true, ReauthenticationReason.INACTIVITY_TIMEOUT)
        }
        return AuthSessionDecision(false, ReauthenticationReason.VALID_SESSION)
    }

    companion object {
        const val DEFAULT_INACTIVITY_TIMEOUT_MILLIS = 7L * 24 * 60 * 60 * 1000
    }
}
