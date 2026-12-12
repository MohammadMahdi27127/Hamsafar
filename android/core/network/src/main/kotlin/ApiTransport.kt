package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppResult

/**
 * Transport boundary: network is separated from domain logic (Appendix D).
 * Implementations (Retrofit/OkHttp) are deferred until library versions are
 * finalised; nothing connects anywhere in Foundation. Paths are relative to
 * the configured base URL and must stay under /api/v1 (Architecture §10).
 */
interface HamsafarApiTransport {
    suspend fun execute(request: ApiRequest): AppResult<ApiResponse>
}

data class ApiRequest(
    val method: String,
    val path: String,
    val headers: Map<String, String> = emptyMap(),
    val bodyJson: String? = null,
)

data class ApiResponse(
    val statusCode: Int,
    val bodyJson: String? = null,
)
