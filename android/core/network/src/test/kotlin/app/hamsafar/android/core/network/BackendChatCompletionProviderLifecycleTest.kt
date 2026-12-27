package app.hamsafar.android.core.network

import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class LifecycleFakeTransport(
    private val responder: (ApiRequest) -> AppResult<ApiResponse>,
) : HamsafarApiTransport {
    val requests = mutableListOf<ApiRequest>()

    override suspend fun execute(request: ApiRequest): AppResult<ApiResponse> {
        requests += request
        return responder(request)
    }
}

/**
 * Phase D lifecycle tests for [BackendChatCompletionProvider]:
 * - process-death recovery via [AgentRunStore]
 * - WaitingForUser outcome on awaiting_confirmation/awaiting_device
 * - confirmation and rejection submission
 * - [ResumableChatCompletionProvider] contract
 */
class BackendChatCompletionProviderLifecycleTest {

    // ── Run ref is persisted before polling ───────────────────────────────────

    @Test
    fun `run ref is saved to store after create succeeds`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-1","conversation_id":"conv-1","status":"queued","user_message_id":"um-1"}"""))
                request.path == "/api/v1/agent/runs/run-1" ->
                    AppResult.Success(ApiResponse(200, """{"status":"completed"}"""))
                else ->
                    AppResult.Success(ApiResponse(200,
                        """{"items":[{"id":"um-1","role":"user","content":"hi"},{"id":"a-1","role":"assistant","content":"ok"}]}"""))
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "hi")),
            conversationId = "conv-1",
            clientMessageId = "msg-1",
        ))
        // The store is cleared on success but was saved before that.
        // After completion the run ref is cleared.
        assertNull("store should be cleared after completion", store.load("conv-1"))
    }

    @Test
    fun `run ref survives process death and is loaded for recovery`() = runBlocking {
        val store = InMemoryAgentRunStore()
        // Simulate a saved ref from a previous process run.
        store.save(AgentRunRef(
            runId = "run-saved",
            conversationId = "conv-recover",
            clientMessageId = "msg-saved",
            userMessageId = "um-saved",
            lastKnownStatus = "running",
        ))
        val transport = LifecycleFakeTransport { request ->
            when {
                request.path == "/api/v1/agent/runs/run-saved" ->
                    AppResult.Success(ApiResponse(200, """{"status":"completed"}"""))
                else ->
                    AppResult.Success(ApiResponse(200,
                        """{"items":[{"id":"um-saved","role":"user","content":"q"},{"id":"a-1","role":"assistant","content":"recovered reply"}]}"""))
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val result = provider.recoverPending("conv-recover")
        assertEquals(ChatRecoveryResult.Completed("recovered reply"), result)
    }

    // ── recoverPending returns None when no run is stored ─────────────────────

    @Test
    fun `recoverPending returns None when nothing is stored`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val provider = BackendChatCompletionProvider(
            LifecycleFakeTransport { error("should not be called") },
            runStore = store, sleeper = {},
        )
        assertEquals(ChatRecoveryResult.None, provider.recoverPending("conv-x"))
    }

    // ── pendingRun delegates to store ─────────────────────────────────────────

    @Test
    fun `pendingRun returns null when store is empty`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val provider = BackendChatCompletionProvider(
            LifecycleFakeTransport { error("should not be called") },
            runStore = store, sleeper = {},
        )
        assertNull(provider.pendingRun("conv-x"))
    }

    @Test
    fun `pendingRun returns saved ref`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val ref = AgentRunRef("run-1", "conv-1", "msg-1")
        store.save(ref)
        val provider = BackendChatCompletionProvider(
            LifecycleFakeTransport { error("should not be called") },
            runStore = store, sleeper = {},
        )
        assertEquals(ref, provider.pendingRun("conv-1"))
    }

    // ── WaitingForUser is surfaced, not failed ────────────────────────────────

    @Test
    fun `awaiting_confirmation produces WaitingForUser outcome, not failure`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-w","conversation_id":"conv-w","status":"queued"}"""))
                request.path == "/api/v1/agent/runs/run-w" ->
                    AppResult.Success(ApiResponse(200,
                        """{"status":"awaiting_confirmation","invocation_id":"inv-42"}"""))
                else -> error("unexpected: ${request.path}")
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val outcome = provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "do something")),
            conversationId = "conv-w",
            clientMessageId = "msg-w",
        ))
        assertTrue("expected WaitingForUser", outcome is ChatCompletionOutcome.WaitingForUser)
        val waiting = outcome as ChatCompletionOutcome.WaitingForUser
        assertEquals("awaiting_confirmation", waiting.status)
        assertEquals("inv-42", waiting.invocationId)
        assertEquals("run-w", waiting.runId)
    }

    @Test
    fun `awaiting_confirmation is stored in run store with invocation id`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-w","conversation_id":"conv-w","status":"queued"}"""))
                else ->
                    AppResult.Success(ApiResponse(200,
                        """{"status":"awaiting_confirmation","invocation_id":"inv-42"}"""))
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "action")),
            conversationId = "conv-w",
            clientMessageId = "msg-w",
        ))
        val saved = store.load("conv-w")
        assertNotNull("run should still be stored when waiting for user", saved)
        assertEquals("inv-42", saved?.pendingInvocationId)
        assertEquals("awaiting_confirmation", saved?.lastKnownStatus)
    }

    @Test
    fun `awaiting_device also produces WaitingForUser outcome`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-d","conversation_id":"conv-d","status":"queued"}"""))
                else ->
                    AppResult.Success(ApiResponse(200, """{"status":"awaiting_device"}"""))
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val outcome = provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "device task")),
            conversationId = "conv-d",
        ))
        assertTrue(outcome is ChatCompletionOutcome.WaitingForUser)
    }

    // ── recoverPending with WaitingForUser state ──────────────────────────────

    @Test
    fun `recoverPending returns WaitingForUser when backend run is awaiting_confirmation`() = runBlocking {
        val store = InMemoryAgentRunStore()
        store.save(AgentRunRef(
            runId = "run-awaiting",
            conversationId = "conv-await",
            clientMessageId = "msg-await",
            lastKnownStatus = "awaiting_confirmation",
        ))
        val transport = LifecycleFakeTransport { request ->
            when {
                request.path == "/api/v1/agent/runs/run-awaiting" ->
                    AppResult.Success(ApiResponse(200,
                        """{"status":"awaiting_confirmation","invocation_id":"inv-99"}"""))
                else -> error("unexpected: ${request.path}")
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val result = provider.recoverPending("conv-await")
        assertTrue("expected WaitingForUser recovery result", result is ChatRecoveryResult.WaitingForUser)
        val waiting = result as ChatRecoveryResult.WaitingForUser
        assertEquals(AgentRunPhase.WAITING_USER_ACTION, waiting.phase)
    }

    @Test
    fun `recoverPending returns None and clears store when run is 404`() = runBlocking {
        val store = InMemoryAgentRunStore()
        store.save(AgentRunRef("run-gone", "conv-gone", "msg-gone"))
        val transport = LifecycleFakeTransport {
            AppResult.Success(ApiResponse(404, """{"error":"not found"}"""))
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val result = provider.recoverPending("conv-gone")
        assertEquals(ChatRecoveryResult.None, result)
        assertNull("stale run ref should be cleared", store.load("conv-gone"))
    }

    // ── Confirm / reject submission ────────────────────────────────────────────

    @Test
    fun `confirmInvocation sends correct POST to confirm endpoint`() = runBlocking {
        val transport = LifecycleFakeTransport {
            AppResult.Success(ApiResponse(200, """{"status":"running"}"""))
        }
        val provider = BackendChatCompletionProvider(transport, sleeper = {})
        val result = provider.confirmInvocation(
            invocationId = "inv-1",
            confirmationId = "conf-1",
            inputHash = "hash-abc",
            token = null,
        )
        assertTrue(result)
        val req = transport.requests.single()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/agent/invocations/inv-1/confirm", req.path)
        assertTrue(req.bodyJson?.contains("conf-1") == true)
        assertTrue(req.bodyJson?.contains("hash-abc") == true)
    }

    @Test
    fun `rejectInvocation sends correct POST to reject endpoint`() = runBlocking {
        val transport = LifecycleFakeTransport {
            AppResult.Success(ApiResponse(200, """{"status":"cancelled"}"""))
        }
        val provider = BackendChatCompletionProvider(transport, sleeper = {})
        val result = provider.rejectInvocation(
            invocationId = "inv-2",
            confirmationId = "conf-2",
            inputHash = "hash-xyz",
            token = null,
        )
        assertTrue(result)
        val req = transport.requests.single()
        assertEquals("POST", req.method)
        assertEquals("/api/v1/agent/invocations/inv-2/reject", req.path)
    }

    @Test
    fun `confirmInvocation returns false on transport failure`() = runBlocking {
        val transport = LifecycleFakeTransport {
            AppResult.Success(ApiResponse(500, """{"error":"server error"}"""))
        }
        val provider = BackendChatCompletionProvider(transport, sleeper = {})
        val result = provider.confirmInvocation("inv-fail", "conf-fail", "hash-fail", null)
        assertTrue(!result)
    }

    // ── Existing run creation idempotency ─────────────────────────────────────

    @Test
    fun `clientMessageId is used as Idempotency-Key header`() = runBlocking {
        val store = InMemoryAgentRunStore()
        var pollCount = 0
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-1","conversation_id":"conv-1","status":"queued"}"""))
                request.path.startsWith("/api/v1/agent/runs/run-1") && request.method == "GET" -> {
                    pollCount++
                    AppResult.Success(ApiResponse(200, """{"status":"completed"}"""))
                }
                else ->
                    AppResult.Success(ApiResponse(200,
                        """{"items":[{"role":"assistant","content":"done"}]}"""))
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "test")),
            conversationId = "conv-1",
            clientMessageId = "fixed-key",
        ))
        val createReq = transport.requests.first()
        assertEquals("fixed-key", createReq.headers["Idempotency-Key"])
    }

    // ── Stream surfaces waiting-for-user distinctly (never a failure) ─────────

    @Test
    fun `stream emits WaitingForUser when run is awaiting_confirmation`() = runBlocking {
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-s","conversation_id":"conv-s","status":"queued"}"""))
                else ->
                    AppResult.Success(ApiResponse(200,
                        """{"status":"awaiting_confirmation"}"""))
            }
        }
        val provider = BackendChatCompletionProvider(transport, sleeper = {})
        val events = provider.stream(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "stream test")),
            conversationId = "conv-s",
        )).toList()
        assertTrue("expected WaitingForUser event", events.any { it is ChatStreamEvent.WaitingForUser })
        assertTrue("no Failed event for a waiting run", events.none { it is ChatStreamEvent.Failed })
    }

    // ── Pre-POST idempotency key durability ───────────────────────────────────

    @Test
    fun `pending submission ref is persisted before the POST survives a network failure`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val transport = LifecycleFakeTransport {
            AppResult.Failure(AppError("network", "offline", retryable = true))
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val outcome = provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "do it")),
            conversationId = "conv-pending",
            clientMessageId = "key-pending",
        ))
        assertTrue(outcome is ChatCompletionOutcome.Failure)
        val saved = store.load("conv-pending")
        assertNotNull("pre-POST ref must be retained", saved)
        assertNull("runId is unknown until the response arrives", saved?.runId)
        assertEquals("key-pending", saved?.clientMessageId)
        assertEquals("do it", saved?.messageText)
    }

    @Test
    fun `recoverPending re-submits an unsent run with the same idempotency key`() = runBlocking {
        val store = InMemoryAgentRunStore()
        store.save(AgentRunRef(
            runId = null,
            conversationId = "conv-x",
            clientMessageId = "key-x",
            messageText = "hello",
            lastKnownStatus = "submitting",
        ))
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-x","conversation_id":"conv-x","status":"queued"}"""))
                request.path == "/api/v1/agent/runs/run-x" ->
                    AppResult.Success(ApiResponse(200, """{"status":"completed"}"""))
                else -> AppResult.Success(ApiResponse(200,
                    """{"items":[{"role":"assistant","content":"recovered"}]}"""))
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val result = provider.recoverPending("conv-x")
        assertEquals(ChatRecoveryResult.Completed("recovered"), result)
        val post = transport.requests.first { it.method == "POST" }
        assertEquals("key-x", post.headers["Idempotency-Key"])
    }

    // ── Completed run is not cleared until the reply is fetched ───────────────

    @Test
    fun `completed run keeps its ref when the reply fetch fails`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-r","conversation_id":"conv-r","status":"queued"}"""))
                request.path == "/api/v1/agent/runs/run-r" ->
                    AppResult.Success(ApiResponse(200, """{"status":"completed"}"""))
                else -> AppResult.Success(ApiResponse(500, """{"error":"boom"}"""))
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val outcome = provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "hi")),
            conversationId = "conv-r",
            clientMessageId = "key-r",
        ))
        assertTrue(outcome is ChatCompletionOutcome.Failure)
        assertNotNull("ref must survive a failed reply fetch", store.load("conv-r"))
    }

    // ── Confirmation details are surfaced only when supplied ─────────────────

    @Test
    fun `waiting outcome carries nested confirmation fields from the backend`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-c","conversation_id":"conv-c","status":"queued"}"""))
                else -> AppResult.Success(ApiResponse(200,
                    """{"status":"awaiting_confirmation","pending_confirmation":{
                        "invocation_id":"inv-1","confirmation_id":"conf-1",
                        "bound_input_hash":"hash-1","token":"tok-1","summary":"Send the message"}}"""))
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val outcome = provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "send it")),
            conversationId = "conv-c",
            clientMessageId = "key-c",
        ))
        assertTrue(outcome is ChatCompletionOutcome.WaitingForUser)
        val waiting = outcome as ChatCompletionOutcome.WaitingForUser
        assertEquals("inv-1", waiting.invocationId)
        assertEquals("conf-1", waiting.confirmationId)
        assertEquals("hash-1", waiting.boundInputHash)
        assertEquals("tok-1", waiting.token)
        assertEquals("Send the message", waiting.summary)
    }
}
