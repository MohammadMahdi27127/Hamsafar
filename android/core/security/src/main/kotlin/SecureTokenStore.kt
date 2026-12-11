// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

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
