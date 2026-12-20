package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeTransport(
    private val responder: (ApiRequest) -> AppResult<ApiResponse>,
) : HamsafarApiTransport {
    val requests = mutableListOf<ApiRequest>()

    override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
        requests += request
        return responder(request)
    }
}

class BackendChatCompletionProviderTest {

    @Test
    fun `complete starts run polls and reads assistant message`() = runBlocking {
        val transport = FakeTransport { request ->
            when {
                request.method == "POST" && request.path == "/api/v1/agent/runs" ->
                    AppResult.Success(
                        ApiResponse(
                            202,
                            """{"run_id":"run-1","id":"run-1","conversation_id":"conv-1","status":"queued"}""",
                        ),
                    )
                request.method == "GET" && request.path == "/api/v1/agent/runs/run-1" ->
                    AppResult.Success(ApiResponse(200, """{"id":"run-1","status":"completed"}"""))
                request.path == "/api/v1/conversations/conv-1/messages?limit=100" ->
                    AppResult.Success(
                        ApiResponse(
                            200,
                            """{"items":[{"role":"user","content":"hi"},{"role":"assistant","content":"answer"}]}""",
                        ),
                    )
                else -> error("unexpected request ${request.method} ${request.path}")
            }
        }
        val provider = BackendChatCompletionProvider(transport, sleeper = {})
        val outcome = provider.complete(
            ChatCompletionRequest(
                messages = listOf(ChatProviderMessage(ChatRole.USER, "hi")),
                conversationId = "conv-1",
                clientMessageId = "client-1",
            ),
        )
        assertEquals(ChatCompletionOutcome.Success("answer"), outcome)

        val body = JSONObject(transport.requests.first().bodyJson!!)
        assertEquals("hi", body.getJSONObject("message").getString("text"))
        assertEquals("conv-1", body.getString("conversation_id"))
        assertEquals("client-1", body.getString("client_message_id"))
        assertEquals("client-1", transport.requests.first().headers["Idempotency-Key"])
        assertTrue(transport.requests.first().headers.containsKey("Content-Type"))
    }

    @Test
    fun `completed run reads the assistant reply after its trigger message`() = runBlocking {
        val transport = FakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(
                        ApiResponse(
                            202,
                            """{"run_id":"run-2","conversation_id":"conv-2","user_message_id":"msg-user-2"}""",
                        ),
                    )
                request.path == "/api/v1/agent/runs/run-2" ->
                    AppResult.Success(ApiResponse(200, """{"id":"run-2","status":"completed"}"""))
                else -> AppResult.Success(
                    ApiResponse(
                        200,
                        """{"items":[
                            {"id":"msg-user-1","role":"user","content":"first"},
                            {"id":"msg-assistant-1","role":"assistant","content":"old answer"},
                            {"id":"msg-user-2","role":"user","content":"second"},
                            {"id":"msg-assistant-2","role":"assistant","content":"new answer"}
                        ]}""",
                    ),
                )
            }
        }
        val provider = BackendChatCompletionProvider(transport, sleeper = {})
        val outcome = provider.complete(
            ChatCompletionRequest(
                messages = listOf(ChatProviderMessage(ChatRole.USER, "second")),
                conversationId = "conv-2",
            ),
        )
        assertEquals(ChatCompletionOutcome.Success("new answer"), outcome)
    }

    @Test
    fun `transport authentication failure is not reported as a network failure`() = runBlocking {
        val transport = FakeTransport {
            AppResult.Failure(AppError(code = "UNAUTHENTICATED", message = "Sign in required."))
        }
        val provider = BackendChatCompletionProvider(transport, sleeper = {})
        val outcome = provider.complete(
            ChatCompletionRequest(messages = listOf(ChatProviderMessage(ChatRole.USER, "hi"))),
        )
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.Unauthorized), outcome)
    }

    @Test
    fun `stream surfaces terminal run failure safely`() = runBlocking {
        val transport = FakeTransport { request ->
            when (request.method) {
                "POST" -> AppResult.Success(
                    ApiResponse(202, """{"id":"run-2","conversation_id":"conv-2","status":"queued"}"""),
                )
                else -> AppResult.Success(ApiResponse(200, """{"id":"run-2","status":"timed_out"}"""))
            }
        }
        val provider = BackendChatCompletionProvider(transport, sleeper = {})
        val events = provider.stream(
            ChatCompletionRequest(messages = listOf(ChatProviderMessage(ChatRole.USER, "hi"))),
        ).toList()
        assertEquals(listOf(ChatStreamEvent.Failed(ChatProviderError.RunFailed("timed_out"))), events)
    }

    @Test
    fun `unauthorized response maps to provider unauthorized`() = runBlocking {
        val transport = FakeTransport {
            AppResult.Success(ApiResponse(401, """{"error":{"code":"UNAUTHENTICATED"}}"""))
        }
        val provider = BackendChatCompletionProvider(transport, sleeper = {})
        val outcome = provider.complete(
            ChatCompletionRequest(messages = listOf(ChatProviderMessage(ChatRole.USER, "hi"))),
        )
        assertEquals(ChatCompletionOutcome.Failure(ChatProviderError.Unauthorized), outcome)
    }
}
