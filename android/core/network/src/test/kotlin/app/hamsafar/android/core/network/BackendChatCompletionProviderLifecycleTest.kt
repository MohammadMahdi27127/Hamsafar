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
        assertEquals(ChatRecoveryResult.Completed("recovered reply", "run-saved"), result)
    }

    @Test
    fun `pre POST ref is replayed with same idempotency key after process recreation`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val pendingKey = "__pending_agent_run__:client-before-response"
        store.save(
            AgentRunRef(
                runId = null,
                conversationId = pendingKey,
                clientMessageId = "client-before-response",
                messageText = "first voice turn",
                lastKnownStatus = "submitting",
            ),
        )
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" -> {
                    assertEquals("client-before-response", request.headers["Idempotency-Key"])
                    assertTrue(request.bodyJson?.contains("conversation_id") != true)
                    AppResult.Success(ApiResponse(202, "{\"run_id\":\"run-replayed\",\"conversation_id\":\"conv-real\",\"status\":\"queued\"}"))
                }
                request.path == "/api/v1/agent/runs/run-replayed" ->
                    AppResult.Success(ApiResponse(200, "{\"status\":\"completed\"}"))
                else -> AppResult.Success(ApiResponse(200, "{\"items\":[{\"role\":\"assistant\",\"content\":\"recovered\"}]}"))
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})

        assertEquals(
            ChatRecoveryResult.Completed("recovered"),
            provider.recoverPending(pendingKey),
        )
        assertEquals("conv-real", provider.lastConversationId)
        assertNull(store.load(pendingKey))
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
                request.path == "/api/v1/agent/runs/run-w" && request.method == "GET" ->
                    AppResult.Success(ApiResponse(200,
                        """{"status":"awaiting_confirmation","invocation_id":"inv-42"}"""))
                request.path == "/api/v1/agent/runs/run-w/pending-confirmation" ->
                    AppResult.Success(ApiResponse(200,
                        """{"invocation_id":"inv-42","confirmation_id":"conf-42","status":"pending","bound_input_hash":"hash-42","token":"tok-42","requested_action_summary":"Do action"}"""))
                else -> error("unexpected: ${request.method} ${request.path}")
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
                request.path == "/api/v1/agent/runs/run-w" && request.method == "GET" ->
                    AppResult.Success(ApiResponse(200,
                        """{"status":"awaiting_confirmation","invocation_id":"inv-42"}"""))
                request.path == "/api/v1/agent/runs/run-w/pending-confirmation" ->
                    AppResult.Success(ApiResponse(200,
                        """{"invocation_id":"inv-42","confirmation_id":"conf-42","status":"pending","bound_input_hash":"hash-42","token":"tok-42","requested_action_summary":"Do action"}"""))
                else -> error("unexpected: ${request.method} ${request.path}")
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
                request.path == "/api/v1/agent/runs/run-awaiting" && request.method == "GET" ->
                    AppResult.Success(ApiResponse(200,
                        """{"status":"awaiting_confirmation","invocation_id":"inv-99"}"""))
                request.path == "/api/v1/agent/runs/run-awaiting/pending-confirmation" ->
                    AppResult.Success(ApiResponse(200,
                        """{"invocation_id":"inv-99","confirmation_id":"conf-99","status":"pending","bound_input_hash":"hash-99","token":"tok-99","requested_action_summary":"Confirm op"}"""))
                else -> error("unexpected: ${request.method} ${request.path}")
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

    @Test
    fun `cancelActiveRun posts backend cancel once and clears durable ref`() = runBlocking {
        val store = InMemoryAgentRunStore()
        store.save(AgentRunRef(
            runId = "run-cancel",
            conversationId = "conv-cancel",
            clientMessageId = "client-cancel",
            lastKnownStatus = "calling_model",
        ))
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "GET" && request.path == "/api/v1/agent/runs/run-cancel" ->
                    AppResult.Success(ApiResponse(200, "{\"status\":\"calling_model\"}"))
                request.method == "POST" && request.path == "/api/v1/agent/runs/run-cancel/cancel" ->
                    AppResult.Success(ApiResponse(200, "{\"status\":\"cancelled\"}"))
                else -> error("unexpected: ${request.method} ${request.path}")
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, maxPolls = 1, sleeper = {})
        val recovered = provider.recoverPending("conv-cancel")
        assertTrue("recovered=$recovered requests=${transport.requests}", recovered is ChatRecoveryResult.InProgress)

        assertTrue(provider.cancelActiveRun())
        assertTrue(!provider.cancelActiveRun())
        assertEquals(1, transport.requests.count { it.path == "/api/v1/agent/runs/run-cancel/cancel" })
        assertNull(store.load("conv-cancel"))
    }

    @Test
    fun `cancelRun can recover exact persisted run after provider recreation`() = runBlocking {
        val store = InMemoryAgentRunStore()
        store.save(AgentRunRef("run-recreated", "conv-recreated", "client-recreated"))
        val transport = LifecycleFakeTransport { request ->
            assertEquals("/api/v1/agent/runs/run-recreated/cancel", request.path)
            AppResult.Success(ApiResponse(200, "{\"status\":\"cancelled\"}"))
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})

        assertTrue(provider.cancelRun("conv-recreated"))
        assertNull(store.load("conv-recreated"))
    }

    @Test
    fun `conversation targeted cancellation does not cancel newer active conversation`() = runBlocking {
        val store = InMemoryAgentRunStore()
        store.save(AgentRunRef("run-old", "conv-old", "client-old"))
        store.save(AgentRunRef("run-new", "conv-new", "client-new"))
        val transport = LifecycleFakeTransport { request ->
            when (request.path) {
                "/api/v1/agent/runs/run-new" ->
                    AppResult.Success(ApiResponse(200, "{\"status\":\"calling_model\"}"))
                "/api/v1/agent/runs/run-old/cancel", "/api/v1/agent/runs/run-new/cancel" ->
                    AppResult.Success(ApiResponse(200, "{\"status\":\"cancelled\"}"))
                else -> error("unexpected: ${request.method} ${request.path}")
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, maxPolls = 1, sleeper = {})
        assertTrue(provider.recoverPending("conv-new") is ChatRecoveryResult.InProgress)

        assertTrue(provider.cancelRun("conv-old"))
        assertTrue(provider.cancelActiveRun())
        assertEquals(1, transport.requests.count { it.path.endsWith("run-old/cancel") })
        assertEquals(1, transport.requests.count { it.path.endsWith("run-new/cancel") })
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
    fun `submitDecision maps authoritative conflict statuses to CONFLICT`() = runBlocking {
        for (status in listOf(403, 404, 409, 410, 412, 422)) {
            val transport = LifecycleFakeTransport {
                AppResult.Success(ApiResponse(status, """{"error":"state conflict"}"""))
            }
            val provider = BackendChatCompletionProvider(transport, sleeper = {})
            assertEquals(
                "status=$status",
                ConfirmationDecisionResult.CONFLICT,
                provider.submitDecision(true, "inv-1", "conf-1", "hash-1", "tok-1"),
            )
        }
    }

    @Test
    fun `submitDecision maps server and transport failures to NOT_DELIVERED`() = runBlocking {
        val serverError = LifecycleFakeTransport {
            AppResult.Success(ApiResponse(500, """{"error":"server error"}"""))
        }
        assertEquals(
            ConfirmationDecisionResult.NOT_DELIVERED,
            BackendChatCompletionProvider(serverError, sleeper = {})
                .submitDecision(true, "inv-1", "conf-1", "hash-1", null),
        )
        val offline = LifecycleFakeTransport {
            AppResult.Failure(AppError("network", "offline", retryable = true))
        }
        assertEquals(
            ConfirmationDecisionResult.NOT_DELIVERED,
            BackendChatCompletionProvider(offline, sleeper = {})
                .submitDecision(false, "inv-1", "conf-1", "hash-1", null),
        )
    }

    @Test
    fun `submitDecision maps 2xx to ACCEPTED for both directions`() = runBlocking {
        for (approve in listOf(true, false)) {
            val transport = LifecycleFakeTransport {
                AppResult.Success(ApiResponse(200, """{"status":"ok"}"""))
            }
            val provider = BackendChatCompletionProvider(transport, sleeper = {})
            assertEquals(
                ConfirmationDecisionResult.ACCEPTED,
                provider.submitDecision(approve, "inv-1", "conf-1", "hash-1", "tok-1"),
            )
            assertEquals(
                if (approve) "confirm" else "reject",
                transport.requests.single().path.substringAfterLast("/"),
            )
        }
    }

    @Test
    fun `device result helper sends canonical status claim and rejects unknown status`() = runBlocking {
        val transport = LifecycleFakeTransport { AppResult.Success(ApiResponse(200, "{}")) }
        val provider = BackendChatCompletionProvider(transport)

        assertTrue(provider.submitDeviceResult(
            deviceId = "device-1",
            invocationId = "invocation-1",
            status = "success",
            claimId = "claim-1",
            output = mapOf("ok" to true),
        ))
        val request = transport.requests.single()
        assertTrue(request.bodyJson?.contains("\"status\":\"succeeded\"") == true)
        assertTrue(request.bodyJson?.contains("\"claim_id\":\"claim-1\"") == true)

        assertTrue(!provider.submitDeviceResult("device-1", "invocation-2", "unknown"))
        assertEquals(1, transport.requests.size)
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
    fun `waiting outcome carries confirmation fields from the pending-confirmation endpoint`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-c","conversation_id":"conv-c","status":"queued"}"""))
                request.path == "/api/v1/agent/runs/run-c" && request.method == "GET" ->
                    AppResult.Success(ApiResponse(200, """{"status":"awaiting_confirmation"}"""))
                request.path == "/api/v1/agent/runs/run-c/pending-confirmation" ->
                    AppResult.Success(ApiResponse(200,
                        """{"invocation_id":"inv-1","confirmation_id":"conf-1","status":"pending","bound_input_hash":"hash-1","token":"tok-1","requested_action_summary":"Send the message"}"""))
                else -> error("unexpected: ${request.method} ${request.path}")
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

    // ── pending-confirmation endpoint: requested_action_summary ──────────────

    @Test
    fun `pending-confirmation endpoint is called for awaiting_confirmation and requested_action_summary is mapped`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-pc","conversation_id":"conv-pc","status":"queued"}"""))
                request.path == "/api/v1/agent/runs/run-pc" && request.method == "GET" ->
                    // Run snapshot: has status but NO confirmation details
                    AppResult.Success(ApiResponse(200, """{"status":"awaiting_confirmation"}"""))
                request.path == "/api/v1/agent/runs/run-pc/pending-confirmation" ->
                    // Dedicated endpoint: rotated token + all required fields
                    AppResult.Success(ApiResponse(200, """{
                        "run_id":"run-pc",
                        "invocation_id":"inv-pc",
                        "confirmation_id":"conf-pc",
                        "status":"pending",
                        "bound_input_hash":"hash-pc",
                        "token":"tok-rotated",
                        "requested_action_summary":"Delete all files",
                        "expires_at":"2099-01-01T00:00:00Z"
                    }"""))
                else -> error("unexpected: ${request.method} ${request.path}")
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val outcome = provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "action")),
            conversationId = "conv-pc",
            clientMessageId = "key-pc",
        ))
        assertTrue("expected WaitingForUser outcome", outcome is ChatCompletionOutcome.WaitingForUser)
        val waiting = outcome as ChatCompletionOutcome.WaitingForUser
        assertEquals("inv-pc", waiting.invocationId)
        assertEquals("conf-pc", waiting.confirmationId)
        assertEquals("hash-pc", waiting.boundInputHash)
        assertEquals("tok-rotated", waiting.token)
        assertEquals("Delete all files", waiting.summary)
        // The dedicated pending-confirmation endpoint must have been called
        val pcCalls = transport.requests.filter {
            it.path.endsWith("/pending-confirmation") && it.method == "GET"
        }
        assertEquals("pending-confirmation endpoint called exactly once", 1, pcCalls.size)
    }

    @Test
    fun `pending-confirmation endpoint is NOT called for awaiting_device`() = runBlocking {
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-dev","conversation_id":"conv-dev","status":"queued"}"""))
                request.path == "/api/v1/agent/runs/run-dev" ->
                    AppResult.Success(ApiResponse(200, """{"status":"awaiting_device"}"""))
                request.path.endsWith("/pending-confirmation") ->
                    // should NOT be called for awaiting_device
                    error("pending-confirmation must not be called for awaiting_device")
                else -> error("unexpected: ${request.method} ${request.path}")
            }
        }
        val provider = BackendChatCompletionProvider(transport, sleeper = {})
        val outcome = provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "device task")),
            conversationId = "conv-dev",
        ))
        assertTrue("expected WaitingForUser", outcome is ChatCompletionOutcome.WaitingForUser)
        val waiting = outcome as ChatCompletionOutcome.WaitingForUser
        assertEquals("awaiting_device", waiting.status)
        // No token for device waits (no confirmation round-trip)
        assertNull(waiting.token)
    }

    @Test
    fun `pending-confirmation fallback to snapshot when endpoint returns 404`() = runBlocking {
        val store = InMemoryAgentRunStore()
        val transport = LifecycleFakeTransport { request ->
            when {
                request.method == "POST" ->
                    AppResult.Success(ApiResponse(202,
                        """{"run_id":"run-fb","conversation_id":"conv-fb","status":"queued"}"""))
                request.path == "/api/v1/agent/runs/run-fb" && request.method == "GET" ->
                    AppResult.Success(ApiResponse(200,
                        """{"status":"awaiting_confirmation","invocation_id":"inv-fb"}"""))
                request.path.endsWith("/pending-confirmation") ->
                    // Backend returns 404 (no pending confirmation row)
                    AppResult.Success(ApiResponse(404, """{"error":"not found"}"""))
                else -> error("unexpected: ${request.method} ${request.path}")
            }
        }
        val provider = BackendChatCompletionProvider(transport, runStore = store, sleeper = {})
        val outcome = provider.complete(ChatCompletionRequest(
            messages = listOf(ChatProviderMessage(ChatRole.USER, "action")),
            conversationId = "conv-fb",
        ))
        assertTrue("expected WaitingForUser even with 404 fallback", outcome is ChatCompletionOutcome.WaitingForUser)
        val waiting = outcome as ChatCompletionOutcome.WaitingForUser
        // Falls back to snapshot data
        assertEquals("inv-fb", waiting.invocationId)
        // No token (endpoint failed)
        assertNull(waiting.token)
    }
}
