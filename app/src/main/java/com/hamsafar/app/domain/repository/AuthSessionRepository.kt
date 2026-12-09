package com.hamsafar.app.domain.repository

/**
 * Stores only device-local session metadata.
 *
 * recordOtpVerifiedAt must only be called after a trusted authentication service has
 * successfully verified the OTP. A client-side check is never proof of phone ownership.
 */
interface AuthSessionRepository {
    suspend fun hasCompletedOtpOnThisDevice(): Boolean
    suspend fun lastActiveAtMillis(): Long?
    suspend fun updateLastActiveAt(millis: Long)
    suspend fun recordOtpVerifiedAt(serverVerifiedAtMillis: Long, localRecordedAtMillis: Long)
    suspend fun getOrCreateInstallationId(): String
    suspend fun clearSession()
}
