package com.hamsafar.app.feature.plugins

import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** One isolated WebView profile per provider. Never export or inspect authentication cookies. */
class BaleWebProfileManager {
    @Volatile private var cachedMultiProfileSupport: Boolean? = null

    /** Lazy and cached: do not initialize the WebView provider until the Bale connector is opened. */
    fun supportsIsolatedProfiles(): Boolean {
        cachedMultiProfileSupport?.let { return it }
        return synchronized(this) {
            cachedMultiProfileSupport ?: WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
                .also { cachedMultiProfileSupport = it }
        }
    }

    fun attachTo(webView: WebView): Boolean {
        if (!supportsIsolatedProfiles()) return false
        // Must be the first WebView operation after construction (before settings/client setup).
        WebViewCompat.setProfile(webView, PROFILE_NAME)
        val profile = ProfileStore.getInstance().getOrCreateProfile(PROFILE_NAME)
        profile.cookieManager.setAcceptCookie(true)
        profile.cookieManager.setAcceptThirdPartyCookies(webView, false)
        return true
    }

    /** Clears only the Bale profile, not cookies belonging to other providers or browsers. */
    suspend fun clearProfile(): Boolean {
        if (!supportsIsolatedProfiles()) return false
        val profile = ProfileStore.getInstance().getOrCreateProfile(PROFILE_NAME)
        val cookieManager = profile.cookieManager
        return suspendCancellableCoroutine { continuation ->
            cookieManager.removeAllCookies { cookiesRemoved ->
                runCatching { profile.webStorage.deleteAllData() }
                runCatching { cookieManager.flush() }
                if (continuation.isActive) continuation.resume(cookiesRemoved)
            }
        }
    }

    companion object {
        const val PROFILE_NAME = "hamsafar_bale_profile_v1"
        const val BASE_URL = "https://web.bale.ai/"
        const val ALLOWED_HOST = "web.bale.ai"

        fun isAllowedTopLevelUrl(url: String): Boolean = runCatching {
            val uri = android.net.Uri.parse(url)
            uri.scheme == "https" && uri.host == ALLOWED_HOST &&
                (uri.port == -1 || uri.port == 443) && uri.userInfo == null
        }.getOrDefault(false)
    }
}
