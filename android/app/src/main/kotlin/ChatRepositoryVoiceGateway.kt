package app.hamsafar.android

import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRole
import app.hamsafar.android.feature.chat.ChatRepository
import app.hamsafar.android.feature.voice.VoiceConversationEvent
import app.hamsafar.android.feature.voice.VoiceConversationGateway
import app.hamsafar.android.feature.voice.VoiceDecisionOutcome
import app.hamsafar.android.feature.voice.VoicePendingConfirmation
import app.hamsafar.android.feature.chat.PendingConfirmation
import app.hamsafar.android.core.network.ChatRecoveryResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow

/**
 * Adapter that routes a voice transcript into the existing Central Agent
 * conversation path. It reuses [ChatRepository] (the single Agent boundary)
 * instead of creating a second conversation engine: the transcript becomes a
 * normal user turn, and streaming deltas / confirmation waits are mapped onto
 * the voice companion's own event vocabulary.
 *
 * No raw audio, speaker embeddings or extracted personal data cross this
 * boundary — only the recognized transcript text the user actually spoke.
 */
class ChatRepositoryVoiceGateway(
    private val repository: ChatRepository,
    private val recoveryPollIntervalMs: Long = 250L,
    private val maxRecoveryPolls: Int = 40,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) : VoiceConversationGateway {

    private var pending: PendingConfirmation? = null
    /** Backend conversation identity is retained across spoken turns. */
    private var conversationId: String? = null
    /** The exact operation whose decision was accepted and is now being reconciled. */
    private var resolvedPending: PendingConfirmation? = null

    override fun streamResponse(transcript: String): Flow<VoiceConversationEvent> = flow {
        pending = null
        resolvedPending = null
        val messages = listOf(ChatProviderMessage(ChatRole.USER, transcript))
        repository.streamConversation(messages, conversationId = conversationId).collect { event ->
            when (event) {
                is ChatRepository.Event.Delta -> emit(VoiceConversationEvent.Delta(event.text))
                ChatRepository.Event.Done -> emit(VoiceConversationEvent.Completed)
                is ChatRepository.Event.Failed -> emit(VoiceConversationEvent.Failed(event.safeMessage))
                is ChatRepository.Event.WaitingForUser -> {
                    conversationId = event.confirmation.conversationId
                    pending = event.confirmation
                    val voicePending = event.confirmation.toVoicePendingConfirmation()
                    when (event.confirmation.kind) {
                        app.hamsafar.android.feature.chat.PendingActionKind.CONFIRMATION ->
                            emit(
                                VoiceConversationEvent.ConfirmationRequired(
                                    summary = event.confirmation.summary ?: "\u0627\u06cc\u0646 \u0639\u0645\u0644\u06cc\u0627\u062a \u0628\u0647 \u062a\u0623\u06cc\u06cc\u062f \u0635\u0631\u06cc\u062d \u0634\u0645\u0627 \u0646\u06cc\u0627\u0632 \u062f\u0627\u0631\u062f.",
                                    pending = voicePending,
                                ),
                            )
                        app.hamsafar.android.feature.chat.PendingActionKind.DEVICE_ACTION ->
                            emit(
                                VoiceConversationEvent.DeviceActionRequired(
                                    summary = event.confirmation.summary ?: "\u0627\u062c\u0631\u0627\u06cc \u0627\u0628\u0632\u0627\u0631 \u0631\u0648\u06cc \u062f\u0633\u062a\u06af\u0627\u0647 \u062f\u0631 \u0627\u064a\u0646 \u0645\u0631\u062d\u0644\u0647 \u0645\u0645\u06a9\u0646 \u0646\u06cc\u0633\u062a.",
                                    pending = voicePending,
                                ),
                            )
                        app.hamsafar.android.feature.chat.PendingActionKind.USER_INPUT ->
                            emit(
                                VoiceConversationEvent.UserInputRequired(
                                    prompt = event.confirmation.summary ?: "\u0628\u0631\u0627\u06cc \u0627\u062f\u0627\u0645\u0647 \u06cc\u06a9 \u0648\u0631\u0648\u062f\u06cc \u0628\u06cc\u0634\u062a\u0631 \u0644\u0627\u0632\u0645 \u0627\u0633\u062a.",
                                    pending = voicePending,
                                ),
                            )
                    }
                }
            }
        }
        conversationId = repository.lastConversationId ?: conversationId
    }

    override suspend fun resolveConfirmation(approve: Boolean): Boolean {
        // A pending confirmation is single-use in this adapter. Once the
        // Central Agent accepts the decision, a repeated tap cannot replay it.
        val confirmation = pending ?: return false
        if (!confirmation.canResolve) return false
        val resolved = repository.resolveConfirmation(confirmation, approve)
        if (resolved) {
            pending = null
            resolvedPending = confirmation
        }
        return resolved
    }

    override suspend fun awaitOutcomeAfterDecision(): VoiceDecisionOutcome {
        val confirmation = resolvedPending
            ?: return VoiceDecisionOutcome.Failure("\u062a\u0623\u06cc\u06cc\u062f \u0645\u0646\u062a\u0638\u0631 \u0627\u0639\u062a\u0628\u0627\u0631 \u0646\u06cc\u0633\u062a \u06cc\u0627 \u0628\u0647 \u067e\u0627\u06cc\u0627\u0646 \u0631\u0633\u06cc\u062f\u0647 \u0627\u0633\u062a.")
        val polls = maxRecoveryPolls.coerceAtLeast(1)
        for (attempt in 0 until polls) {
            val recovery = repository.recoverOutstandingRun(confirmation.conversationId)
                ?: return VoiceDecisionOutcome.Failure("\u067e\u06cc\u0648\u0646\u062f \u0628\u0627 \u062a\u0623\u06cc\u06cc\u062f \u0627\u0632 \u062f\u0633\u062a \u0631\u0641\u062a\u0647 \u0627\u0633\u062a.")
            when (recovery) {
                is ChatRecoveryResult.InProgress -> {
                    if (attempt + 1 < polls) sleeper(recoveryPollIntervalMs)
                }
                is ChatRecoveryResult.Completed -> {
                    pending = null
                    resolvedPending = null
                    return VoiceDecisionOutcome.Reply(recovery.text)
                }
                is ChatRecoveryResult.WaitingForUser -> {
                    val next = recovery.toVoicePendingConfirmation()
                    pending = next.toPendingConfirmation()
                    resolvedPending = null
                    return VoiceDecisionOutcome.NeedsConfirmation(next)
                }
                is ChatRecoveryResult.Failed -> {
                    resolvedPending = null
                    return VoiceDecisionOutcome.Failure(recovery.error.safeMessage)
                }
                is ChatRecoveryResult.Unreachable ->
                    return VoiceDecisionOutcome.Failure(recovery.error.safeMessage)
                ChatRecoveryResult.None -> {
                    resolvedPending = null
                    return VoiceDecisionOutcome.Failure("\u067e\u0627\u0633\u062e\u06cc \u0628\u0631\u0627\u06cc \u0627\u06cc\u0646 \u0639\u0645\u0644\u06cc\u0627\u062a \u06cc\u0627\u0641\u062a \u0646\u0634\u062f.")
                }
            }
        }
        return VoiceDecisionOutcome.Failure("\u067e\u0627\u0633\u062e \u0627\u0632 \u0633\u0631\u0648\u0631 \u062f\u0631 \u0645\u0647\u0644\u062a \u0645\u0646\u0627\u0633\u0628 \u062f\u0631\u06cc\u0627\u0641\u062a \u0646\u0634\u062f. \u0627\u0645\u06a9\u0627\u0646 \u062a\u0644\u0627\u0634 \u0645\u062c\u062f\u062f \u0628\u0627 \u0642\u06cc \u0645\u0627\u0646\u062f\u0646 \u0648\u0636\u0639\u06cc\u062a \u0648\u062c\u0648\u062f \u062f\u0627\u0631\u062f.")
    }
}

private fun ChatRecoveryResult.WaitingForUser.toVoicePendingConfirmation() = VoicePendingConfirmation(
    runId = runId,
    conversationId = conversationId,
    invocationId = invocationId,
    confirmationId = confirmationId,
    boundInputHash = boundInputHash,
    token = token,
    summary = summary,
    status = status,
    confirmationStatus = confirmationStatus,
)

private fun PendingConfirmation.toVoicePendingConfirmation() = app.hamsafar.android.feature.voice.VoicePendingConfirmation(
    runId = runId,
    conversationId = conversationId,
    invocationId = invocationId,
    confirmationId = confirmationId,
    boundInputHash = boundInputHash,
    token = token,
    summary = summary,
    status = status,
    confirmationStatus = confirmationStatus,
)


private fun VoicePendingConfirmation.toPendingConfirmation() = PendingConfirmation(
    runId = runId,
    conversationId = conversationId,
    invocationId = invocationId,
    status = status,
    confirmationId = confirmationId,
    boundInputHash = boundInputHash,
    token = token,
    summary = summary,
    confirmationStatus = confirmationStatus,
)
