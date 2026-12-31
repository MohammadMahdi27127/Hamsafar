package app.hamsafar.android

import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRecoveryResult
import app.hamsafar.android.core.network.ChatRole
import app.hamsafar.android.core.network.VoiceConversationStore
import app.hamsafar.android.feature.chat.ChatRepository
import app.hamsafar.android.feature.chat.PendingConfirmation
import app.hamsafar.android.feature.voice.VoiceConversationEvent
import app.hamsafar.android.feature.voice.VoiceConversationGateway
import app.hamsafar.android.feature.voice.VoiceDecisionOutcome
import app.hamsafar.android.feature.voice.VoicePendingConfirmation
import app.hamsafar.android.feature.voice.VoiceRecoveryResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Adapter that routes a voice transcript through the existing ChatRepository
 * and authenticated Central Agent provider. Conversation identity is durable
 * and account-scoped; run recovery and cancellation remain on the same
 * repository/provider boundary rather than creating a voice-only agent.
 */
class ChatRepositoryVoiceGateway(
    private val repository: ChatRepository,
    private val conversationStore: VoiceConversationStore? = null,
    /** Current authenticated owner. A change invalidates in-memory voice state
     * before a new request can reuse the previous account's conversation. */
    private val ownerKeyProvider: () -> String? = { null },
    private val recoveryPollIntervalMs: Long = 250L,
    private val maxRecoveryPolls: Int = 40,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) : VoiceConversationGateway {

    /** Prevent duplicate recovery requests from repeated lifecycle callbacks. */
    private val recoveryMutex = Mutex()
    private val accountScopeLock = Any()
    private var scopedOwnerKey: String? = ownerKeyProvider()

    private var pending: PendingConfirmation? = null
    /** Backend conversation identity retained across spoken turns and process death. */
    private var conversationId: String? = null
    /** Exact operation whose decision was accepted and is being reconciled. */
    private var resolvedPending: PendingConfirmation? = null
    /** Conversation whose already-dispatched device action must resume the run. */
    private var deviceActionConversationId: String? = null

    override fun streamResponse(transcript: String): Flow<VoiceConversationEvent> = flow {
        ensureAccountScope()
        val ownerAtStart = ownerKeyProvider()
        pending = null
        resolvedPending = null
        deviceActionConversationId = null
        conversationId = conversationId ?: conversationStore?.load()

        val messages = listOf(ChatProviderMessage(ChatRole.USER, transcript))
        repository.streamConversation(messages, conversationId = conversationId).collect { event ->
            // A session/account switch invalidates callbacks from the old
            // request. Do not let an old run repopulate the new account's
            // conversation identity or UI event stream.
            if (ownerKeyProvider() != ownerAtStart) return@collect
            when (event) {
                is ChatRepository.Event.Delta -> emit(VoiceConversationEvent.Delta(event.text))
                ChatRepository.Event.Done -> emit(VoiceConversationEvent.Completed)
                is ChatRepository.Event.Failed -> {
                    if (event.code == "ai_conversation_unavailable") {
                        startNewConversation()
                    }
                    emit(VoiceConversationEvent.Failed(event.safeMessage))
                }
                is ChatRepository.Event.WaitingForUser -> {
                    rememberConversation(event.confirmation.conversationId)
                    pending = event.confirmation
                    val voicePending = event.confirmation.toVoicePendingConfirmation()
                    when (event.confirmation.kind) {
                        app.hamsafar.android.feature.chat.PendingActionKind.CONFIRMATION ->
                            emit(
                                VoiceConversationEvent.ConfirmationRequired(
                                    summary = event.confirmation.summary
                                        ?: "This operation requires your explicit confirmation.",
                                    pending = voicePending,
                                ),
                            )
                        app.hamsafar.android.feature.chat.PendingActionKind.DEVICE_ACTION -> {
                            deviceActionConversationId = event.confirmation.conversationId
                            // awaiting_device is not a local confirmation. The
                            // receiver has already been authorized by Backend;
                            // the UI must show execution/reconciliation, not ask
                            // for a second approval.
                            emit(
                                VoiceConversationEvent.DeviceActionRequired(
                                    summary = event.confirmation.summary
                                        ?: "I am executing the device tool.",
                                    pending = voicePending,
                                ),
                            )
                        }
                        app.hamsafar.android.feature.chat.PendingActionKind.USER_INPUT ->
                            emit(
                                VoiceConversationEvent.UserInputRequired(
                                    prompt = event.confirmation.summary
                                        ?: "More input is required to continue.",
                                    pending = voicePending,
                                ),
                            )
                    }
                }
            }
        }
        // ChatRepository updates this only after the provider has observed the
        // server's accepted conversation id. Never invent a local id.
        if (ownerKeyProvider() == ownerAtStart) {
            repository.lastConversationId?.let { rememberConversation(it) }
        }
    }

    override fun startNewConversation() {
        ensureAccountScope()
        conversationId = null
        pending = null
        resolvedPending = null
        deviceActionConversationId = null
        conversationStore?.clear()
    }

    override suspend fun cancelActiveTurn(): Boolean {
        ensureAccountScope()
        return repository.cancelActiveRun(conversationId ?: conversationStore?.load())
    }

    override suspend fun recoverActiveRun(): VoiceRecoveryResult = recoveryMutex.withLock {
        ensureAccountScope()
        val id = conversationId
            ?: conversationStore?.load()
            ?: repository.outstandingRunConversationIds().firstOrNull()
            ?: return@withLock VoiceRecoveryResult.None
        conversationId = id
        reconcile(id, stopOnDeviceAction = true)
    }

    override suspend fun resolveConfirmation(approve: Boolean): Boolean {
        ensureAccountScope()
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

    override suspend fun awaitOutcomeAfterDecision(): VoiceDecisionOutcome = recoveryMutex.withLock {
        ensureAccountScope()
        val confirmation = resolvedPending
            ?: return@withLock VoiceDecisionOutcome.Failure("The confirmation continuation is no longer available.")
        when (val outcome = reconcile(confirmation.conversationId, stopOnDeviceAction = false)) {
            is VoiceRecoveryResult.Reply -> {
                resolvedPending = null
                VoiceDecisionOutcome.Reply(outcome.text)
            }
            is VoiceRecoveryResult.Confirmation -> {
                pending = outcome.pending.toPendingConfirmation()
                resolvedPending = null
                VoiceDecisionOutcome.NeedsConfirmation(outcome.pending)
            }
            is VoiceRecoveryResult.Failure -> {
                resolvedPending = null
                VoiceDecisionOutcome.Failure(outcome.message)
            }
            VoiceRecoveryResult.None -> VoiceDecisionOutcome.Failure("The Central Agent continuation was not found.")
            VoiceRecoveryResult.InProgress -> VoiceDecisionOutcome.InProgress("The server is still processing the approved operation.")
            is VoiceRecoveryResult.DeviceAction ->
                VoiceDecisionOutcome.InProgress("The device operation is still running.")
        }
    }

    override suspend fun awaitOutcomeAfterDeviceAction(): VoiceDecisionOutcome = recoveryMutex.withLock {
        ensureAccountScope()
        val id = deviceActionConversationId ?: conversationId
            ?: return@withLock VoiceDecisionOutcome.Failure("The device operation conversation id is unavailable.")
        when (val outcome = reconcile(id, stopOnDeviceAction = false)) {
            is VoiceRecoveryResult.Reply -> VoiceDecisionOutcome.Reply(outcome.text)
            is VoiceRecoveryResult.Confirmation -> {
                pending = outcome.pending.toPendingConfirmation()
                VoiceDecisionOutcome.NeedsConfirmation(outcome.pending)
            }
            is VoiceRecoveryResult.Failure -> VoiceDecisionOutcome.Failure(outcome.message)
            VoiceRecoveryResult.None -> VoiceDecisionOutcome.Failure("The device operation continuation was not found.")
            VoiceRecoveryResult.InProgress -> VoiceDecisionOutcome.InProgress("The device operation result is still pending.")
            is VoiceRecoveryResult.DeviceAction -> VoiceDecisionOutcome.InProgress("The device operation is still running.")
        }
    }

    private suspend fun reconcile(id: String, stopOnDeviceAction: Boolean): VoiceRecoveryResult {
        val polls = maxRecoveryPolls.coerceAtLeast(1)
        for (attempt in 0 until polls) {
            when (val recovery = repository.recoverOutstandingRun(id)) {
                null, ChatRecoveryResult.None ->
                    return VoiceRecoveryResult.Failure("The Central Agent run was not found.")
                is ChatRecoveryResult.InProgress -> {
                    if (attempt + 1 < polls) sleeper(recoveryPollIntervalMs)
                }
                is ChatRecoveryResult.Completed -> {
                    // A pre-POST recovery begins under a synthetic durable key;
                    // ChatRepository exposes the real server conversation id
                    // observed during replay so it is never persisted as the
                    // active voice conversation.
                    rememberConversation(recovery.conversationId ?: repository.lastConversationId ?: id)
                    return VoiceRecoveryResult.Reply(recovery.text)
                }
                is ChatRecoveryResult.WaitingForUser -> {
                    rememberConversation(recovery.conversationId)
                    val next = recovery.toVoicePendingConfirmation()
                    if (recovery.status == "awaiting_confirmation") {
                        pending = next.toPendingConfirmation()
                        return VoiceRecoveryResult.Confirmation(next)
                    }
                    if (recovery.status == "awaiting_device" && stopOnDeviceAction) {
                        deviceActionConversationId = recovery.conversationId
                        return VoiceRecoveryResult.DeviceAction(
                            summary = recovery.summary ?: "I am executing the device tool.",
                            pending = next,
                        )
                    }
                    if (recovery.status == "awaiting_device") {
                        if (attempt + 1 < polls) sleeper(recoveryPollIntervalMs)
                        continue
                    }
                    return VoiceRecoveryResult.Failure("Additional input is required to continue.")
                }
                is ChatRecoveryResult.Failed -> return VoiceRecoveryResult.Failure(recovery.error.safeMessage)
                is ChatRecoveryResult.Unreachable -> return VoiceRecoveryResult.Failure(recovery.error.safeMessage)
            }
        }
        // The run remains durable in AgentRunStore. Exhausting this local
        // polling budget is therefore recoverable, not a terminal failure.
        return VoiceRecoveryResult.InProgress
    }

    /**
     * The gateway is process-lifetime state in the app container. Fence its
     * transient fields when authentication changes so a loaded conversation
     * cannot cross an account boundary before the durable namespace listener
     * runs.
     */
    private fun ensureAccountScope() {
        val owner = ownerKeyProvider()
        synchronized(accountScopeLock) {
            if (owner == scopedOwnerKey) return
            scopedOwnerKey = owner
            conversationId = null
            pending = null
            resolvedPending = null
            deviceActionConversationId = null
        }
    }

    private fun rememberConversation(id: String?) {
        val clean = id?.trim()?.takeIf { it.isNotBlank() } ?: return
        conversationId = clean
        conversationStore?.save(clean)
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

private fun PendingConfirmation.toVoicePendingConfirmation() = VoicePendingConfirmation(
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
