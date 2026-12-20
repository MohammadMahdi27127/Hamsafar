package app.hamsafar.android.core.security

/**
 * Token-vault boundary. Production uses Android Keystore-backed storage
 * ([KeystoreSecureTokenStore]) — never DataStore, plain files, logs, or
 * hardcoded values. Tokens are treated as opaque strings; the final token
 * policy remains a backend security decision (B-12).
 */
interface SecureTokenStore {
    suspend fun loadAccessToken(): String?
    suspend fun storeAccessToken(token: String)
    suspend fun loadRefreshToken(): String?
    suspend fun storeRefreshToken(token: String)
    suspend fun clearAll()
}
