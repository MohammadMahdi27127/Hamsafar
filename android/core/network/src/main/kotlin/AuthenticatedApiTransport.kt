package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult

/**
 * Attaches the Bearer access token to outgoing API requests and performs
 * the documented 401 flow (single-flight refresh, retry once). Requests are
 * never sent without an authenticated session; no token is ever logged or
 * placed in a URL/query string.
 */
class AuthenticatedApiTransport(
    private val delegate: HamsafarApiTransport,
    private val tokenProvider: SessionTokenProvider,
) : HamsafarApiTransport {

    override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
        val accessToken = tokenProvider.currentAccessToken()
            ?: return AppResult.Failure(
                AppError(
                    code = "UNAUTHENTICATED",
                    message = "No authenticated session; request was not sent.",
                    retryable = false,
                ),
            )
        val first = delegate.execute(request.withAuthorization(accessToken))
        if (first is AppResult.Success && first.value.statusCode == 401) {
            if (!tokenProvider.refreshAccessToken()) return first
            val refreshed = tokenProvider.currentAccessToken() ?: return first
            return delegate.execute(request.withAuthorization(refreshed))
        }
        return first
    }

    private fun ApiRequest.withAuthorization(token: String): ApiRequest =
        copy(headers = headers + (AUTHORIZATION_HEADER to "Bearer $token"))

    private companion object {
        const val AUTHORIZATION_HEADER = "Authorization"
    }
}
