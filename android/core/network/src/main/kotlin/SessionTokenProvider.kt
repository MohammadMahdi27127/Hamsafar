package app.hamsafar.android.core.network

/**
 * Token boundary consumed by [AuthenticatedApiTransport] so features stay
 * unaware of authentication mechanics. Implemented by [SessionManager].
 */
interface SessionTokenProvider {
    suspend fun currentAccessToken(): String?

    /** Single-flight refresh; returns true only if a fresh access token exists. */
    suspend fun refreshAccessToken(): Boolean
}
