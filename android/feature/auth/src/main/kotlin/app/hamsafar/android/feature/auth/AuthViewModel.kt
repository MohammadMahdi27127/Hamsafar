package app.hamsafar.android.feature.auth

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.NotifyAuthenticatedResult
import app.hamsafar.android.core.network.SessionManager
import app.hamsafar.android.core.security.SecureStorageException
import app.hamsafar.android.core.security.SecureTokenStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Base64

/**
 * Authentication ViewModel / controller.
 *
 * Manages the phone-login flow:
 * 1. User enters phone number → [requestOtp]
 * 2. User enters OTP code → [verifyOtp]
 * 3. On success, tokens are persisted via [SessionManager]/[SecureTokenStore]
 *    and [authState] transitions to [AuthState.Authenticated].
 *
 * No token value is ever exposed in state or logs.
 */
class AuthViewModel(
    private val authApiClient: AuthApiClient,
    private val tokenStore: SecureTokenStore,
    private val sessionManager: SessionManager,
    private val scope: CoroutineScope,
) {

    private val _authState = MutableStateFlow<AuthState>(AuthState.Idle)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private var pendingPhone: String = ""
    private var pendingCorrelationId: String = ""
    private var currentJob: Job? = null

    // ── Phone entry screen ────────────────────────────────────────────────

    fun requestOtp(
        rawPhone: String,
        installationId: String,
        appVersion: String? = null,
        osVersion: String? = null,
        deviceLabel: String? = null,
    ) {
        currentJob?.cancel()
        val national = PhoneNormalizer.normalizeToNational(rawPhone)
        if (!PhoneNormalizer.isValidIranianMobile(national)) {
            _authState.value = AuthState.PhoneError("شماره موبایل معتبر نیست.")
            return
        }
        _authState.value = AuthState.RequestingOtp
        currentJob = scope.launch {
            val result = authApiClient.requestOtp(
                phoneNumber = national,
                installationId = installationId,
                appVersion = appVersion,
                osVersion = osVersion,
                deviceLabel = deviceLabel,
            )
            when (result) {
                is AppResult.Failure -> {
                    val error = result.error
                    _authState.value = when (error.code) {
                        "OTP_TOO_SOON" -> AuthState.PhoneError("لطفاً چند لحظه صبر کنید.")
                        "SMS_PROVIDER_REJECTED" ->
                            AuthState.PhoneError("ارسال کد تأیید ناموفق بود. لطفاً دوباره تلاش کنید.")
                        "NETWORK_ERROR" -> AuthState.PhoneError("خطای شبکه. اتصال اینترنت را بررسی کنید.")
                        else -> AuthState.PhoneError(error.message.ifBlank { "خطا رخ داد." })
                    }
                }
                is AppResult.Success -> {
                    pendingPhone = national
                    pendingCorrelationId = result.value.correlationId
                    _authState.value = AuthState.OtpSent(
                        maskedPhone = PhoneNormalizer.maskForDisplay(national),
                        correlationId = result.value.correlationId,
                        resendAfter = result.value.resendAfter,
                        expiresAt = result.value.expiresAt,
                        deliveryUnknown = result.value.deliveryUnknown,
                    )
                }
            }
        }
    }

    // ── OTP verification screen ───────────────────────────────────────────

    fun verifyOtp(
        otpCode: String,
        installationId: String,
        appVersion: String? = null,
        osVersion: String? = null,
        deviceLabel: String? = null,
    ) {
        if (pendingCorrelationId.isBlank() || pendingPhone.isBlank()) {
            _authState.value = AuthState.OtpError("جلسه احراز هویت منقضی شده. دوباره شروع کنید.")
            return
        }
        currentJob?.cancel()
        _authState.value = AuthState.VerifyingOtp
        currentJob = scope.launch {
            val result = authApiClient.verifyOtp(
                correlationId = pendingCorrelationId,
                otpCode = otpCode,
                phoneNumber = pendingPhone,
                installationId = installationId,
                appVersion = appVersion,
                osVersion = osVersion,
                deviceLabel = deviceLabel,
            )
            when (result) {
                is AppResult.Failure -> {
                    val error = result.error
                    _authState.value = when (error.code) {
                        "OTP_INVALID" -> AuthState.OtpError("کد وارد شده اشتباه است.")
                        "UNAUTHENTICATED" -> AuthState.OtpError("کد منقضی شده یا تعداد تلاش‌ها پر شده. دوباره درخواست کنید.")
                        "NETWORK_ERROR" -> AuthState.OtpError("خطای شبکه. اتصال اینترنت را بررسی کنید.")
                        else -> AuthState.OtpError(error.message.ifBlank { "احراز هویت ناموفق بود." })
                    }
                }
                is AppResult.Success -> persistSessionAndTransition(result.value)
            }
        }
    }

    private suspend fun persistSessionAndTransition(response: OtpVerifyResponse) {
        // Persist the pair atomically: a single commit prevents a half-written
        // session from ever being treated as authenticated. Any cancellation is
        // rethrown immediately, and secure-storage failures NEVER invoke
        // clearAll() so existing encrypted credentials are preserved.
        try {
            tokenStore.storeTokenPair(response.accessToken, response.refreshToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecureStorageException) {
            _authState.value = AuthState.OtpError(
                "ذخیره‌سازی امن نشست ناموفق بود (${e.reason.code}). هیچ داده‌ای حذف نشد؛ دوباره تلاش کنید."
            )
            return
        } catch (_: Exception) {
            _authState.value = AuthState.OtpError(
                "ذخیره‌سازی امن نشست ناموفق بود. هیچ داده‌ای حذف نشد؛ دوباره تلاش کنید."
            )
            return
        }

        // Read back the persisted pair to verify decryption & durability before
        // publishing authenticated state anywhere in the app.
        val persistedAccess = try {
            tokenStore.loadAccessToken()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecureStorageException) {
            _authState.value = AuthState.OtpError(
                "بررسی ذخیره‌سازی امن نشست ناموفق بود (${e.reason.code}). هیچ داده‌ای حذف نشد."
            )
            return
        } catch (_: Exception) {
            _authState.value = AuthState.OtpError(
                "بررسی ذخیره‌سازی امن نشست ناموفق بود. هیچ داده‌ای حذف نشد."
            )
            return
        }
        val persistedRefresh = try {
            tokenStore.loadRefreshToken()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecureStorageException) {
            _authState.value = AuthState.OtpError(
                "بررسی ذخیره‌سازی امن نشست ناموفق بود (${e.reason.code}). هیچ داده‌ای حذف نشد."
            )
            return
        } catch (_: Exception) {
            _authState.value = AuthState.OtpError(
                "بررسی ذخیره‌سازی امن نشست ناموفق بود. هیچ داده‌ای حذف نشد."
            )
            return
        }
        if (persistedAccess != response.accessToken || persistedRefresh != response.refreshToken) {
            _authState.value = AuthState.OtpError(
                "تأیید ذخیره‌سازی امن توکن ناموفق بود. هیچ داده‌ای حذف نشد؛ دوباره تلاش کنید."
            )
            return
        }

        // SessionManager publishes AUTHENTICATED only when the stored pair is
        // readable and complete; a storage failure preserves existing data and
        // never triggers automatic deletion or premature scope switching.
        when (val notify = sessionManager.notifyAuthenticatedResult(serverDeviceId = response.deviceId)) {
            NotifyAuthenticatedResult.Published -> {
                val userId = response.userId.ifBlank {
                    userIdFromAccessToken(response.accessToken)
                }
                if (!userId.isNullOrBlank()) {
                    sessionManager.updateAccountScope("account:$userId")
                }
                pendingPhone = ""
                pendingCorrelationId = ""
                _authState.value = AuthState.Authenticated
            }
            is NotifyAuthenticatedResult.StorageFailure -> {
                _authState.value = AuthState.OtpError(
                    "بررسی حافظه امن نشست ناموفق بود (${notify.stage}). هیچ داده‌ای حذف نشد."
                )
            }
            NotifyAuthenticatedResult.CredentialsAbsent -> {
                sessionManager.updateAccountScope(null)
                _authState.value = AuthState.OtpError("احراز هویت تکمیل نشد. دوباره تلاش کنید.")
            }
        }
    }

    fun resendOtp(
        installationId: String,
        appVersion: String? = null,
        osVersion: String? = null,
        deviceLabel: String? = null,
    ) {
        val phone = pendingPhone.ifBlank { return }
        requestOtp(phone, installationId, appVersion, osVersion, deviceLabel)
    }

    fun resetToPhoneEntry() {
        currentJob?.cancel()
        pendingPhone = ""
        pendingCorrelationId = ""
        _authState.value = AuthState.Idle
    }

    fun clearError() {
        val current = _authState.value
        if (current is AuthState.PhoneError || current is AuthState.OtpError) {
            _authState.value = if (pendingCorrelationId.isNotBlank()) {
                AuthState.OtpSent(
                    maskedPhone = PhoneNormalizer.maskForDisplay(pendingPhone),
                    correlationId = pendingCorrelationId,
                    resendAfter = "",
                    expiresAt = "",
                )
            } else {
                AuthState.Idle
            }
        }
    }

    private fun userIdFromAccessToken(token: String): String? {
        return try {
            val parts = token.split('.')
            if (parts.size != 3 || parts[0] != "hsa1") return null
            val payload = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            JSONObject(payload).optString("uid").takeIf { it.isNotBlank() && it != "null" }
        } catch (_: Exception) {
            null
        }
    }
}

sealed interface AuthState {
    data object Idle : AuthState
    data object RequestingOtp : AuthState
    data class OtpSent(
        val maskedPhone: String,
        val correlationId: String,
        val resendAfter: String,
        val expiresAt: String,
        // True when the backend could not confirm delivery (ambiguous
        // provider outcome).  The UI shows a neutral, retry-safe hint instead
        // of a failure message, and the user may still enter a code.
        val deliveryUnknown: Boolean = false,
    ) : AuthState
    data object VerifyingOtp : AuthState
    data object Authenticated : AuthState
    data class PhoneError(val message: String) : AuthState
    data class OtpError(val message: String) : AuthState
}
