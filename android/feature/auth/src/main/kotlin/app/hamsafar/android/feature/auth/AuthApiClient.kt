package app.hamsafar.android.feature.auth

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.HamsafarApiTransport
import org.json.JSONObject

/**
 * Public (unauthenticated) authentication API client.
 *
 * Uses the **base** transport directly (not the authenticated transport),
 * because OTP request/verify endpoints are explicitly public: they must be
 * callable without an existing access token.
 *
 * No token or credential is ever logged here.
 */
class AuthApiClient(private val baseTransport: HamsafarApiTransport) {

    /**
     * Request an OTP SMS.
     *
     * Returns the correlation_id reference on success, or an [AppResult.Failure]
     * with a typed error.
     */
    suspend fun requestOtp(
        phoneNumber: String,
        installationId: String,
        platform: String = "android",
        appVersion: String? = null,
        osVersion: String? = null,
        deviceLabel: String? = null,
    ): AppResult<OtpRequestResponse> {
        val body = JSONObject().apply {
            put("phone_number", phoneNumber)
            put("installation_id", installationId)
            put("platform", platform)
            if (!appVersion.isNullOrBlank()) put("app_version", appVersion)
            if (!osVersion.isNullOrBlank()) put("os_version", osVersion)
            if (!deviceLabel.isNullOrBlank()) put("device_label", deviceLabel)
        }.toString()

        val result = baseTransport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/auth/otp/request",
                headers = JSON_HEADERS,
                bodyJson = body,
            )
        )
        return when (result) {
            is AppResult.Failure -> result
            is AppResult.Success -> parseOtpRequestResponse(result.value)
        }
    }

    /**
     * Verify an OTP code.
     *
     * On success, returns the authenticated session tokens.
     */
    suspend fun verifyOtp(
        correlationId: String,
        otpCode: String,
        phoneNumber: String,
        installationId: String,
        platform: String = "android",
        appVersion: String? = null,
        osVersion: String? = null,
        deviceLabel: String? = null,
    ): AppResult<OtpVerifyResponse> {
        val body = JSONObject().apply {
            put("correlation_id", correlationId)
            put("otp_code", otpCode)
            put("phone_number", phoneNumber)
            put("installation_id", installationId)
            put("platform", platform)
            if (!appVersion.isNullOrBlank()) put("app_version", appVersion)
            if (!osVersion.isNullOrBlank()) put("os_version", osVersion)
            if (!deviceLabel.isNullOrBlank()) put("device_label", deviceLabel)
        }.toString()

        val result = baseTransport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/auth/otp/verify",
                headers = JSON_HEADERS,
                bodyJson = body,
            )
        )
        return when (result) {
            is AppResult.Failure -> result
            is AppResult.Success -> parseOtpVerifyResponse(result.value)
        }
    }

    private fun parseOtpRequestResponse(response: ApiResponse): AppResult<OtpRequestResponse> {
        if (response.statusCode == 429) {
            val json = safeJson(response.bodyJson)
            val error = json?.optJSONObject("error")
            val resendAfter = error?.optString("resend_after")
            return AppResult.Failure(
                AppError(
                    code = "OTP_TOO_SOON",
                    message = "لطفاً چند لحظه صبر کنید.",
                    retryable = true,
                )
            )
        }
        if (response.statusCode !in 200..299) {
            return AppResult.Failure(parseErrorEnvelope(response))
        }
        val json = safeJson(response.bodyJson)
            ?: return AppResult.Failure(AppError("MALFORMED_RESPONSE", "پاسخ نامعتبر", false))
        val correlationId = json.optString("correlation_id")
        val resendAfter = json.optString("resend_after")
        val expiresAt = json.optString("expires_at")
        // "delivered" — provider confirmed dispatch; "unknown" — ambiguous
        // outcome (timeout/5xx/malformed).  Absent → assume delivered for
        // backward compatibility with older backends.
        val deliveryStatus = json.optString("delivery_status")
            .takeIf { it == "delivered" || it == "unknown" }
            ?: "delivered"
        if (correlationId.isBlank()) {
            return AppResult.Failure(AppError("MALFORMED_RESPONSE", "پاسخ نامعتبر", false))
        }
        return AppResult.Success(
            OtpRequestResponse(correlationId, resendAfter, expiresAt, deliveryStatus)
        )
    }

    private fun parseOtpVerifyResponse(response: ApiResponse): AppResult<OtpVerifyResponse> {
        if (response.statusCode == 401) {
            val json = safeJson(response.bodyJson)
            val error = json?.optJSONObject("error")
            val code = error?.optString("code") ?: "UNAUTHENTICATED"
            val attemptsRemaining = error?.optInt("attempts_remaining", -1) ?: -1
            return AppResult.Failure(
                AppError(
                    code = code,
                    message = if (attemptsRemaining > 0) "کد وارد شده اشتباه است." else "احراز هویت ناموفق بود.",
                    retryable = code == "OTP_INVALID",
                )
            )
        }
        if (response.statusCode !in 200..299) {
            return AppResult.Failure(parseErrorEnvelope(response))
        }
        val json = safeJson(response.bodyJson)
            ?: return AppResult.Failure(AppError("MALFORMED_RESPONSE", "پاسخ نامعتبر", false))
        val accessToken = json.optString("access_token")
        val refreshToken = json.optString("refresh_token")
        val userId = json.optString("user_id")
        val deviceId = json.optString("device_id")
        val sessionId = json.optString("session_id")
        if (accessToken.isBlank() || refreshToken.isBlank()) {
            return AppResult.Failure(AppError("MALFORMED_RESPONSE", "توکن معتبر دریافت نشد", false))
        }
        return AppResult.Success(
            OtpVerifyResponse(
                accessToken = accessToken,
                refreshToken = refreshToken,
                userId = userId,
                deviceId = deviceId.takeIf { it.isNotBlank() && it != "null" },
                sessionId = sessionId,
            )
        )
    }

    private fun parseErrorEnvelope(response: ApiResponse): AppError {
        val json = safeJson(response.bodyJson)
        val error = json?.optJSONObject("error")
        val code = error?.optString("code")?.takeIf { it.isNotBlank() }
            ?: httpCodeToErrorCode(response.statusCode)
        val message = error?.optString("message")?.takeIf { it.isNotBlank() }
            ?: "درخواست ناموفق بود (${response.statusCode})."
        val retryable = error?.optBoolean("retryable", false) ?: false
        return AppError(code = code, message = message, retryable = retryable)
    }

    private fun safeJson(body: String?): JSONObject? =
        if (body.isNullOrBlank()) null
        else try { JSONObject(body) } catch (_: Exception) { null }

    private fun httpCodeToErrorCode(status: Int): String = when (status) {
        401 -> "UNAUTHENTICATED"
        403 -> "FORBIDDEN"
        404 -> "NOT_FOUND"
        429 -> "RATE_LIMITED"
        in 500..599 -> "SERVER_ERROR"
        else -> "REQUEST_FAILED"
    }

    companion object {
        private val JSON_HEADERS = mapOf("Content-Type" to "application/json")
    }
}

data class OtpRequestResponse(
    val correlationId: String,
    val resendAfter: String,
    val expiresAt: String,
    val deliveryStatus: String = "delivered",
) {
    val deliveryUnknown: Boolean get() = deliveryStatus == "unknown"
}

data class OtpVerifyResponse(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val deviceId: String?,
    val sessionId: String,
)
