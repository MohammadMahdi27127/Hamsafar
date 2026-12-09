package com.hamsafar.app.feature.plugins

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hamsafar.app.domain.plugins.PluginConnectionRecord
import com.hamsafar.app.domain.plugins.PluginConnectionRepository
import com.hamsafar.app.domain.plugins.PluginConnectionStatus
import com.hamsafar.app.domain.plugins.PluginSessionPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val BALE_PLUGIN_ID = "bale"

data class BaleConnectionUiState(
    val status: PluginConnectionStatus = PluginConnectionStatus.DISCONNECTED,
    val lastActivityAtMillis: Long? = null,
    val isPreparing: Boolean = true,
    val profilesSupported: Boolean = false,
    val profilesChecked: Boolean = false,
    val webSessionState: String = "unknown",
    val webSessionAuthenticated: Boolean = false,
    val message: String? = null
) {
    /** A local label is never enough; the current visible Bale app shell must be detected in DOM. */
    val userAcknowledged: Boolean get() = status == PluginConnectionStatus.USER_ACKNOWLEDGED && webSessionAuthenticated
}

class BaleConnectionViewModel(
    private val repository: PluginConnectionRepository,
    private val profileManager: BaleWebProfileManager
) : ViewModel() {
    // Do not touch WebViewFeature during app startup. Loading the WebView provider here caused
    // Chromium initialization and long frame stalls before the user even opened Plugins.
    private val _uiState = MutableStateFlow(BaleConnectionUiState())
    val uiState: StateFlow<BaleConnectionUiState> = _uiState.asStateFlow()

    /** Refreshes the plugin card from encrypted local metadata when the Plugins page is opened. */
    fun refreshStatus() {
        viewModelScope.launch {
            try {
                _uiState.value = _uiState.value.copy(webSessionState = "unknown", webSessionAuthenticated = false)
                // Read local metadata only. WebView compatibility is checked only after the user
                // explicitly opens the Bale connector, not while browsing the Plugins catalogue.
                val record = repository.get(BALE_PLUGIN_ID)
                if (record == null || PluginSessionPolicy.isExpired(
                        record.lastActivityAtMillis,
                        System.currentTimeMillis()
                    )
                ) {
                    _uiState.value = _uiState.value.copy(
                        status = PluginConnectionStatus.DISCONNECTED,
                        lastActivityAtMillis = null
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        status = record.status,
                        lastActivityAtMillis = record.lastActivityAtMillis
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(
                    status = PluginConnectionStatus.DISCONNECTED,
                    message = "خواندن وضعیت محلی افزونه ممکن نشد."
                )
            }
        }
    }

    /** Checks the seven-day idle window before allowing the provider WebView to be opened. */
    fun prepareForConnect() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isPreparing = true,
                message = null,
                webSessionState = "unknown",
                webSessionAuthenticated = false
            )
            try {
                val profilesSupported = withContext(Dispatchers.IO) {
                    profileManager.supportsIsolatedProfiles()
                }
                _uiState.value = _uiState.value.copy(
                    profilesChecked = true,
                    profilesSupported = profilesSupported
                )
                if (!profilesSupported) {
                    _uiState.value = _uiState.value.copy(
                        message = "برای ایزوله‌سازی نشست، Android System WebView باید از Multi-profile پشتیبانی کند."
                    )
                    return@launch
                }
                val now = System.currentTimeMillis()
                val previous = repository.get(BALE_PLUGIN_ID)
                if (previous != null && PluginSessionPolicy.isExpired(previous.lastActivityAtMillis, now)) {
                    profileManager.clearProfile()
                    repository.clear(BALE_PLUGIN_ID)
                    _uiState.value = _uiState.value.copy(
                        status = PluginConnectionStatus.DISCONNECTED,
                        lastActivityAtMillis = null,
                        message = "به دلیل یک هفته عدم استفاده، نشست قبلی پاک‌سازی شد. دوباره وارد شو."
                    )
                } else if (previous == null) {
                    // No metadata means the existing WebView state cannot be trusted; clear it first.
                    profileManager.clearProfile()
                    repository.save(
                        PluginConnectionRecord(
                            pluginId = BALE_PLUGIN_ID,
                            status = PluginConnectionStatus.LOGIN_PENDING,
                            lastActivityAtMillis = now
                        )
                    )
                    _uiState.value = _uiState.value.copy(
                        status = PluginConnectionStatus.LOGIN_PENDING,
                        lastActivityAtMillis = now
                    )
                } else {
                    val refreshed = previous.copy(lastActivityAtMillis = now)
                    repository.save(refreshed)
                    _uiState.value = _uiState.value.copy(
                        status = previous.status,
                        lastActivityAtMillis = now
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(
                    profilesSupported = false,
                    profilesChecked = true,
                    status = PluginConnectionStatus.DISCONNECTED,
                    message = "آماده‌سازی امن نشست محلی انجام نشد؛ برای جلوگیری از ورود بدون ذخیره‌سازی امن، اتصال متوقف شد."
                )
            } finally {
                _uiState.value = _uiState.value.copy(isPreparing = false)
            }
        }
    }

    /** Uses only visible first-party DOM signals; never reads cookies, tokens, local storage or private APIs. */
    fun observeWebSession(state: String) {
        val normalized = state.takeIf { it in setOf("authenticated_ui", "login_required", "unknown") } ?: "unknown"
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            try {
                when (normalized) {
                    "authenticated_ui" -> {
                        repository.save(PluginConnectionRecord(BALE_PLUGIN_ID, PluginConnectionStatus.USER_ACKNOWLEDGED, now))
                        _uiState.value = _uiState.value.copy(
                            status = PluginConnectionStatus.USER_ACKNOWLEDGED,
                            lastActivityAtMillis = now,
                            webSessionState = normalized,
                            webSessionAuthenticated = true,
                            message = "رابط کاربری واردشده بله شناسایی شد. این بررسی نشانه رابط کاربری است، نه تأیید رمزنگاری‌شده سرور."
                        )
                    }
                    "login_required" -> {
                        repository.save(PluginConnectionRecord(BALE_PLUGIN_ID, PluginConnectionStatus.LOGIN_PENDING, now))
                        _uiState.value = _uiState.value.copy(
                            status = PluginConnectionStatus.LOGIN_PENDING,
                            lastActivityAtMillis = now,
                            webSessionState = normalized,
                            webSessionAuthenticated = false,
                            message = "بله صفحه ورود را نشان می‌دهد؛ ابتدا ورود را در همین پنجره کامل کن."
                        )
                    }
                    else -> {
                        _uiState.value = _uiState.value.copy(
                            webSessionState = normalized,
                            webSessionAuthenticated = false,
                            message = "وضعیت ورود از عناصر قابل مشاهده صفحه قابل تشخیص نبود؛ همگام‌سازی تا تأیید رابط کاربری متوقف است."
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(
                    webSessionState = normalized,
                    webSessionAuthenticated = false,
                    message = "ذخیره وضعیت مشاهده‌شده ورود بله انجام نشد؛ همگام‌سازی متوقف است."
                )
            }
        }
    }

    /** Persists only the user's acknowledgement; this is not server-side authentication proof. */
    fun acknowledgeLoginByUser(onComplete: () -> Unit = {}) {
        if (!_uiState.value.profilesSupported) return
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                repository.save(
                    PluginConnectionRecord(
                        pluginId = BALE_PLUGIN_ID,
                        status = PluginConnectionStatus.USER_ACKNOWLEDGED,
                        lastActivityAtMillis = now
                    )
                )
                _uiState.value = _uiState.value.copy(
                    status = PluginConnectionStatus.USER_ACKNOWLEDGED,
                    lastActivityAtMillis = now,
                    message = "تعامل شما با بله ثبت شد؛ بازکردن گفتگو مجوز نمی‌دهد و مجوز فقط با انتخاب صریح در فهرست گفتگوها فعال می‌شود. ورود از سرور بله راستی‌آزمایی نشده است."
                )
                onComplete()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(message = "ثبت وضعیت ورود انجام نشد.")
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isPreparing = true, message = null)
            try {
                profileManager.clearProfile()
                repository.clear(BALE_PLUGIN_ID)
                _uiState.value = _uiState.value.copy(
                    status = PluginConnectionStatus.DISCONNECTED,
                    lastActivityAtMillis = null,
                    webSessionState = "unknown",
                    webSessionAuthenticated = false,
                    message = "نشست محلی بله پاک‌سازی شد. برای خروج از همه دستگاه‌ها، از خود بله نیز خارج شو."
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(message = "قطع اتصال کامل نشد؛ دوباره تلاش کن.")
            } finally {
                _uiState.value = _uiState.value.copy(isPreparing = false)
            }
        }
    }
}
