package app.hamsafar.android.google

import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.feature.calendar.CalendarConnection
import app.hamsafar.android.feature.calendar.CalendarConnectionStatus
import app.hamsafar.android.feature.calendar.CalendarRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class GoogleFlowPhase {
    IDLE,
    EMAIL_READY,
    AUTHORIZATION_IN_PROGRESS,
    VERIFYING_BACKEND,
    CONNECTED,
    CANCELLED,
    ACCOUNT_MISMATCH,
    DISCONNECT_COMPLETED,
    ERROR,
}

data class GoogleAccountsUiState(
    val emailInput: String = "",
    val emailError: String? = null,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val actionInFlight: Boolean = false,
    val phase: GoogleFlowPhase = GoogleFlowPhase.IDLE,
    val activeProvider: GoogleIntegrationProvider? = null,
    val pendingAuthUrl: String? = null,
    val calendarConnections: List<CalendarConnection> = emptyList(),
    val gmailConnections: List<GmailConnection> = emptyList(),
    val calendarError: String? = null,
    val gmailError: String? = null,
    val bannerMessage: String? = null,
    val mismatchProvider: GoogleIntegrationProvider? = null,
    val mismatchVerifiedEmail: String? = null,
    val mismatchExpectedEmail: String? = null,
    val lastHandledCallbackId: String? = null,
    val hasLoadedOnce: Boolean = false,
) {
    val calendarConnection: CalendarConnection?
        get() = calendarConnections.firstOrNull { it.status == CalendarConnectionStatus.CONNECTED }
            ?: calendarConnections.firstOrNull()

    val gmailConnection: GmailConnection?
        get() = gmailConnections.firstOrNull { it.status == GmailConnectionStatus.CONNECTED }
            ?: gmailConnections.firstOrNull()

    val verifiedGoogleEmail: String?
        get() = gmailConnection?.accountEmail ?: calendarConnection?.accountEmail

    val anyConnected: Boolean
        get() = calendarConnection?.status == CalendarConnectionStatus.CONNECTED ||
            gmailConnection?.status == GmailConnectionStatus.CONNECTED

    val isEmailValid: Boolean
        get() = GoogleEmailValidator.isValid(emailInput)
}

object GoogleEmailValidator {
    private val EMAIL_RE = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")

    fun isValid(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isNotEmpty() && trimmed.length <= 320 && EMAIL_RE.matches(trimmed)
    }
}

/**
 * Single shared source of truth for Google account, Gmail, and Calendar
 * connection status across Settings, Connected Accounts, Gmail, and Calendar.
 *
 * Backend API responses are ALWAYS authoritative. An OAuth callback deep link
 * only triggers backend verification — it never marks an account connected on
 * its own.
 */
class GoogleAccountsController(
    private val calendarRepository: CalendarRepository,
    private val gmailRepository: GmailRepository,
) {
    private val _state = MutableStateFlow(GoogleAccountsUiState())
    val state: StateFlow<GoogleAccountsUiState> = _state.asStateFlow()

    private val seenCallbackEvents = LinkedHashSet<String>()
    private var lastEnteredEmailHint: String? = null

    fun onEmailChanged(raw: String) {
        val trimmed = raw.trim()
        val error = when {
            trimmed.isEmpty() -> null
            GoogleEmailValidator.isValid(trimmed) -> null
            else -> "فرمت ایمیل معتبر نیست."
        }
        _state.update { current ->
            val nextPhase = when {
                trimmed.isNotEmpty() && error == null && current.phase == GoogleFlowPhase.IDLE ->
                    GoogleFlowPhase.EMAIL_READY
                trimmed.isEmpty() && current.phase == GoogleFlowPhase.EMAIL_READY ->
                    GoogleFlowPhase.IDLE
                else -> current.phase
            }
            current.copy(
                emailInput = raw,
                emailError = error,
                phase = nextPhase,
            )
        }
    }

    suspend fun refreshAll(showInitialLoader: Boolean = false) {
        _state.update {
            it.copy(
                loading = showInitialLoader && !it.hasLoadedOnce,
                refreshing = true,
            )
        }
        var calError: String? = null
        var mailError: String? = null
        var calItems: List<CalendarConnection>? = null
        var mailItems: List<GmailConnection>? = null

        try {
            when (val r = calendarRepository.listConnections()) {
                is AppResult.Success -> calItems = r.value
                is AppResult.Failure -> calError = friendlyError(r.error.code, r.error.message)
            }
            when (val r = gmailRepository.listConnections()) {
                is AppResult.Success -> mailItems = r.value
                is AppResult.Failure -> mailError = friendlyError(r.error.code, r.error.message)
            }
        } catch (e: CancellationException) {
            _state.update { it.copy(loading = false, refreshing = false) }
            throw e
        }

        _state.update { current ->
            val updatedCal = calItems ?: current.calendarConnections
            val updatedMail = mailItems ?: current.gmailConnections
            val hasAnyConnected =
                updatedCal.any { it.status == CalendarConnectionStatus.CONNECTED } ||
                    updatedMail.any { it.status == GmailConnectionStatus.CONNECTED }
            val nextPhase = when {
                current.phase == GoogleFlowPhase.VERIFYING_BACKEND && hasAnyConnected ->
                    GoogleFlowPhase.CONNECTED
                current.phase == GoogleFlowPhase.VERIFYING_BACKEND && (calError != null || mailError != null) ->
                    GoogleFlowPhase.ERROR
                current.phase == GoogleFlowPhase.IDLE && hasAnyConnected ->
                    GoogleFlowPhase.CONNECTED
                else -> current.phase
            }
            current.copy(
                loading = false,
                refreshing = false,
                hasLoadedOnce = true,
                calendarConnections = updatedCal,
                gmailConnections = updatedMail,
                calendarError = calError,
                gmailError = mailError,
                phase = nextPhase,
            )
        }
    }

    /**
     * Request a Google OAuth authorization URL from the backend.
     * Returns the URL if successful so the UI opens the official browser flow.
     */
    suspend fun startOAuth(
        provider: GoogleIntegrationProvider,
        requireEmailHint: Boolean = false,
    ): String? {
        val currentEmail = _state.value.emailInput.trim()
        val hint: String? = if (currentEmail.isNotEmpty()) {
            if (!GoogleEmailValidator.isValid(currentEmail)) {
                _state.update { it.copy(emailError = "لطفاً یک ایمیل گوگل معتبر وارد کنید.") }
                return null
            }
            currentEmail
        } else if (requireEmailHint) {
            _state.update { it.copy(emailError = "لطفاً ایمیل گوگل مورد نظر را وارد کنید.") }
            return null
        } else {
            null
        }
        lastEnteredEmailHint = hint
        _state.update {
            it.copy(
                actionInFlight = true,
                activeProvider = provider,
                bannerMessage = null,
                pendingAuthUrl = null,
                mismatchProvider = null,
                mismatchVerifiedEmail = null,
                mismatchExpectedEmail = null,
            )
        }
        val result = when (provider) {
            GoogleIntegrationProvider.CALENDAR -> calendarRepository.beginConnect(hint)
            GoogleIntegrationProvider.GMAIL -> gmailRepository.beginConnect(hint)
        }
        return when (result) {
            is AppResult.Success -> {
                _state.update {
                    it.copy(
                        actionInFlight = false,
                        phase = GoogleFlowPhase.AUTHORIZATION_IN_PROGRESS,
                        pendingAuthUrl = result.value,
                        bannerMessage = "صفحه رسمی مجوز گوگل در مرورگر باز می‌شود. پس از تأیید، به هم‌سفر برمی‌گردید.",
                    )
                }
                result.value
            }
            is AppResult.Failure -> {
                _state.update {
                    it.copy(
                        actionInFlight = false,
                        phase = GoogleFlowPhase.ERROR,
                        bannerMessage = friendlyError(result.error.code, result.error.message),
                    )
                }
                null
            }
        }
    }

    suspend fun startWriteUpgrade(
        provider: GoogleIntegrationProvider,
        connectionId: String,
    ): String? {
        _state.update {
            it.copy(
                actionInFlight = true,
                activeProvider = provider,
                bannerMessage = null,
                pendingAuthUrl = null,
            )
        }
        val result = when (provider) {
            GoogleIntegrationProvider.CALENDAR -> calendarRepository.beginEnableWrite(connectionId)
            GoogleIntegrationProvider.GMAIL -> gmailRepository.beginEnableWrite(connectionId)
        }
        return when (result) {
            is AppResult.Success -> {
                _state.update {
                    it.copy(
                        actionInFlight = false,
                        phase = GoogleFlowPhase.AUTHORIZATION_IN_PROGRESS,
                        pendingAuthUrl = result.value,
                        bannerMessage = "برای اعطای دسترسی نوشتن، مجوز گوگل را در مرورگر تأیید کنید.",
                    )
                }
                result.value
            }
            is AppResult.Failure -> {
                _state.update {
                    it.copy(
                        actionInFlight = false,
                        phase = GoogleFlowPhase.ERROR,
                        bannerMessage = friendlyError(result.error.code, result.error.message),
                    )
                }
                null
            }
        }
    }

    /**
     * Handle a parsed `hamsafar://oauth/callback` deep-link event.
     *
     * Deduplicates repeated deliveries (rotation/warm-start) and NEVER trusts
     * the redirect status as final proof — always calls [refreshAll] to
     * confirm the connection state from the backend.
     */
    suspend fun handleOAuthCallback(event: OAuthCallbackEvent): Boolean {
        val dedupKey = "${event.eventId}:${event.provider.wire}:${event.status.wire}:${event.correlationId.orEmpty()}"
        if (!seenCallbackEvents.add(dedupKey)) return false
        if (seenCallbackEvents.size > 32) {
            seenCallbackEvents.iterator().let { it.next(); it.remove() }
        }

        _state.update {
            it.copy(
                pendingAuthUrl = null,
                activeProvider = event.provider,
                lastHandledCallbackId = event.eventId,
            )
        }

        when (event.status) {
            OAuthReturnStatus.CANCELLED -> {
                _state.update {
                    it.copy(
                        phase = GoogleFlowPhase.CANCELLED,
                        bannerMessage = "اتصال ${event.provider.labelFa} توسط شما لغو شد. هیچ حسابی متصل نشد.",
                    )
                }
                return true
            }
            OAuthReturnStatus.ERROR -> {
                _state.update {
                    it.copy(
                        phase = GoogleFlowPhase.ERROR,
                        bannerMessage = "تکمیل مجوز ${event.provider.labelFa} ناموفق بود. لطفاً دوباره تلاش کنید.",
                    )
                }
                refreshAll()
                return true
            }
            OAuthReturnStatus.ACCOUNT_MISMATCH -> {
                _state.update {
                    it.copy(
                        phase = GoogleFlowPhase.VERIFYING_BACKEND,
                        bannerMessage = "در حال بررسی حساب تأییدشده توسط گوگل…",
                    )
                }
                refreshAll()
                val verified = when (event.provider) {
                    GoogleIntegrationProvider.CALENDAR ->
                        _state.value.calendarConnections.firstOrNull { it.id == event.correlationId }?.accountEmail
                            ?: _state.value.calendarConnection?.accountEmail
                    GoogleIntegrationProvider.GMAIL ->
                        _state.value.gmailConnections.firstOrNull { it.id == event.correlationId }?.accountEmail
                            ?: _state.value.gmailConnection?.accountEmail
                }
                _state.update {
                    it.copy(
                        phase = GoogleFlowPhase.ACCOUNT_MISMATCH,
                        mismatchProvider = event.provider,
                        mismatchVerifiedEmail = verified,
                        mismatchExpectedEmail = lastEnteredEmailHint,
                        bannerMessage = if (verified != null) {
                            "حساب تأییدشده گوگل ($verified) با ایمیل واردشده مطابقت ندارد."
                        } else {
                            "حساب انتخاب‌شده در گوگل با حساب مورد انتظار مطابقت ندارد."
                        },
                    )
                }
                return true
            }
            OAuthReturnStatus.CONNECTED -> {
                _state.update {
                    it.copy(
                        phase = GoogleFlowPhase.VERIFYING_BACKEND,
                        bannerMessage = "بازگشت از گوگل انجام شد؛ در حال تأیید وضعیت حساب از سرور…",
                    )
                }
                refreshAll()
                val confirmed = when (event.provider) {
                    GoogleIntegrationProvider.CALENDAR ->
                        _state.value.calendarConnection?.status == CalendarConnectionStatus.CONNECTED
                    GoogleIntegrationProvider.GMAIL ->
                        _state.value.gmailConnection?.status == GmailConnectionStatus.CONNECTED
                }
                _state.update {
                    if (confirmed) {
                        it.copy(
                            phase = GoogleFlowPhase.CONNECTED,
                            bannerMessage = "اتصال ${event.provider.labelFa} با موفقیت تأیید شد.",
                        )
                    } else {
                        it.copy(
                            phase = GoogleFlowPhase.ERROR,
                            bannerMessage = "بازگشت از گوگل دریافت شد اما سرور هنوز اتصال فعال را تأیید نکرده است.",
                        )
                    }
                }
                return true
            }
        }
    }

    fun acknowledgeMismatchAccount() {
        _state.update {
            it.copy(
                phase = GoogleFlowPhase.CONNECTED,
                mismatchProvider = null,
                mismatchVerifiedEmail = null,
                mismatchExpectedEmail = null,
                bannerMessage = "حساب تأییدشده گوگل پذیرفته شد.",
            )
        }
    }

    suspend fun syncProvider(provider: GoogleIntegrationProvider, connectionId: String) {
        _state.update { it.copy(actionInFlight = true, bannerMessage = null) }
        val result: AppResult<String> = when (provider) {
            GoogleIntegrationProvider.CALENDAR -> when (val r = calendarRepository.syncNow(connectionId)) {
                is AppResult.Success -> AppResult.Success("همگام‌سازی تقویم گوگل در صف اجرا قرار گرفت.")
                is AppResult.Failure -> r
            }
            GoogleIntegrationProvider.GMAIL -> when (val r = gmailRepository.syncNow(connectionId)) {
                is AppResult.Success -> AppResult.Success("همگام‌سازی جیمیل در صف اجرا قرار گرفت.")
                is AppResult.Failure -> r
            }
        }
        _state.update {
            when (result) {
                is AppResult.Success -> it.copy(actionInFlight = false, bannerMessage = result.value)
                is AppResult.Failure -> it.copy(
                    actionInFlight = false,
                    phase = GoogleFlowPhase.ERROR,
                    bannerMessage = friendlyError(result.error.code, result.error.message),
                )
            }
        }
        refreshAll()
    }

    suspend fun disconnect(provider: GoogleIntegrationProvider, connectionId: String) {
        _state.update { it.copy(actionInFlight = true, bannerMessage = null) }
        val result: AppResult<Unit> = when (provider) {
            GoogleIntegrationProvider.CALENDAR -> when (val r = calendarRepository.disconnect(connectionId)) {
                is AppResult.Success -> AppResult.Success(Unit)
                is AppResult.Failure -> r
            }
            GoogleIntegrationProvider.GMAIL -> when (val r = gmailRepository.disconnect(connectionId)) {
                is AppResult.Success -> AppResult.Success(Unit)
                is AppResult.Failure -> r
            }
        }
        _state.update {
            when (result) {
                is AppResult.Success -> it.copy(
                    actionInFlight = false,
                    phase = GoogleFlowPhase.DISCONNECT_COMPLETED,
                    mismatchProvider = null,
                    mismatchVerifiedEmail = null,
                    mismatchExpectedEmail = null,
                    bannerMessage = "اتصال ${provider.labelFa} قطع شد.",
                )
                is AppResult.Failure -> it.copy(
                    actionInFlight = false,
                    phase = GoogleFlowPhase.ERROR,
                    bannerMessage = friendlyError(result.error.code, result.error.message),
                )
            }
        }
        refreshAll()
    }

    fun clearBanner() {
        _state.update { it.copy(bannerMessage = null) }
    }

    fun resetOnSignOut() {
        seenCallbackEvents.clear()
        lastEnteredEmailHint = null
        _state.value = GoogleAccountsUiState()
    }

    private fun friendlyError(code: String, fallback: String): String = when (code) {
        "UNAUTHENTICATED" -> "نشست هم‌سفر نیاز به ورود مجدد دارد."
        "STORAGE_ERROR" -> "خطا در حافظه امن دستگاه برای خواندن نشست."
        "NETWORK_ERROR" -> "خطای شبکه. اتصال اینترنت را بررسی کرده و دوباره تلاش کنید."
        "DEPENDENCY_UNAVAILABLE" -> "اتصال گوگل در حال حاضر روی سرور پیکربندی نشده است."
        "CONNECTION_REVOKED" -> "این اتصال لغو شده است. لطفاً دوباره متصل شوید."
        "ACCOUNT_MISMATCH" -> "حساب گوگل انتخاب‌شده با اتصال قبلی مطابقت ندارد."
        "RATE_LIMITED" -> "تعداد درخواست‌ها زیاد است. کمی بعد دوباره تلاش کنید."
        "SERVER_ERROR" -> "سرور موقتاً در دسترس نیست. لطفاً دوباره تلاش کنید."
        else -> fallback.ifBlank { "عملیات ناموفق بود." }
    }
}
