package app.hamsafar.android.feature.search

enum class SearchMode(val label: String, val routeValue: String) {
    SEARCH("جستجو", "search"),
    TARGETED("جستجوی هدفمند", "targeted_search"),
    DEEP("تحقیق عمیق", "deep_research"),
}

data class SearchConstraintsUi(
    val allowedDomains: List<String> = emptyList(),
    val allowedUrls: List<String> = emptyList(),
    val exactMatch: Boolean = false,
)

data class CitationUi(
    val citationId: String,
    val sourceUrl: String,
    val title: String,
    val observedAt: String,
    val evidenceId: String,
    val domain: String,
)

data class SourceUi(
    val url: String,
    val title: String,
    val domain: String,
    val retrievedAt: String?,
)

data class WarningUi(val code: String, val message: String)

data class ProgressUi(
    val stage: String,
    val detail: String = "",
)

data class SseBatch(
    val progress: List<ProgressUi>,
    val lastEventId: String?,
)

data class SearchResultUi(
    val answer: String,
    val keyFindings: List<String>,
    val citations: List<CitationUi>,
    val sources: List<SourceUi>,
    val warnings: List<WarningUi>,
    val partial: Boolean,
    val status: String,
    val observedAt: String,
)

data class SearchSubmission(
    val jobId: String,
    val runId: String?,
    val eventsUrl: String?,
    val status: String,
    val created: Boolean,
)

sealed interface SearchUiState {
    data object Idle : SearchUiState
    data class ValidationError(val message: String) : SearchUiState
    data class Submitting(val query: String, val mode: SearchMode) : SearchUiState
    data class Queued(val submission: SearchSubmission) : SearchUiState
    data class Running(
        val submission: SearchSubmission,
        val progress: List<ProgressUi>,
        val reconnecting: Boolean = false,
    ) : SearchUiState
    data class Completed(val submission: SearchSubmission, val result: SearchResultUi) : SearchUiState
    data class PartialResult(val submission: SearchSubmission, val result: SearchResultUi) : SearchUiState
    data class Failed(val message: String, val retryable: Boolean) : SearchUiState
    data class Cancelled(val submission: SearchSubmission?) : SearchUiState
    data class Offline(val message: String) : SearchUiState
    data class Reconnecting(val submission: SearchSubmission) : SearchUiState
}

object SearchInputValidator {
    fun validate(
        query: String,
        mode: SearchMode,
        constraints: SearchConstraintsUi,
        deepEnabled: Boolean = false,
    ): String? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return "جستجو خالی است؛ پرسش خود را بنویسید."
        if (trimmed.length > 1000) return "طول پرسش نمی‌تواند بیشتر از ۱۰۰۰ نویسه باشد."
        if (mode == SearchMode.DEEP && !deepEnabled) {
            return "تحقیق عمیق فعلاً فعال نیست."
        }
        val domains = constraints.allowedDomains.map { it.trim() }.filter { it.isNotEmpty() }
        if (mode == SearchMode.TARGETED && domains.isEmpty() && constraints.allowedUrls.isEmpty()) {
            return "برای جستجوی هدفمند، یک دامنه یا نشانی مشخص کنید."
        }
        if (domains.any { SafeLinks.hostOf(it) == null }) {
            return "دامنه واردشده معتبر نیست."
        }
        val urls = constraints.allowedUrls.map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.any { !SafeLinks.isAllowedExternalUrl(it) }) {
            return "فقط نشانی‌های http(s) معتبر پذیرفته می‌شوند."
        }
        return null
    }
}

object SafeLinks {
    fun isAllowedExternalUrl(raw: String): Boolean {
        val value = raw.trim()
        if (!value.startsWith("https://", ignoreCase = true) && !value.startsWith("http://", ignoreCase = true)) {
            return false
        }
        return hostOf(value) != null
    }

    fun hostOf(raw: String): String? {
        val candidate = if (raw.contains("://")) raw else "https://$raw"
        val afterScheme = candidate.substringAfter("://", "")
        val host = afterScheme.substringBefore("/").substringBefore("?")
            .substringBefore("#").substringAfter("@")
            .trim().trimEnd('.').lowercase()
        if (host.isEmpty() || host.any { it.isWhitespace() }) return null
        val labels = host.removePrefix("www.").split(".")
        if (labels.size < 2 || labels.any { it.isEmpty() }) return null
        return labels.all { part -> part.all { ch -> ch.isLetterOrDigit() || ch == '-' } }.takeIf { it }?.let {
            host.removePrefix("www.")
        }
    }
}
