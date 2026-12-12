package app.hamsafar.android.core.security

/**
 * Token-vault boundary. Implementations must use Android Keystore-backed
 * storage (Appendix D) — never DataStore, plain files, logs, or hardcoded
 * values. No implementation in Foundation; token strategy itself is
 * unresolved (B-12), so callers must not assume a token format.
 */
interface SecureTokenStore {
    suspend fun loadAccessToken(): String?
    suspend fun storeAccessToken(token: String)
    suspend fun loadRefreshToken(): String?
    suspend fun storeRefreshToken(token: String)
    suspend fun clearAll()
}
