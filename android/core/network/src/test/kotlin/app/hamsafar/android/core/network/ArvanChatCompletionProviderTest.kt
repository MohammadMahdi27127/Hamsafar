package app.hamsafar.android.core.network

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Mocked-HTTP coverage for the temporary direct Arvan provider: request
 * serialization/URL/model, auth header presence (never its real value),
 * success/empty/malformed parsing, 401/403 (no retry), 429 Retry-After,
 * 5xx/network retry exhaustion, streaming deltas + [DONE], and safe errors.
 * Uses a fake key only; no real credential or network is involved.
 */
class ArvanChatCompletionProviderTest {

    private val successBody =
        """{"choices":[{"message":{"role":"assistant","content":"سلام"}}]}"""

    private val request = ChatCompletionRequest(
        listOf(
            ChatProviderMessage(ChatRole.SYSTEM, "sys"),
            ChatProviderMessage(ChatRole.USER, "hi"),
        ),
    )

    private fun defaultConfig(apiKey: String = "test-key") = ArvanDirectConfig(
        baseUrl = "https://api.arvancloudai.ir/v1",
        apiKey = apiKey,
        model = "Gemini-2.5-Flash",
    )

    private fun newProvider(
        server: ScriptedArvanServer,
        maxAttempts: Int = 3,
        delays: MutableList<Long> = mutableListOf(),
        config: ArvanDirectConfig = defaultConfig(),
    ): ArvanChatCompletionProvider = ArvanChatCompletionProvider(
        config = config,
        client = server.client(),
        maxAttempts = maxAttempts,
        sleeper = { delays += it },
        jitterMs = { 0L },
    )

    @Test
    fun `successful completion maps text and sends correct request`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(200, successBody)
        val provider = newProvider(server)

        val outcome = provider.complete(request)

        assertEquals(ChatCompletionOutcome.Success("سلام"), outcome)
        assertEquals(1, server.requests.size)
        val sent = server.requests.first()
        assertEquals("POST", sent.method)
        assertEquals("https://api.arvancloudai.ir/v1/chat/completions", sent.url)
        assertEquals("Bearer test-key", sent.headers["Authorization"])
        val payload = JSONObject(sent.body)
        assertEquals("Gemini-2.5-Flash", payload.getString("model"))
        assertFalse(payload.getBoolean("stream"))
        assertEquals(2, payload.getJSONArray("messages").length())
        assertEquals("user", payload.getJSONArray("messages").getJSONObject(1).getString("role"))
        assertEquals("hi", payload.getJSONArray("messages").getJSONObject(1).getString("content"))
    }

    @Test
    fun `empty choices maps to EmptyResponse`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(200, """{"choices":[]}""")
        val outcome = newProvider(server).complete(request)
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.EmptyResponse), outcome)
    }

    @Test
    fun `malformed body maps to MalformedResponse`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(200, "not-json")
        val outcome = newProvider(server).complete(request)
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.MalformedResponse), outcome)
    }

    @Test
    fun `401 is not retried`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(401, "{}")
        val delays = mutableListOf<Long>()
        val outcome = newProvider(server, delays = delays).complete(request)
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.Unauthorized), outcome)
        assertEquals(1, server.requests.size)
        assertTrue(delays.isEmpty())
    }

    @Test
    fun `403 is not retried`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(403, "{}")
        val outcome = newProvider(server).complete(request)
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.Forbidden), outcome)
        assertEquals(1, server.requests.size)
    }

    @Test
    fun `429 honors Retry-After then succeeds`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(429, "{}", retryAfter = "2")
        server.enqueueJson(200, successBody)
        val delays = mutableListOf<Long>()
        val outcome = newProvider(server, delays = delays).complete(request)
        assertEquals(ChatCompletionOutcome.Success("سلام"), outcome)
        assertEquals(2, server.requests.size)
        assertEquals(listOf(2_000L), delays)
    }

    @Test
    fun `429 exhausted maps to RateLimited`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(429, "{}", retryAfter = "0")
        server.enqueueJson(429, "{}", retryAfter = "0")
        val outcome = newProvider(server, maxAttempts = 2).complete(request)
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.RateLimited(0L)), outcome)
        assertEquals(2, server.requests.size)
    }

    @Test
    fun `5xx retries with backoff then succeeds`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(503, "{}")
        server.enqueueJson(200, successBody)
        val delays = mutableListOf<Long>()
        val outcome = newProvider(server, delays = delays).complete(request)
        assertEquals(ChatCompletionOutcome.Success("سلام"), outcome)
        assertEquals(2, server.requests.size)
        assertEquals(listOf(500L), delays)
    }

    @Test
    fun `5xx exhausted maps to ServerError`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(500, "{}")
        server.enqueueJson(500, "{}")
        val outcome = newProvider(server, maxAttempts = 2).complete(request)
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.ServerError(500)), outcome)
        assertEquals(2, server.requests.size)
    }

    @Test
    fun `transport failure retries then maps to NetworkError`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueIoFailure()
        server.enqueueIoFailure()
        val outcome = newProvider(server, maxAttempts = 2).complete(request)
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.NetworkError), outcome)
        assertEquals(2, server.requests.size)
    }

    @Test
    fun `blank key is not configured and sends nothing`() = runBlocking {
        val server = ScriptedArvanServer()
        val outcome = newProvider(server, config = defaultConfig(apiKey = "")).complete(request)
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.NotConfigured), outcome)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `non-https base url is not configured`() = runBlocking {
        val server = ScriptedArvanServer()
        val config = ArvanDirectConfig(
            baseUrl = "http://insecure.example/v1",
            apiKey = "test-key",
            model = "Gemini-2.5-Flash",
        )
        val outcome = newProvider(server, config = config).complete(request)
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.NotConfigured), outcome)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `stream parses deltas and done`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueSse(
            """
            : keep-alive
            data: {"choices":[{"delta":{"content":"سلام"}}]}
            data: {"choices":[{"delta":{"content":" دنیا"}}]}
            data: [DONE]
            """.trimIndent(),
        )
        val events = newProvider(server).stream(request).toList()
        assertEquals(
            listOf(
                ChatStreamEvent.Delta("سلام"),
                ChatStreamEvent.Delta(" دنیا"),
                ChatStreamEvent.Done,
            ),
            events,
        )
    }

    @Test
    fun `stream http error maps to safe failure`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueJson(401, "{}")
        val events = newProvider(server).stream(request).toList()
        assertEquals(listOf(ChatStreamEvent.Failed(ChatProviderError.Unauthorized)), events)
    }

    @Test
    fun `stream provider error event maps to stream error`() = runBlocking {
        val server = ScriptedArvanServer()
        server.enqueueSse("""data: {"error":{"message":"boom"}}""")
        val events = newProvider(server).stream(request).toList()
        assertEquals(listOf(ChatStreamEvent.Failed(ChatProviderError.ProviderStreamError)), events)
    }

    @Test
    fun `retry-after parses seconds and http date`() {
        assertEquals(3_000L, ArvanChatCompletionProvider.parseRetryAfter("3"))
        assertNull(ArvanChatCompletionProvider.parseRetryAfter("not-a-date"))
        assertNull(ArvanChatCompletionProvider.parseRetryAfter(null))
        val future = ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(60)
            .format(DateTimeFormatter.RFC_1123_DATE_TIME)
        val millis = ArvanChatCompletionProvider.parseRetryAfter(future)
        assertTrue(millis != null && millis in 55_000L..61_000L)
    }
}
