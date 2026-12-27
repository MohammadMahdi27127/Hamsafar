package app.hamsafar.android.feature.search

import app.hamsafar.android.core.common.AppResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object SearchStateMachine {
    private val terminal = setOf("succeeded", "partially_succeeded", "failed", "dead_letter", "cancelled")

    fun isTerminal(state: String): Boolean = state.lowercase() in terminal

    fun stageLabel(stage: String): String = when (stage) {
        "request.accepted" -> "درخواست پذیرفته شد"
        "research.started" -> "آغاز پردازش"
        "query.understood" -> "درک پرسش"
        "plan.created" -> "ساخت برنامه جستجو"
        "search.started" -> "جستجوی منابع"
        "sources.discovered" -> "یافتن منابع"
        "pages.fetched" -> "خواندن صفحات"
        "evidence.extracted" -> "استخراج شواهد"
        "citations.verified" -> "بررسی ارجاعات"
        "answer.generated" -> "تولید پاسخ"
        "partial.result" -> "نتیجه جزئی"
        "research.completed" -> "تکمیل شد"
        else -> stage
    }

    fun isOffline(message: String): Boolean =
        message.contains("NETWORK", ignoreCase = true) || message.contains("بکاند", ignoreCase = true)
}

class SearchController(
    private val repository: SearchRepository,
    private val deepEnabled: Boolean = false,
    private val pollIntervalMs: Long = 1200L,
    private val maxPolls: Int = 90,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val _state = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    var query: String = ""
    var mode: SearchMode = SearchMode.SEARCH
    var constraints: SearchConstraintsUi = SearchConstraintsUi()

    fun updateQuery(value: String) { query = value }
    fun updateMode(value: SearchMode) { mode = value }
    fun updateConstraints(value: SearchConstraintsUi) { constraints = value }
    fun reset() { _state.value = SearchUiState.Idle }

    suspend fun submit() {
        val error = SearchInputValidator.validate(query, mode, constraints, deepEnabled)
        if (error != null) {
            _state.value = SearchUiState.ValidationError(error)
            return
        }
        val currentQuery = query.trim()
        val currentMode = mode
        _state.value = SearchUiState.Submitting(currentQuery, currentMode)
        val submission = when (val res = repository.submit(currentQuery, currentMode, constraints)) {
            is AppResult.Success -> res.value
            is AppResult.Failure -> {
                _state.value = if (SearchStateMachine.isOffline(res.error.message)) {
                    SearchUiState.Offline(res.error.message)
                } else {
                    SearchUiState.Failed(res.error.message, res.error.retryable)
                }
                return
            }
        }
        _state.value = SearchUiState.Queued(submission)
        monitor(submission)
    }

    suspend fun cancel() {
        val submission = (state.value as? SearchUiState.Cancelled)?.submission
            ?: currentSubmission() ?: return
        when (val res = repository.cancel(submission.jobId)) {
            is AppResult.Success -> _state.value = SearchUiState.Cancelled(submission)
            is AppResult.Failure -> _state.value = SearchUiState.Failed(res.error.message, res.error.retryable)
        }
    }

    suspend fun reconnect() {
        val submission = currentSubmission() ?: return
        _state.value = SearchUiState.Reconnecting(submission)
        monitor(submission, resetCursor = true)
    }

    private fun currentSubmission(): SearchSubmission? = when (val s = state.value) {
        is SearchUiState.Queued -> s.submission
        is SearchUiState.Running -> s.submission
        is SearchUiState.Reconnecting -> s.submission
        is SearchUiState.Completed -> s.submission
        is SearchUiState.PartialResult -> s.submission
        is SearchUiState.Cancelled -> s.submission
        else -> null
    }

    private suspend fun monitor(submission: SearchSubmission, resetCursor: Boolean = false) {
        var progress = if (resetCursor) emptyList() else
            (state.value as? SearchUiState.Running)?.progress.orEmpty()
        var lastEventId: String? = null
        for (attempt in 0 until maxPolls) {
            val current = state.value
            if (current is SearchUiState.Cancelled) return

            if (submission.runId != null) {
                when (val ev = repository.events(submission.runId, lastEventId)) {
                    is AppResult.Success -> {
                        progress = (progress + ev.value.progress).distinctBy { it.stage + it.detail }
                        _state.value = SearchUiState.Running(submission, progress)
                        if (ev.value.lastEventId != null) lastEventId = ev.value.lastEventId
                    }
                    is AppResult.Failure -> {
                        if (ev.error.code == "RUN_NOT_RESUMABLE") {
                            lastEventId = null
                            progress = emptyList()
                            _state.value = SearchUiState.Reconnecting(submission)
                        } else {
                            _state.value = SearchUiState.Offline(ev.error.message)
                            return
                        }
                    }
                }
            }
            when (val status = repository.status(submission.jobId)) {
                is AppResult.Failure -> {
                    _state.value = SearchUiState.Offline(status.error.message)
                    return
                }
                is AppResult.Success -> {
                    val value = status.value.lowercase()
                    if (SearchStateMachine.isTerminal(value)) {
                        when (value) {
                            "cancelled" -> _state.value = SearchUiState.Cancelled(submission)
                            "failed", "dead_letter" -> _state.value = SearchUiState.Failed(
                                "پردازش جستجو ناموفق بود؛ دوباره تلاش کنید.", retryable = true,
                            )
                            else -> when (val res = repository.result(submission.jobId)) {
                                is AppResult.Failure -> _state.value = SearchUiState.Failed(
                                    res.error.message, res.error.retryable,
                                )
                                is AppResult.Success -> {
                                    val result = res.value
                                    _state.value = if (result.partial || value == "partially_succeeded") {
                                        SearchUiState.PartialResult(submission, result)
                                    } else {
                                        SearchUiState.Completed(submission, result)
                                    }
                                }
                            }
                        }
                        return
                    }
                }
            }
            sleeper(pollIntervalMs)
        }
        _state.value = SearchUiState.PartialResult(
            submission,
            SearchResultUi(
                answer = "زمان انتظار به پایان رسید؛ نتیجه کامل آماده نشد.",
                keyFindings = emptyList(), citations = emptyList(), sources = emptyList(),
                warnings = listOf(WarningUi("POLL_TIMEOUT", "مهلت پیگیری به پایان رسید؛ می‌توانید دوباره متصل شوید.")),
                partial = true, status = "partially_succeeded",
                observedAt = java.time.Instant.ofEpochMilli(clockMs()).toString(),
            ),
        )
    }
}
