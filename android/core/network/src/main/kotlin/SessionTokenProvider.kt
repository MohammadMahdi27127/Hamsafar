package app.hamsafar.android.core.network

/**
 * Token boundary consumed by [AuthenticatedApiTransport] so features stay
 * unaware of authentication mechanics. Implemented by [SessionManager].
 */
interface SessionTokenProvider {
    suspend fun currentAccessToken(): String?

    /** Single-flight refresh; returns true only if a fresh access token exists. */
    suspend fun refreshAccessToken(): Boolean

    /** Refresh after an unauthorized response using the access token that failed. */
    suspend fun refreshAccessToken(failedAccessToken: String?): Boolean = refreshAccessToken()

    /**
     * Awaits session initialization, performing bootstrap/restore when necessary.
     * Never blocks the Android main thread. Returns a typed result.
     */
    suspend fun awaitSession(): SessionResult
}
