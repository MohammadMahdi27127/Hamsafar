package app.hamsafar.android.feature.search

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.HamsafarApiTransport
import org.json.JSONObject
import java.util.UUID

class SearchRepository(
    private val transport: HamsafarApiTransport?,
    private val deepEnabled: Boolean = false,
) {
    suspend fun submit(
        query: String,
        mode: SearchMode,
        constraints: SearchConstraintsUi,
        idempotencyKey: String = UUID.randomUUID().toString(),
    ): AppResult<SearchSubmission> {
        val active = transport ?: return AppResult.Failure(AppError(
            "REMOTE_UNAVAILABLE", "بکاند پیکربندی نشده است؛ اتصال به اینترنت یا تنظیمات سرور را بررسی کنید.",
        ))
        val body = JSONObject().apply {
            put("query", query.trim())
            put("mode", mode.routeValue)
            val c = JSONObject()
            val domains = constraints.allowedDomains.map { it.trim() }.filter { it.isNotEmpty() }
            val urls = constraints.allowedUrls.map { it.trim() }.filter { it.isNotEmpty() }
            if (domains.isNotEmpty()) c.put("allowed_domains", org.json.JSONArray(domains))
            if (urls.isNotEmpty()) c.put("allowed_urls", org.json.JSONArray(urls))
            if (constraints.exactMatch) c.put("exact_match", true)
            put("constraints", c)
        }
        val response = active.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/research/jobs",
                headers = mapOf("Content-Type" to "application/json", "Idempotency-Key" to idempotencyKey),
                bodyJson = body.toString(),
            ),
        )
        return when (response) {
            is AppResult.Failure -> response
            is AppResult.Success -> parse(response.value.statusCode, response.value.bodyJson) { json ->
                SearchSubmission(
                    jobId = json.optString("job_id"),
                    runId = json.optString("run_id").takeIf { it.isNotEmpty() },
                    eventsUrl = json.optString("events_url").takeIf { it.isNotEmpty() },
                    status = json.optString("status", "queued"),
                    created = json.optBoolean("created", false),
                )
            }
        }
    }

    suspend fun status(jobId: String): AppResult<String> {
        val active = transport ?: return AppResult.Failure(AppError("REMOTE_UNAVAILABLE", "بکاند در دسترس نیست."))
        return when (val response = active.execute(ApiRequest("GET", "/api/v1/research/jobs/$jobId"))) {
            is AppResult.Failure -> response
            is AppResult.Success -> parse(response.value.statusCode, response.value.bodyJson) { json ->
                json.optString("state", json.optString("job_status", "pending"))
            }
        }
    }

    suspend fun result(jobId: String): AppResult<SearchResultUi> {
        val active = transport ?: return AppResult.Failure(AppError("REMOTE_UNAVAILABLE", "بکاند در دسترس نیست."))
        return when (val response = active.execute(ApiRequest("GET", "/api/v1/research/jobs/$jobId/result"))) {
            is AppResult.Failure -> response
            is AppResult.Success -> parse(response.value.statusCode, response.value.bodyJson) { json ->
                parseResult(json)
            }
        }
    }

    suspend fun cancel(jobId: String): AppResult<String> {
        val active = transport ?: return AppResult.Failure(AppError("REMOTE_UNAVAILABLE", "بکاند در دسترس نیست."))
        return when (
            val response = active.execute(
                ApiRequest(
                    method = "POST",
                    path = "/api/v1/research/jobs/$jobId/cancel",
                    headers = mapOf("Idempotency-Key" to "cancel-$jobId"),
                ),
            )
        ) {
            is AppResult.Failure -> response
            is AppResult.Success -> parse(response.value.statusCode, response.value.bodyJson) { json ->
                json.optString("state", "cancelled")
            }
        }
    }

    suspend fun events(runId: String, lastEventId: String? = null): AppResult<SseBatch> {
        val active = transport ?: return AppResult.Failure(AppError("REMOTE_UNAVAILABLE", "بکاند در دسترس نیست."))
        val headers = lastEventId?.let { mapOf("Last-Event-ID" to it) } ?: emptyMap()
        return when (
            val response = active.execute(
                ApiRequest("GET", "/api/v1/agent/runs/$runId/events", headers = headers),
            )
        ) {
            is AppResult.Failure -> response
            is AppResult.Success -> {
                if (response.value.statusCode >= 400) {
                    AppResult.Failure(errorFrom(response.value.statusCode, response.value.bodyJson))
                } else {
                    AppResult.Success(parseSse(response.value.bodyJson.orEmpty()))
                }
            }
        }
    }

    private fun <T> parse(statusCode: Int, body: String?, mapper: (JSONObject) -> T): AppResult<T> {
        if (statusCode in 200..299) {
            return try {
                AppResult.Success(mapper(JSONObject(body ?: "{}")))
            } catch (_: Exception) {
                AppResult.Failure(AppError("INVALID_RESPONSE", "پاسخ سرور خوانا نبود.", retryable = true))
            }
        }
        return AppResult.Failure(errorFrom(statusCode, body))
    }

    private fun errorFrom(statusCode: Int, body: String?): AppError = try {
        val err = JSONObject(body ?: "{}").optJSONObject("error")
        AppError(
            code = err?.optString("code", "HTTP_$statusCode") ?: "HTTP_$statusCode",
            message = err?.optString("message", "درخواست ناموفق بود.") ?: "درخواست ناموفق بود.",
            retryable = err?.optBoolean("retryable", statusCode >= 500) ?: (statusCode >= 500),
        )
    } catch (_: Exception) {
        AppError("HTTP_$statusCode", "درخواست ناموفق بود.", retryable = statusCode >= 500)
    }

    companion object {
        fun parseSse(raw: String): SseBatch {
            val out = mutableListOf<ProgressUi>()
            var dataLine: String? = null
            var eventType: String? = null
            var lastId: String? = null
            fun flush() {
                val payload = dataLine
                if (payload != null && (eventType == "run.progress" || eventType == null)) {
                    try {
                        val json = JSONObject(payload)
                        val data = json.optJSONObject("data") ?: json
                        val stage = data.optString("stage", json.optString("type", ""))
                        if (stage.isNotEmpty()) {
                            out += ProgressUi(stage = stage, detail = data.optString("detail", ""))
                        }
                    } catch (_: Exception) {
                        // Ignore malformed/non-JSON SSE frames safely.
                    }
                }
                dataLine = null
                eventType = null
            }
            raw.lineSequence().forEach { line ->
                when {
                    line.startsWith("id:") -> lastId = line.substringAfter("id:").trim().takeIf { it.isNotEmpty() }
                    line.startsWith("event:") -> eventType = line.substringAfter("event:").trim()
                    line.startsWith("data:") -> dataLine = line.substringAfter("data:").trim()
                    line.isBlank() -> flush()
                }
            }
            flush()
            return SseBatch(out, lastId)
        }

        fun parseSseProgress(raw: String): List<ProgressUi> = parseSse(raw).progress

        fun parseResult(json: JSONObject): SearchResultUi {
            val result = json.optJSONObject("result") ?: JSONObject()
            val citations = mutableListOf<CitationUi>()
            val citationsArr = result.optJSONArray("citations")
            if (citationsArr != null) {
                for (i in 0 until citationsArr.length()) {
                    val c = citationsArr.optJSONObject(i) ?: continue
                    citations += CitationUi(
                        citationId = c.optString("citation_id"),
                        sourceUrl = c.optString("source_url"),
                        title = c.optString("title"),
                        observedAt = c.optString("observed_at"),
                        evidenceId = c.optString("evidence_id"),
                        domain = c.optString("domain"),
                    )
                }
            }
            val sources = mutableListOf<SourceUi>()
            val sourcesArr = json.optJSONArray("sources") ?: result.optJSONArray("sources")
            if (sourcesArr != null) {
                for (i in 0 until sourcesArr.length()) {
                    val s = sourcesArr.optJSONObject(i) ?: continue
                    sources += SourceUi(
                        url = s.optString("url"),
                        title = s.optString("title"),
                        domain = s.optString("domain"),
                        retrievedAt = s.optString("retrieved_at").takeIf { it.isNotEmpty() },
                    )
                }
            }
            val warnings = mutableListOf<WarningUi>()
            val warnArr = json.optJSONArray("warnings") ?: result.optJSONArray("warnings")
            if (warnArr != null) {
                for (i in 0 until warnArr.length()) {
                    val w = warnArr.optJSONObject(i) ?: continue
                    warnings += WarningUi(w.optString("code"), w.optString("message"))
                }
            }
            val findings = mutableListOf<String>()
            val findingsArr = result.optJSONArray("key_findings")
            if (findingsArr != null) {
                for (i in 0 until findingsArr.length()) findings += findingsArr.optString(i)
            }
            return SearchResultUi(
                answer = result.optString("answer"),
                keyFindings = findings,
                citations = citations,
                sources = sources,
                warnings = warnings,
                partial = json.optBoolean("partial", result.optBoolean("partial", false)),
                status = json.optString("state", result.optString("status", "succeeded")),
                observedAt = result.optString("observed_at"),
            )
        }
    }
}
