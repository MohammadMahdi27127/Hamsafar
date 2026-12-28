package app.hamsafar.android.core.security

/**
 * Safe, non-sensitive reason codes for [SecureStorageException].
 * Never contains tokens, ciphertext, IVs, or key material.
 */
enum class SecureStorageErrorReason(val code: String) {
    CORRUPT_DATA("corrupt_data"),
    KEYSTORE_KEY_INVALIDATED("keystore_key_invalidated"),
    KEYSTORE_ERROR("keystore_error"),
    DECRYPT_FAILED("decrypt_failed"),
    WRITE_FAILED("write_failed"),
    CLEAR_FAILED("clear_failed"),
    READ_FAILED("read_failed"),
}

/**
 * Raised when the secure token store encounters a real persistence or
 * cryptographic failure (distinct from "no token stored yet", which
 * returns null).
 */
class SecureStorageException(
    val reason: SecureStorageErrorReason,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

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

    /**
     * Persist both tokens together. Implementations backed by transactional
     * storage (such as [KeystoreSecureTokenStore]) override this so either
     * both values commit or neither does, preventing partial token pairs.
     */
    suspend fun storeTokenPair(accessToken: String, refreshToken: String) {
        storeAccessToken(accessToken)
        storeRefreshToken(refreshToken)
    }

    suspend fun clearAll()
}
