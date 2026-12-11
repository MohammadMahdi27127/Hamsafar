// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/** Shared result type. Domain/data layers return this instead of throwing across boundaries. */
sealed interface AppResult<out T> {
    data class Success<T>(val value: T) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>
}

/**
 * Safe, loggable error shape mirroring the backend error envelope codes
 * (code/message/retryable). Endpoint-specific codes are NOT invented here;
 * they arrive with contract phase C-02. Never put secrets/PII in [message].
 */
data class AppError(val code: String, val message: String, val retryable: Boolean = false)
