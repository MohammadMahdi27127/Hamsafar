package app.hamsafar.android

import app.hamsafar.android.core.network.AgentRunPhase
import app.hamsafar.android.core.network.AgentRunRef
import app.hamsafar.android.core.network.ChatRecoveryResult
import app.hamsafar.android.core.network.ResumableChatCompletionProvider
import app.hamsafar.android.core.network.ChatCompletionOutcome
import app.hamsafar.android.core.network.ChatCompletionProvider
import app.hamsafar.android.core.network.ChatCompletionRequest
import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRole
import app.hamsafar.android.core.network.ChatStreamEvent
import app.hamsafar.android.core.network.ConfirmationDecisionResult
import app.hamsafar.android.core.network.ConfirmationHandler
import app.hamsafar.android.core.network.InMemoryVoiceConversationStore
import app.hamsafar.android.core.network.InMemoryAccountScopedVoiceConversationStore
import app.hamsafar.android.feature.chat.ChatRepository
import app.hamsafar.android.feature.voice.VoiceConversationEvent
import app.hamsafar.android.feature.voice.VoiceConfirmationSubmission
import app.hamsafar.android.feature.voice.VoiceDecisionOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRepositoryVoiceGatewayTest {
    @Test fun transcriptUsesExistingRepositoryAndMapsStreamingEvents() = runBlocking {
        val provider = RecordingProvider(
            events = flowOf(ChatStreamEvent.Delta("Reply"), ChatStreamEvent.Done),
        )
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider))

        val events = gateway.streamResponse("recognized request").toList()

        assertEquals(
            listOf(ChatProviderMessage(ChatRole.USER, "recognized request")),
            provider.request?.messages,
        )
        assertEquals(
            listOf(VoiceConversationEvent.Delta("Reply"), VoiceConversationEvent.Completed),
            events,
        )
    }

    @Test fun consecutiveTurnsReuseServerConversationId() = runBlocking {
        val provider = RecordingProvider(
            events = flowOf(ChatStreamEvent.WaitingForUser(
                status = "awaiting_device",
                invocationId = "invocation-1",
                runId = "run-1",
                conversationId = "conversation-server",
            )),
        )
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider))
        gateway.streamResponse("turn one").toList()
        gateway.streamResponse("turn two").toList()

        assertEquals(2, provider.requests.size)
        assertEquals(null, provider.requests[0].conversationId)
        assertEquals("conversation-server", provider.requests[1].conversationId)
    }

    @Test fun conversationIdentitySurvivesGatewayRecreationThroughDurableStore() = runBlocking {
        val store = InMemoryVoiceConversationStore()
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_device",
                    invocationId = "invocation-persisted",
                    runId = "run-1",
                    conversationId = "conversation-persisted",
                    summary = "device action",
                ),
            ),
        )
        ChatRepositoryVoiceGateway(ChatRepository(provider), conversationStore = store)
            .streamResponse("first").toList()

        val secondProvider = RecordingProvider(events = flowOf(ChatStreamEvent.Done))
        val secondGateway = ChatRepositoryVoiceGateway(ChatRepository(secondProvider), conversationStore = store)
        secondGateway.streamResponse("second").toList()

        assertEquals("conversation-persisted", store.load())
        assertEquals("conversation-persisted", secondProvider.requests.single().conversationId)
    }

    @Test fun accountSwitchCannotReadAnotherAccountsVoiceConversation() = runBlocking {
        var owner: String? = "account-a"
        val store = InMemoryAccountScopedVoiceConversationStore { owner }
        val firstProvider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_device",
                    invocationId = "inv-a",
                    runId = "run-a",
                    conversationId = "conversation-a",
                ),
            ),
        )
        ChatRepositoryVoiceGateway(
            ChatRepository(firstProvider),
            store,
            ownerKeyProvider = { owner },
        ).streamResponse("account A").toList()

        owner = "account-b"
        val secondProvider = RecordingProvider(events = flowOf(ChatStreamEvent.Done))
        ChatRepositoryVoiceGateway(
            ChatRepository(secondProvider),
            store,
            ownerKeyProvider = { owner },
        ).streamResponse("account B").toList()
        assertEquals(null, secondProvider.requests.single().conversationId)

        owner = "account-a"
        val thirdProvider = RecordingProvider(events = flowOf(ChatStreamEvent.Done))
        ChatRepositoryVoiceGateway(
            ChatRepository(thirdProvider),
            store,
            ownerKeyProvider = { owner },
        ).streamResponse("account A again").toList()
        assertEquals("conversation-a", thirdProvider.requests.single().conversationId)
    }

    @Test fun accountSwitchInvalidatesLoadedConversationOnSameGateway() = runBlocking {
        var owner: String? = "account-a"
        val store = InMemoryAccountScopedVoiceConversationStore { owner }
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_device",
                    invocationId = "inv-a",
                    runId = "run-a",
                    conversationId = "conversation-a",
                ),
            ),
        )
        val gateway = ChatRepositoryVoiceGateway(
            ChatRepository(provider),
            conversationStore = store,
            ownerKeyProvider = { owner },
        )
        gateway.streamResponse("account A").toList()
        owner = "account-b"
        gateway.streamResponse("account B").toList()

        assertEquals(null, provider.requests[1].conversationId)
    }

    @Test fun accountSwitchDuringActiveStreamCancelsOldCallbacksAndFencesNewNamespace() = runBlocking {
        var owner: String? = "account-a"
        val store = InMemoryAccountScopedVoiceConversationStore { owner }
        val events = MutableSharedFlow<ChatStreamEvent>(extraBufferCapacity = 8)
        val requestStarted = CompletableDeferred<Unit>()
        val provider = RecordingProvider(events = events, requestStarted = requestStarted)
        val gateway = ChatRepositoryVoiceGateway(
            ChatRepository(provider),
            conversationStore = store,
            ownerKeyProvider = { owner },
        )

        val stream = launch { gateway.streamResponse("account A").toList() }
        requestStarted.await()
        owner = "account-b"
        gateway.onAccountScopeChanged(owner)
        events.emit(
            ChatStreamEvent.WaitingForUser(
                status = "awaiting_device",
                invocationId = "old-invocation",
                runId = "old-run",
                conversationId = "conversation-a",
            ),
        )
        stream.join()

        assertTrue(stream.isCancelled)
        assertEquals(null, store.loadForOwner("account-b"))
        assertEquals(null, store.loadForOwner("account-a"))

        val newProvider = RecordingProvider(events = flowOf(ChatStreamEvent.Done))
        val newGateway = ChatRepositoryVoiceGateway(
            ChatRepository(newProvider),
            conversationStore = store,
            ownerKeyProvider = { owner },
        )
        newGateway.streamResponse("account B").toList()
        assertEquals(null, newProvider.requests.single().conversationId)
    }

    @Test fun accountSwitchPreventsCancellationOfPreviousAccountRun() = runBlocking {
        var owner: String? = "account-a"
        val store = InMemoryAccountScopedVoiceConversationStore { owner }
        val provider = RecordingProvider(events = flowOf(ChatStreamEvent.Done), cancelResult = true)
        val gateway = ChatRepositoryVoiceGateway(
            ChatRepository(provider),
            conversationStore = store,
            ownerKeyProvider = { owner },
        )
        gateway.startNewConversation()
        owner = "account-b"
        gateway.onAccountScopeChanged(owner)

        assertFalse(gateway.cancelActiveTurn())
        assertEquals(0, provider.cancelCalls)
    }

    @Test fun explicitNewConversationClearsDurableIdentity() = runBlocking {
        val store = InMemoryVoiceConversationStore()
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_device",
                    invocationId = "invocation-old",
                    runId = "run-1",
                    conversationId = "conversation-old",
                ),
            ),
        )
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider), conversationStore = store)
        gateway.streamResponse("first").toList()
        gateway.startNewConversation()
        assertEquals(null, store.load())
        gateway.streamResponse("new conversation").toList()

        assertEquals(null, provider.requests[1].conversationId)
    }

    @Test fun awaitingDeviceContinuationReturnsFinalReplyFromSameRun() = runBlocking {
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_device",
                    invocationId = "invocation-device",
                    runId = "run-device",
                    conversationId = "conversation-device",
                ),
            ),
            recoveryResults = ArrayDeque(
                listOf(
                    ChatRecoveryResult.InProgress(AgentRunPhase.WAITING_USER_ACTION, "awaiting_device"),
                    ChatRecoveryResult.Completed("Device result was processed.", "run-device"),
                ),
            ),
        )
        val gateway = ChatRepositoryVoiceGateway(
            ChatRepository(provider),
            recoveryPollIntervalMs = 0,
            sleeper = {},
        )
        gateway.streamResponse("run device action").toList()

        assertEquals(
            VoiceDecisionOutcome.Reply("Device result was processed."),
            gateway.awaitOutcomeAfterDeviceAction(),
        )
        assertEquals(2, provider.recoveryCalls)
    }

    @Test fun longRunningDeviceActionRemainsRecoverableAfterLocalPollBudget() = runBlocking {
        val recoveries = ArrayDeque<ChatRecoveryResult>()
        recoveries.add(ChatRecoveryResult.InProgress(AgentRunPhase.WAITING_USER_ACTION, "awaiting_device"))
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_device",
                    invocationId = "invocation-long",
                    runId = "run-long",
                    conversationId = "conversation-long",
                ),
            ),
            recoveryResults = recoveries,
        )
        val gateway = ChatRepositoryVoiceGateway(
            ChatRepository(provider),
            recoveryPollIntervalMs = 0,
            maxRecoveryPolls = 1,
            sleeper = {},
        )
        gateway.streamResponse("long device action").toList()

        assertEquals(
            VoiceDecisionOutcome.InProgress("The device operation result is still pending."),
            gateway.awaitOutcomeAfterDeviceAction(),
        )
        recoveries.add(ChatRecoveryResult.Completed("finally complete", "run-long"))
        assertEquals(VoiceDecisionOutcome.Reply("finally complete"), gateway.awaitOutcomeAfterDeviceAction())
    }

    @Test fun cancelActiveTurnDelegatesToCentralAgentProvider() = runBlocking {
        val provider = RecordingProvider(events = flowOf(ChatStreamEvent.Done), cancelResult = true)
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider))

        assertTrue(gateway.cancelActiveTurn())
        assertEquals(1, provider.cancelCalls)
    }

    @Test fun cancellationTargetsThePersistedVoiceConversation() = runBlocking {
        val ownerStore = InMemoryVoiceConversationStore("conversation-target")
        val provider = RecordingProvider(events = flowOf(ChatStreamEvent.Done), cancelResult = true)
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider), ownerStore)

        assertTrue(gateway.cancelActiveTurn())
        assertEquals("conversation-target", provider.cancelConversationId)
    }

    @Test fun confirmationResolutionKeepsInvocationAndPayloadBinding() = runBlocking {
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_confirmation",
                    invocationId = "invocation-42",
                    runId = "run-8",
                    conversationId = "conversation-3",
                    confirmationId = "confirmation-5",
                    boundInputHash = "sha256:payload",
                    token = "one-time-token",
                    summary = "Open the requested app",
                ),
            ),
        )
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider))

        val events = gateway.streamResponse("open notes").toList()
        val confirmation = (events.single() as VoiceConversationEvent.ConfirmationRequired).pending
        assertEquals("Open the requested app", events.single().let { (it as VoiceConversationEvent.ConfirmationRequired).summary })
        assertEquals("run-8", confirmation?.runId)
        assertEquals("conversation-3", confirmation?.conversationId)
        assertEquals("invocation-42", confirmation?.invocationId)
        assertEquals("confirmation-5", confirmation?.confirmationId)
        assertEquals("sha256:payload", confirmation?.boundInputHash)
        assertTrue(confirmation?.isBound == true)
        assertTrue(gateway.resolveConfirmation(true))
        assertEquals(
            ConfirmationCall("invocation-42", "confirmation-5", "sha256:payload", "one-time-token", true),
            provider.confirmationCall,
        )
    }

    @Test fun awaitingDeviceIsNotPresentedAsUserConfirmation() = runBlocking {
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_device",
                    invocationId = "invocation-42",
                    runId = "run-8",
                    conversationId = "conversation-3",
                    summary = "Open the requested app",
                ),
            ),
        )
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider))

        val event = gateway.streamResponse("open notes").toList().single()

        assertTrue(event is VoiceConversationEvent.DeviceActionRequired)
        assertFalse(event is VoiceConversationEvent.ConfirmationRequired)
        assertFalse((event as VoiceConversationEvent.DeviceActionRequired).pending?.isBound == true)
    }

    @Test fun acceptedConfirmationPollsUntilCentralAgentRunCompletes() = runBlocking {
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_confirmation",
                    invocationId = "invocation-42",
                    runId = "run-8",
                    conversationId = "conversation-3",
                    confirmationId = "confirmation-5",
                    boundInputHash = "sha256:payload",
                    summary = "Open the requested app",
                ),
            ),
            recoveryResults = ArrayDeque(
                listOf(
                    ChatRecoveryResult.InProgress(AgentRunPhase.RUNNING, "running"),
                    ChatRecoveryResult.Completed("The app was opened.", "run-8"),
                ),
            ),
        )
        val gateway = ChatRepositoryVoiceGateway(
            ChatRepository(provider),
            recoveryPollIntervalMs = 0,
            sleeper = {},
        )
        gateway.streamResponse("open notes").toList()

        assertTrue(gateway.resolveConfirmation(true))
        assertEquals(
            VoiceDecisionOutcome.Reply("The app was opened."),
            gateway.awaitOutcomeAfterDecision(),
        )
        assertEquals(2, provider.recoveryCalls)
    }

    @Test fun expiredConfirmationCannotBeResolvedOrReplayed() = runBlocking {
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_confirmation",
                    invocationId = "invocation-42",
                    runId = "run-8",
                    conversationId = "conversation-3",
                    confirmationId = "confirmation-5",
                    boundInputHash = "sha256:payload",
                    confirmationStatus = "expired",
                    summary = "Open the requested app",
                ),
            ),
        )
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider))
        gateway.streamResponse("open notes").toList()

        assertTrue(!gateway.resolveConfirmation(true))
        assertEquals(null, provider.confirmationCall)
    }

    @Test fun conflictKeepsTheExactConfirmationForReconciliation() = runBlocking {
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_confirmation",
                    invocationId = "invocation-42",
                    runId = "run-8",
                    conversationId = "conversation-3",
                    confirmationId = "confirmation-5",
                    boundInputHash = "sha256:payload",
                    token = "one-time-token",
                    summary = "Open the requested app",
                ),
            ),
            submitResults = ArrayDeque(listOf(ConfirmationDecisionResult.CONFLICT)),
        )
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider))
        gateway.streamResponse("open notes").toList()

        // Expired/stale decision: the gateway must report CONFLICT and keep
        // the exact binding so the controller can reconcile with recovery.
        assertEquals(
            VoiceConfirmationSubmission.CONFLICT,
            gateway.submitConfirmation(true),
        )
        // The confirmation is still the same one and retryable.
        assertEquals(
            VoiceConfirmationSubmission.ACCEPTED,
            gateway.submitConfirmation(true),
        )
        assertEquals(
            ConfirmationCall("invocation-42", "confirmation-5", "sha256:payload", "one-time-token", true),
            provider.confirmationCall,
        )
        // Single-use: once accepted, a repeated tap cannot replay it.
        assertEquals(
            VoiceConfirmationSubmission.NOT_DELIVERED,
            gateway.submitConfirmation(true),
        )
    }

    @Test fun notDeliveredDecisionKeepsTheConfirmationRetryable() = runBlocking {
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_confirmation",
                    invocationId = "invocation-42",
                    runId = "run-8",
                    conversationId = "conversation-3",
                    confirmationId = "confirmation-5",
                    boundInputHash = "sha256:payload",
                    token = "one-time-token",
                    summary = "Open the requested app",
                ),
            ),
            submitResults = ArrayDeque(listOf(ConfirmationDecisionResult.NOT_DELIVERED)),
        )
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider))
        gateway.streamResponse("open notes").toList()

        assertEquals(
            VoiceConfirmationSubmission.NOT_DELIVERED,
            gateway.submitConfirmation(true),
        )
        // Nothing was approved locally; the retry succeeds with the same token.
        assertEquals(
            VoiceConfirmationSubmission.ACCEPTED,
            gateway.submitConfirmation(true),
        )
    }

    @Test fun acceptedConfirmationIsSingleUseAndRequiresExactBinding() = runBlocking {
        val provider = RecordingProvider(
            events = flowOf(
                ChatStreamEvent.WaitingForUser(
                    status = "awaiting_confirmation",
                    invocationId = "invocation-42",
                    runId = "run-8",
                    conversationId = "conversation-3",
                    confirmationId = "confirmation-5",
                    boundInputHash = "sha256:payload",
                    summary = "Open the requested app",
                ),
            ),
        )
        val gateway = ChatRepositoryVoiceGateway(ChatRepository(provider))
        gateway.streamResponse("open notes").toList()

        assertTrue(gateway.resolveConfirmation(true))
        assertTrue(!gateway.resolveConfirmation(true))
        assertEquals("invocation-42", provider.confirmationCall?.invocationId)
    }

    private data class ConfirmationCall(
        val invocationId: String,
        val confirmationId: String,
        val inputHash: String,
        val token: String?,
        val approved: Boolean,
    )

    private class RecordingProvider(
        private val events: Flow<ChatStreamEvent>,
        private val recoveryResults: ArrayDeque<ChatRecoveryResult> = ArrayDeque(),
        private val cancelResult: Boolean = false,
        private val requestStarted: CompletableDeferred<Unit>? = null,
        private val submitResults: ArrayDeque<ConfirmationDecisionResult> = ArrayDeque(),
    ) : ResumableChatCompletionProvider, ConfirmationHandler {
        var request: ChatCompletionRequest? = null
        val requests = mutableListOf<ChatCompletionRequest>()
        var confirmationCall: ConfirmationCall? = null
        var recoveryCalls: Int = 0
        var cancelCalls: Int = 0
        var cancelConversationId: String? = null

        override suspend fun complete(request: ChatCompletionRequest): ChatCompletionOutcome =
            error("The test stream should not fall back to complete().")

        override fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent> {
            this.request = request
            requests += request
            requestStarted?.complete(Unit)
            return events
        }

        override suspend fun pendingRun(conversationId: String): AgentRunRef =
            AgentRunRef(
                runId = "run-8",
                conversationId = conversationId,
                clientMessageId = "client-1",
            )

        override suspend fun recoverPending(conversationId: String): ChatRecoveryResult {
            recoveryCalls += 1
            return recoveryResults.removeFirstOrNull() ?: ChatRecoveryResult.None
        }

        override suspend fun cancelActiveRun(): Boolean {
            cancelCalls += 1
            return cancelResult
        }

        override suspend fun cancelRun(conversationId: String): Boolean {
            cancelConversationId = conversationId
            return cancelResult
        }

        override suspend fun confirmInvocation(
            invocationId: String,
            confirmationId: String,
            inputHash: String,
            token: String?,
        ): Boolean {
            confirmationCall = ConfirmationCall(invocationId, confirmationId, inputHash, token, true)
            return true
        }

        override suspend fun rejectInvocation(
            invocationId: String,
            confirmationId: String,
            inputHash: String,
            token: String?,
        ): Boolean {
            confirmationCall = ConfirmationCall(invocationId, confirmationId, inputHash, token, false)
            return true
        }

        override suspend fun submitDecision(
            approve: Boolean,
            invocationId: String,
            confirmationId: String,
            inputHash: String,
            token: String?,
        ): ConfirmationDecisionResult {
            confirmationCall = ConfirmationCall(invocationId, confirmationId, inputHash, token, approve)
            return submitResults.removeFirstOrNull() ?: ConfirmationDecisionResult.ACCEPTED
        }
    }
}
