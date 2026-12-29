package app.hamsafar.android

import app.hamsafar.android.core.network.ChatCompletionOutcome
import app.hamsafar.android.core.network.ChatCompletionProvider
import app.hamsafar.android.core.network.ChatCompletionRequest
import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRole
import app.hamsafar.android.core.network.ChatStreamEvent
import app.hamsafar.android.core.network.ConfirmationHandler
import app.hamsafar.android.feature.chat.ChatRepository
import app.hamsafar.android.feature.voice.VoiceConversationEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

        assertEquals(
            listOf(VoiceConversationEvent.ConfirmationRequired("Open the requested app")),
            gateway.streamResponse("open notes").toList(),
        )
        assertTrue(gateway.resolveConfirmation(true))
        assertEquals(
            ConfirmationCall("invocation-42", "confirmation-5", "sha256:payload", "one-time-token", true),
            provider.confirmationCall,
        )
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
    ) : ChatCompletionProvider, ConfirmationHandler {
        var request: ChatCompletionRequest? = null
        var confirmationCall: ConfirmationCall? = null

        override suspend fun complete(request: ChatCompletionRequest): ChatCompletionOutcome =
            error("The test stream should not fall back to complete().")

        override fun stream(request: ChatCompletionRequest): Flow<ChatStreamEvent> {
            this.request = request
            return events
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
