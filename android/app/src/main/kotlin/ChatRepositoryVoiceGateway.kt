package app.hamsafar.android

import app.hamsafar.android.core.network.ChatProviderMessage
import app.hamsafar.android.core.network.ChatRecoveryResult
import app.hamsafar.android.core.network.ChatRole
import app.hamsafar.android.core.network.ConfirmationDecisionResult
import app.hamsafar.android.core.network.VoiceConversationStore
import app.hamsafar.android.feature.chat.ChatRepository
import app.hamsafar.android.feature.chat.PendingConfirmation
import app.hamsafar.android.feature.voice.VoiceConversationEvent
import app.hamsafar.android.feature.voice.VoiceConversationGateway
import app.hamsafar.android.feature.voice.VoiceConfirmationSubmission
import app.hamsafar.android.feature.voice.VoiceDecisionOutcome
import app.hamsafar.android.feature.voice.VoicePendingConfirmation
import app.hamsafar.android.feature.voice.VoiceRecoveryResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.coroutineContext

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
    private var scopeGeneration: Long = 0L
    @Volatile
    private var activeStreamJob: Job? = null
    @Volatile
    private var activeStreamOwnerKey: String? = null

    private var pending: PendingConfirmation? = null
    /** Backend conversation identity retained across spoken turns and process death. */
    private var conversationId: String? = null
    /** Exact operation whose decision was accepted and is being reconciled. */
    private var resolvedPending: PendingConfirmation? = null
    /** Conversation whose already-dispatched device action must resume the run. */
    private var deviceActionConversationId: String? = null

    private data class ScopeSnapshot(
        val ownerKey: String?,
        val generation: Long,
        val conversationId: String?,
    )

    override fun streamResponse(transcript: String): Flow<VoiceConversationEvent> = flow {
        val snapshot = beginScopeOperation(loadConversation = true)
        val ownerAtStart = snapshot.ownerKey
        val streamJob = coroutineContext[Job]
        if (!registerActiveStream(snapshot, streamJob)) return@flow

        pending = null
        resolvedPending = null
        deviceActionConversationId = null
        try {
            val messages = listOf(ChatProviderMessage(ChatRole.USER, transcript))
            repository.streamConversation(messages, conversationId = snapshot.conversationId).collect { event ->
                // A session/account switch invalidates callbacks from the old
                // request. Do not let an old run repopulate the new account's
                // conversation identity or UI event stream.
                if (!isCurrentScope(snapshot)) return@collect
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
                        rememberConversation(event.confirmation.conversationId, snapshot)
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
            if (isCurrentScope(snapshot) && ownerKeyProvider() == ownerAtStart) {
                repository.lastConversationId?.let { rememberConversation(it, snapshot) }
            }
        } finally {
            if (activeStreamJob === streamJob) {
                activeStreamJob = null
                activeStreamOwnerKey = null
            }
        }
    }

    override fun startNewConversation() {
        val snapshot = beginScopeOperation(loadConversation = false)
        synchronized(accountScopeLock) {
            if (snapshot.ownerKey != scopedOwnerKey || snapshot.generation != scopeGeneration) return
            conversationId = null
            pending = null
            resolvedPending = null
            deviceActionConversationId = null
            // Use the captured owner explicitly. A later account switch must
            // never turn this clear into a delete in the new namespace.
            conversationStore?.clearForOwner(snapshot.ownerKey)
        }
    }

    override suspend fun cancelActiveTurn(): Boolean {
        val snapshot = beginScopeOperation(loadConversation = true)
        if (!isCurrentScope(snapshot)) return false
        val hasCurrentOwnerActiveStream = synchronized(accountScopeLock) {
            activeStreamOwnerKey == snapshot.ownerKey && activeStreamJob?.isActive == true
        }
        // With a real authenticated owner, a null conversation id is only
        // cancellable when the current account started the in-memory stream.
        // This prevents a newly selected account from cancelling an old
        // provider slot after the previous account was fenced.
        if (snapshot.ownerKey != null && snapshot.conversationId == null && !hasCurrentOwnerActiveStream) {
            return false
        }
        val result = repository.cancelActiveRun(snapshot.conversationId)
        return result && isCurrentScope(snapshot)
    }

    override suspend fun recoverActiveRun(): VoiceRecoveryResult = recoveryMutex.withLock {
        val snapshot = beginScopeOperation(loadConversation = true)
        val id = snapshot.conversationId
            ?: repository.outstandingRunConversationIds().firstOrNull()
            ?: return@withLock VoiceRecoveryResult.None
        if (!isCurrentScope(snapshot)) return@withLock VoiceRecoveryResult.None
        conversationId = id
        reconcile(id, stopOnDeviceAction = true, scope = snapshot)
    }

    override suspend fun submitConfirmation(approve: Boolean): VoiceConfirmationSubmission {
        val snapshot = beginScopeOperation(loadConversation = false)
        if (!isCurrentScope(snapshot)) return VoiceConfirmationSubmission.NOT_DELIVERED
        // A pending confirmation is single-use in this adapter. Once the
        // Central Agent accepts the decision, a repeated tap cannot replay it.
        val confirmation = pending ?: return VoiceConfirmationSubmission.NOT_DELIVERED
        if (!confirmation.canResolve) return VoiceConfirmationSubmission.CONFLICT
        val result = repository.submitConfirmation(confirmation, approve)
        if (!isCurrentScope(snapshot)) return VoiceConfirmationSubmission.NOT_DELIVERED
        return when (result) {
            ConfirmationDecisionResult.ACCEPTED -> {
                pending = null
                resolvedPending = confirmation
                VoiceConfirmationSubmission.ACCEPTED
            }
            // Expired/stale: keep the local binding so the controller can
            // reconcile through the authoritative recovery endpoint.
            ConfirmationDecisionResult.CONFLICT -> VoiceConfirmationSubmission.CONFLICT
            // Not delivered: keep the exact confirmation retryable.
            ConfirmationDecisionResult.NOT_DELIVERED -> VoiceConfirmationSubmission.NOT_DELIVERED
        }
    }

    override suspend fun resolveConfirmation(approve: Boolean): Boolean =
        submitConfirmation(approve) == VoiceConfirmationSubmission.ACCEPTED

    override suspend fun awaitOutcomeAfterDecision(): VoiceDecisionOutcome = recoveryMutex.withLock {
        val snapshot = beginScopeOperation(loadConversation = false)
        if (!isCurrentScope(snapshot)) {
            return@withLock VoiceDecisionOutcome.Failure("The signed-in account changed while the operation was pending.")
        }
        val confirmation = resolvedPending
            ?: return@withLock VoiceDecisionOutcome.Failure("The confirmation continuation is no longer available.")
        when (val outcome = reconcile(confirmation.conversationId, stopOnDeviceAction = false, scope = snapshot)) {
            is VoiceRecoveryResult.Reply -> {
                if (!isCurrentScope(snapshot)) return@withLock VoiceDecisionOutcome.Failure("The signed-in account changed while the operation was pending.")
                resolvedPending = null
                VoiceDecisionOutcome.Reply(outcome.text)
            }
            is VoiceRecoveryResult.Confirmation -> {
                if (!isCurrentScope(snapshot)) return@withLock VoiceDecisionOutcome.Failure("The signed-in account changed while the operation was pending.")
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
        val snapshot = beginScopeOperation(loadConversation = false)
        if (!isCurrentScope(snapshot)) {
            return@withLock VoiceDecisionOutcome.Failure("The signed-in account changed while the device operation was pending.")
        }
        val id = deviceActionConversationId ?: conversationId
            ?: return@withLock VoiceDecisionOutcome.Failure("The device operation conversation id is unavailable.")
        when (val outcome = reconcile(id, stopOnDeviceAction = false, scope = snapshot)) {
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

    private suspend fun reconcile(
        id: String,
        stopOnDeviceAction: Boolean,
        scope: ScopeSnapshot,
    ): VoiceRecoveryResult {
        val polls = maxRecoveryPolls.coerceAtLeast(1)
        for (attempt in 0 until polls) {
            if (!isCurrentScope(scope)) {
                return VoiceRecoveryResult.Failure("The signed-in account changed while the operation was pending.")
            }
            val recovery = repository.recoverOutstandingRun(id)
            // The account may switch while the authenticated request is in
            // flight. Do not apply its result to the newly selected account.
            if (!isCurrentScope(scope)) {
                return VoiceRecoveryResult.Failure("The signed-in account changed while the operation was pending.")
            }
            when (recovery) {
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
                    rememberConversation(recovery.conversationId ?: repository.lastConversationId ?: id, scope)
                    return VoiceRecoveryResult.Reply(recovery.text)
                }
                is ChatRecoveryResult.WaitingForUser -> {
                    rememberConversation(recovery.conversationId, scope)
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
                is ChatRecoveryResult.Unreachable -> return VoiceRecoveryResult.Failure(
                    recovery.error.safeMessage, unreachable = true,
                )
            }
        }
        // The run remains durable in AgentRunStore. Exhausting this local
        // polling budget is therefore recoverable, not a terminal failure.
        return VoiceRecoveryResult.InProgress
    }

    /**
     * Fence transient state when the authenticated account changes. The
     * currently selected account's durable namespace is left intact so a
     * legitimate recovery can still load it on the next request.
     */
    override fun onAccountScopeChanged(currentOwnerKey: String?) {
        val job: Job?
        synchronized(accountScopeLock) {
            if (currentOwnerKey == scopedOwnerKey) return
            scopedOwnerKey = currentOwnerKey
            scopeGeneration += 1L
            conversationId = null
            pending = null
            resolvedPending = null
            deviceActionConversationId = null
            job = activeStreamJob
            activeStreamJob = null
            activeStreamOwnerKey = null
        }
        job?.cancel()
    }

    private fun registerActiveStream(snapshot: ScopeSnapshot, streamJob: Job?): Boolean =
        synchronized(accountScopeLock) {
            val owner = ownerKeyProvider()
            if (owner != scopedOwnerKey || owner != snapshot.ownerKey || scopeGeneration != snapshot.generation) {
                return@synchronized false
            }
            activeStreamJob = streamJob
            activeStreamOwnerKey = snapshot.ownerKey
            true
        }

    private fun beginScopeOperation(loadConversation: Boolean): ScopeSnapshot = synchronized(accountScopeLock) {
        val owner = ownerKeyProvider()
        if (owner != scopedOwnerKey) {
            scopedOwnerKey = owner
            scopeGeneration += 1L
            conversationId = null
            pending = null
            resolvedPending = null
            deviceActionConversationId = null
        }
        if (loadConversation && conversationId == null) {
            conversationId = conversationStore?.loadForOwner(owner)
        }
        ScopeSnapshot(owner, scopeGeneration, conversationId)
    }

    private fun isCurrentScope(snapshot: ScopeSnapshot): Boolean {
        val owner = ownerKeyProvider()
        synchronized(accountScopeLock) {
            if (owner != scopedOwnerKey) {
                scopedOwnerKey = owner
                scopeGeneration += 1L
                conversationId = null
                pending = null
                resolvedPending = null
                deviceActionConversationId = null
            }
            return owner == snapshot.ownerKey && scopeGeneration == snapshot.generation
        }
    }

    private fun rememberConversation(id: String?, expectedScope: ScopeSnapshot? = null): Boolean {
        val clean = id?.trim()?.takeIf { it.isNotBlank() } ?: return false
        synchronized(accountScopeLock) {
            val owner = ownerKeyProvider()
            if (owner != scopedOwnerKey) {
                scopedOwnerKey = owner
                scopeGeneration += 1L
                conversationId = null
                pending = null
                resolvedPending = null
                deviceActionConversationId = null
                return false
            }
            if (expectedScope != null &&
                (expectedScope.ownerKey != owner || expectedScope.generation != scopeGeneration)
            ) return false
            conversationId = clean
            conversationStore?.saveForOwner(expectedScope?.ownerKey ?: owner, clean)
            return true
        }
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
