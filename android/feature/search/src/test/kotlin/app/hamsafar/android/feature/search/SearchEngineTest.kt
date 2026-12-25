package app.hamsafar.android.feature.search

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.network.ApiResponse
import app.hamsafar.android.core.network.HamsafarApiTransport
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeTransport(
    private val handler: (ApiRequest) -> AppResult<ApiResponse>,
) : HamsafarApiTransport {
    val requests = mutableListOf<ApiRequest>()
    override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
        requests += request
        return handler(request)
    }
}

class SearchEngineTest {

    private fun acceptedResponse(): String = JSONObject().apply {
        put("job_id", "job-1")
        put("run_id", "run-1")
        put("events_url", "/api/v1/agent/runs/run-1/events")
        put("status", "queued")
        put("created", true)
    }.toString()

    private fun resultResponse(partial: Boolean = false): String = JSONObject().apply {
        put("state", if (partial) "partially_succeeded" else "succeeded")
        put("partial", partial)
        put("warnings", JSONArray(listOf(JSONObject().put("code", "PARTIAL_RESULT").put("message", "محدودیت زمان"))))
        put("sources", JSONArray(listOf(JSONObject()
            .put("url", "https://digikala.com/p/1")
            .put("title", "Redmi Note 10")
            .put("domain", "digikala.com")
            .put("retrieved_at", "2026-12-25T10:00:00Z"))))
        put("result", JSONObject().apply {
            put("answer", "قیمت ۱۲۳۴۵۶ تومان است [C1]")
            put("status", "succeeded")
            put("observed_at", "2026-12-25T10:00:00Z")
            put("key_findings", JSONArray(listOf("قیمت ۱۲۳۴۵۶ تومان است [C1]")))
            put("citations", JSONArray(listOf(JSONObject()
                .put("citation_id", "C1")
                .put("source_url", "https://digikala.com/p/1")
                .put("title", "Redmi Note 10")
                .put("observed_at", "2026-12-25T10:00:00Z")
                .put("evidence_id", "E1")
                .put("domain", "digikala.com"))))
        })
    }.toString()

    @Test
    fun validatesSearchInputAndTargetedConstraints() {
        assertNotNull(SearchInputValidator.validate("   ", SearchMode.SEARCH, SearchConstraintsUi()))
        assertNull(SearchInputValidator.validate("قیمت گوشی", SearchMode.SEARCH, SearchConstraintsUi()))
        assertNotNull(SearchInputValidator.validate("test", SearchMode.DEEP, SearchConstraintsUi(), deepEnabled = false))
        assertNull(SearchInputValidator.validate("test", SearchMode.DEEP, SearchConstraintsUi(), deepEnabled = true))
        assertNotNull(SearchInputValidator.validate("test", SearchMode.TARGETED, SearchConstraintsUi()))
        assertNull(SearchInputValidator.validate(
            "test", SearchMode.TARGETED,
            SearchConstraintsUi(allowedDomains = listOf("digikala.com")),
        ))
        assertNotNull(SearchInputValidator.validate(
            "test", SearchMode.TARGETED,
            SearchConstraintsUi(allowedDomains = listOf("bad domain")),
        ))
        assertTrue(SafeLinks.isAllowedExternalUrl("https://digikala.com/p/1"))
        assertFalse(SafeLinks.isAllowedExternalUrl("javascript:alert(1)"))
        assertFalse(SafeLinks.isAllowedExternalUrl("file:///etc/passwd"))
        assertEquals("digikala.com", SafeLinks.hostOf("www.digikala.com"))
        assertEquals("درک پرسش", SearchStateMachine.stageLabel("query.understood"))
        assertTrue(SearchStateMachine.isTerminal("partially_succeeded"))
        assertFalse(SearchStateMachine.isTerminal("running"))
    }

    @Test
    fun repositorySubmitsWithIdempotencyKeyAndParsesResultAndSse() = runBlocking {
        val transport = FakeTransport { req ->
            val body = when (req.path) {
                "/api/v1/research/jobs" -> acceptedResponse()
                "/api/v1/research/jobs/job-1/result" -> resultResponse()
                "/api/v1/agent/runs/run-1/events" ->
                    "id: 1\nevent: run.progress\ndata: {\"data\":{\"stage\":\"query.understood\"}}\n\n" +
                    "id: 2\nevent: run.completed\ndata: {\"data\":{\"stage\":\"research.completed\"}}\n\n"
                else -> "{}"
            }
            AppResult.Success(ApiResponse(202, body))
        }
        val repo = SearchRepository(transport)
        val submission = (repo.submit("قیمت", SearchMode.TARGETED,
            SearchConstraintsUi(allowedDomains = listOf("digikala.com"), exactMatch = true),
            idempotencyKey = "k-1")) as AppResult.Success
        assertEquals("job-1", submission.value.jobId)
        val post = transport.requests.first()
        assertEquals("POST", post.method)
        assertEquals("k-1", post.headers["Idempotency-Key"])
        val sent = JSONObject(post.bodyJson!!)
        assertEquals("targeted_search", sent.getString("mode"))
        assertEquals("digikala.com", sent.getJSONObject("constraints").getJSONArray("allowed_domains").getString(0))
        assertTrue(sent.getJSONObject("constraints").getBoolean("exact_match"))

        val result = (repo.result("job-1")) as AppResult.Success
        assertEquals("قیمت ۱۲۳۴۵۶ تومان است [C1]", result.value.answer)
        assertEquals(1, result.value.citations.size)
        assertEquals("digikala.com", result.value.citations.first().domain)
        val sse = (repo.events("run-1")) as AppResult.Success
        assertEquals("2", sse.value.lastEventId)
        assertEquals(listOf("query.understood"), sse.value.progress.map { it.stage })
    }

    @Test
    fun controllerDrivesSubmitProgressCompletionCancellationAndOffline() = runBlocking {
        var terminal = "running"
        val transport = FakeTransport { req ->
            val resp = when {
                req.path == "/api/v1/research/jobs" && req.method == "POST" -> acceptedResponse()
                req.path == "/api/v1/research/jobs/job-1/cancel" -> "{\"state\":\"cancelled\"}"
                req.path == "/api/v1/research/jobs/job-1" -> "{\"state\":\"$terminal\",\"job_status\":\"$terminal\"}"
                req.path == "/api/v1/research/jobs/job-1/result" ->
                    resultResponse(terminal == "partially_succeeded")
                req.path == "/api/v1/agent/runs/run-1/events" -> {
                    "id: 1\nevent: run.progress\ndata: {\"data\":{\"stage\":\"query.understood\"}}\n\n" +
                    "id: 2\nevent: run.completed\ndata: {\"data\":{\"stage\":\"research.completed\"}}\n\n"
                }
                else -> "{}"
            }
            AppResult.Success(ApiResponse(200, resp))
        }
        val controller = SearchController(
            repository = SearchRepository(transport),
            deepEnabled = true,
            pollIntervalMs = 0L,
            maxPolls = 3,
            sleeper = {},
        )
        controller.updateQuery("قیمت Redmi Note 10")
        controller.updateMode(SearchMode.SEARCH)
        controller.submit()
        assertTrue(controller.state.value is SearchUiState.PartialResult)

        terminal = "succeeded"
        controller.submit()
        val completed = controller.state.value as SearchUiState.Completed
        assertEquals("قیمت ۱۲۳۴۵۶ تومان است [C1]", completed.result.answer)
        assertTrue(completed.result.citations.isNotEmpty())

        terminal = "partially_succeeded"
        controller.submit()
        assertTrue(controller.state.value is SearchUiState.PartialResult)

        terminal = "cancelled"
        controller.submit()
        assertTrue(controller.state.value is SearchUiState.Cancelled)

        val offlineController = SearchController(
            repository = SearchRepository(FakeTransport {
                AppResult.Failure(AppError("NETWORK_ERROR", "خطا در شبکه NETWORK", true))
            }),
            pollIntervalMs = 0L,
            maxPolls = 2,
            sleeper = {},
        )
        offlineController.updateQuery("test")
        offlineController.submit()
        assertTrue(offlineController.state.value is SearchUiState.Offline)
    }

    @Test
    fun repositoryPropagatesValidationAndIdempotencyErrors() = runBlocking {
        val repo = SearchRepository(FakeTransport {
            AppResult.Success(ApiResponse(409, "{\"error\":{\"code\":\"IDEMPOTENCY_KEY_REUSED\",\"message\":\"تکراری\",\"retryable\":false}}"))
        })
        val failure = repo.submit("test", SearchMode.SEARCH, SearchConstraintsUi()) as AppResult.Failure
        assertEquals("IDEMPOTENCY_KEY_REUSED", failure.error.code)
        assertFalse(failure.error.retryable)
    }
}
