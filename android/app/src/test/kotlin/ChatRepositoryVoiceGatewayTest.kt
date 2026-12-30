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
import app.hamsafar.android.core.network.ConfirmationHandler
import app.hamsafar.android.feature.chat.ChatRepository
import app.hamsafar.android.feature.voice.VoiceConversationEvent
import app.hamsafar.android.feature.voice.VoiceDecisionOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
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
    ) : ResumableChatCompletionProvider, ConfirmationHandler {
        var request: ChatCompletionRequest? = null
        val requests = mutableListOf<ChatCompletionRequest>()
        var confirmationCall: ConfirmationCall? = null
        var recoveryCalls: Int = 0

        override suspend fun complete(request: ChatCompletionRequest): ChatCompletionOutcome =
            error("The test stream should not fall back to complete().")

        override fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent> {
            this.request = request
            requests += request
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
    }
}
