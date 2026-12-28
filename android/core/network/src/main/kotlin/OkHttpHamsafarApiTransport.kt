package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ChatDiagnostics
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * OkHttp-backed [HamsafarApiTransport] (approved B-08 decision; no
 * Retrofit). Environment-specific base URLs are constructor-injected
 * by the composition root in :app — never hardcoded here and never
 * carrying credentials. Paths stay relative and under /api/v1.
 *
 * Transport-level failures (DNS/IO/timeout) fail as a retryable
 * NETWORK_ERROR AppError; HTTP error statuses are returned as
 * ApiResponse so feature repositories keep interpreting the backend
 * error envelope (code/message/retryable) in one place.
 */
class OkHttpHamsafarApiTransport(
    private val baseUrl: String,
    private val client: OkHttpClient = defaultClient(),
) : HamsafarApiTransport {

    private val normalizedBaseUrl: String = baseUrl.trimEnd('/')

    override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
        val httpRequest = buildRequest(request)
        ChatDiagnostics.d(
            "http request: method=${request.method} url=${httpRequest.url}"
        )
        return try {
            withContext(Dispatchers.IO) {
                client.newCall(httpRequest).execute().use { response ->
                    ChatDiagnostics.d(
                        "http response: status=${response.code} url=${httpRequest.url}"
                    )
                    AppResult.Success(
                        ApiResponse(
                            statusCode = response.code,
                            bodyJson = response.body?.string(),
                        )
                    )
                }
            }
        } catch (e: IOException) {
            val detail = when (e) {
                is SocketTimeoutException -> "timeout"
                is UnknownHostException -> "dns_failure"
                is ConnectException -> "connect_failure"
                else -> "io_failure"
            }
            ChatDiagnostics.w(
                "http IOException: method=${request.method} url=${httpRequest.url} detail=$detail"
            )
            AppResult.Failure(
                AppError(
                    code = "NETWORK_ERROR",
                    message = when (detail) {
                        "timeout" -> "زمان پاسخ‌گویی سرور به پایان رسید."
                        "dns_failure", "connect_failure" -> "اتصال به سرور برقرار نشد."
                        else -> e.message ?: "network request failed"
                    },
                    retryable = true,
                )
            )
        }
    }

    private fun buildRequest(request: ApiRequest): Request {
        val builder = Request.Builder()
            .url(normalizedBaseUrl + request.path)
        for ((name, value) in request.headers) {
            builder.header(name, value)
        }
        val method = request.method.uppercase()
        val body = request.bodyJson
            ?.toRequestBody("application/json".toMediaType())
        // OkHttp requires a body for POST/PUT/PATCH; empty JSON object
        // body preserves the backend's "empty object" semantics.
        val effectiveBody = body ?: if (method in BODY_METHODS) {
            "{}".toRequestBody("application/json".toMediaType())
        } else {
            null
        }
        builder.method(method, effectiveBody)
        return builder.build()
    }

    private companion object {
        val BODY_METHODS = setOf("POST", "PUT", "PATCH")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
