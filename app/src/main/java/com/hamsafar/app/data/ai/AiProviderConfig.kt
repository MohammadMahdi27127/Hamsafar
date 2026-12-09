package com.hamsafar.app.data.ai

import com.hamsafar.app.BuildConfig
import java.net.URI

/** Build-time debug configuration. Release variants intentionally contain no API credentials. */
data class AiProviderConfig(
    val enabled: Boolean,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val cloudBaleAnalysisEnabled: Boolean
) {
    val isConfigured: Boolean
        get() = enabled && baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank() && isTrustedEndpoint(baseUrl)

    val canAnalyzeBaleMessages: Boolean
        get() = isConfigured && cloudBaleAnalysisEnabled

    fun authorizationValue(): String {
        val raw = apiKey.trim()
        return if (raw.startsWith("apikey ", ignoreCase = true)) raw else "apikey $raw"
    }

    private fun isTrustedEndpoint(value: String): Boolean = runCatching {
        val uri = URI(value.trim())
        uri.scheme.equals("https", ignoreCase = true) &&
            (uri.host.equals("arvancloudai.ir", ignoreCase = true) ||
                uri.host.equals("api.arvancloudai.ir", ignoreCase = true)) &&
            uri.path.trimEnd('/').endsWith("/v1")
    }.getOrDefault(false)

    companion object {
        val current: AiProviderConfig by lazy {
            AiProviderConfig(
                enabled = BuildConfig.ARVAN_AI_ENABLED,
                baseUrl = BuildConfig.ARVAN_AI_BASE_URL.trim().trimEnd('/'),
                apiKey = BuildConfig.ARVAN_AI_API_KEY.trim(),
                model = BuildConfig.ARVAN_AI_MODEL.trim(),
                cloudBaleAnalysisEnabled = BuildConfig.ARVAN_AI_BALE_ANALYSIS_ENABLED
            )
        }
    }
}
