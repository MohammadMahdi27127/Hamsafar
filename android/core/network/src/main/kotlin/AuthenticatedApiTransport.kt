package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult

/**
 * Attaches the Bearer access token to outgoing API requests and performs
 * the documented 401 flow (single-flight refresh, retry once). Requests are
 * never sent without an authenticated session; no token is ever logged or
 * placed in a URL/query string.
 *
 * Before sending an authenticated request this transport awaits session
 * readiness through [SessionTokenProvider.awaitSession]. If initialization
 * is in flight the request waits for the shared bootstrap rather than
 * starting another one; if initialization fails the request returns a typed
 * error instead of a premature UNAUTHENTICATED.
 */
class AuthenticatedApiTransport(
    private val delegate: HamsafarApiTransport,
    private val tokenProvider: SessionTokenProvider,
) : HamsafarApiTransport {

    override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
        var accessToken = tokenProvider.currentAccessToken()?.takeIf { it.isNotBlank() }
        if (accessToken == null) {
            ChatDiagnostics.d("auth transport: no access token, awaiting session readiness")
            val sessionResult = tokenProvider.awaitSession()
            accessToken = tokenProvider.currentAccessToken()?.takeIf { it.isNotBlank() }
            if (accessToken == null) {
                val error = sessionError(sessionResult)
                ChatDiagnostics.w("auth transport: blocked request path=${request.path} code=${error.code} retryable=${error.retryable}")
                return AppResult.Failure(error)
            }
            ChatDiagnostics.d("auth transport: session ready after initialization")
        }

        ChatDiagnostics.d("auth transport: dispatching authenticated request path=${request.path}")
        val first = delegate.execute(request.withAuthorization(accessToken))
        if (first is AppResult.Success && first.value.statusCode == 401) {
            ChatDiagnostics.w("auth transport: received 401 path=${request.path}, attempting single refresh")
            val refreshed = refreshOnce(accessToken)
            if (refreshed.isNullOrBlank()) {
                ChatDiagnostics.w("auth transport: refresh failed after 401 path=${request.path}")
                return first
            }
            ChatDiagnostics.d("auth transport: retrying once after refresh path=${request.path}")
            return delegate.execute(request.withAuthorization(refreshed))
        }
        return first
    }

    private suspend fun refreshOnce(failedAccessToken: String): String? {
        val refreshed = tokenProvider.refreshAccessToken(failedAccessToken)
        if (!refreshed) return null
        return tokenProvider.currentAccessToken()?.takeIf { it.isNotBlank() }
    }

    private fun ApiRequest.withAuthorization(token: String): ApiRequest =
        copy(headers = headers + (AUTHORIZATION_HEADER to "Bearer $token"))

    private fun sessionError(result: SessionResult): AppError = when (result) {
        SessionResult.Success -> AppError(
            code = "UNAUTHENTICATED",
            message = "No authenticated session; request was not sent.",
            retryable = false,
        )
        SessionResult.NoCredentials -> AppError(
            code = "UNAUTHENTICATED",
            message = "No authenticated session is available. Sign in is required.",
            retryable = false,
        )
        SessionResult.DevelopmentAuthenticationDisabled -> AppError(
            code = "UNAUTHENTICATED",
            message = "Authentication is required. Development bootstrap is disabled in this environment.",
            retryable = false,
        )
        is SessionResult.NetworkFailure -> AppError(
            code = "NETWORK_ERROR",
            message = "Network failure during session initialization.",
            retryable = result.retryable,
        )
        is SessionResult.BackendFailure -> when {
            result.statusCode == 429 -> AppError(
                code = "RATE_LIMITED",
                message = "Too many session refresh attempts. Please retry shortly.",
                retryable = true,
            )
            result.statusCode >= 500 -> AppError(
                code = "SERVER_ERROR",
                message = "Backend temporarily unavailable during session refresh.",
                retryable = true,
            )
            else -> AppError(
                code = "UNAUTHENTICATED",
                message = "Session initialization was rejected by the backend.",
                retryable = false,
            )
        }
        is SessionResult.StorageFailure -> AppError(
            code = "STORAGE_ERROR",
            message = "Secure token storage failed (${result.stage}).",
            retryable = false,
        )
        is SessionResult.MalformedResponse -> AppError(
            code = "SERVER_ERROR",
            message = "Session initialization returned an invalid response.",
            retryable = true,
        )
        SessionResult.InvalidRefreshToken -> AppError(
            code = "UNAUTHENTICATED",
            message = "Stored session is no longer valid. Authentication is required.",
            retryable = false,
        )
        SessionResult.Cancelled -> AppError(
            code = "CANCELLED",
            message = "Session initialization was cancelled.",
            retryable = true,
        )
        is SessionResult.UnexpectedFailure -> AppError(
            code = "STORAGE_ERROR",
            message = "Session initialization failed (${result.stage}).",
            retryable = false,
        )
    }

    private companion object {
        const val AUTHORIZATION_HEADER = "Authorization"
    }
}
