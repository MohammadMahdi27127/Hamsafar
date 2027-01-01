package app.hamsafar.android.feature.voice

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Authoritative lifecycle states for one Voice Companion instance. */
enum class VoiceCompanionPhase {
    DISABLED, ELIGIBILITY_CHECK, ARMED, WAKE_CANDIDATE, SPEAKER_VERIFY,
    SESSION_STARTING, STANDBY, LISTENING, TRANSCRIBING, AGENT_PROCESSING,
    WAITING_PERMISSION, WAITING_CONFIRMATION, EXECUTING, SPEAKING,
    RECOVERING, ERROR, ENDING, CLOSED,
}

data class VoicePendingConfirmation(
    val runId: String,
    val conversationId: String,
    val invocationId: String?,
    val confirmationId: String?,
    val boundInputHash: String?,
    val token: String?,
    val summary: String?,
    val status: String,
    val confirmationStatus: String? = null,
) {
    /** Approval is offered only when the operation is bound to its exact server identity and payload. */
    val isBound: Boolean
        get() = status == "awaiting_confirmation" &&
            runId.isNotBlank() && conversationId.isNotBlank() &&
            !invocationId.isNullOrBlank() && !confirmationId.isNullOrBlank() &&
            !boundInputHash.isNullOrBlank() &&
            (confirmationStatus.isNullOrBlank() || confirmationStatus == "pending")
}

/** A locally pending device action. This is intentionally separate from the
 * Central Agent confirmation envelope: the backend has already delivered the
 * invocation and Android is waiting for a foreground user decision or OS
 * permission before LocalToolRuntime may execute it. */
enum class VoiceDeviceActionKind { CONFIRMATION, PERMISSION }

data class VoiceDeviceActionPending(
    val invocationId: String,
    val runId: String,
    val conversationId: String,
    val toolName: String,
    val summary: String,
    val kind: VoiceDeviceActionKind,
    /** Canonical backend input hash; never replace this with a UI boolean. */
    val inputHash: String = "",
    /** Backend confirmation identity, when the authoritative run exposes one. */
    val confirmationId: String? = null,
    val permissionId: String? = null,
)

interface VoiceDeviceActionGateway {
    val pendingDeviceAction: StateFlow<VoiceDeviceActionPending?>
    suspend fun approveDeviceAction(pending: VoiceDeviceActionPending): Boolean
    suspend fun rejectDeviceAction(pending: VoiceDeviceActionPending): Boolean
    suspend fun resolveDevicePermission(pending: VoiceDeviceActionPending, granted: Boolean): Boolean
    suspend fun refreshDevicePermission(pending: VoiceDeviceActionPending): Boolean = false
}

data class VoiceCompanionState(
    val phase: VoiceCompanionPhase = VoiceCompanionPhase.DISABLED,
    val enabled: Boolean = false,
    val transcript: String = "",
    val assistantText: String = "",
    val error: String? = null,
    val sessionId: Long = 0L,
    val confirmationPrompt: String? = null,
    val pendingConfirmation: VoicePendingConfirmation? = null,
    val pendingDeviceAction: VoiceDeviceActionPending? = null,
    val audioLevel: Float = 0f,
    val presenceMessage: String = "\u0648\u0636\u0639\u06cc\u062a \u0645\u0648\u062c\u0648\u062f\u06cc\u062a \u062f\u0633\u062a\u06cc\u0627\u0631 \u0628\u0631\u0627\u06cc \u0641\u0639\u0627\u0644\u200c\u0633\u0627\u0632\u06cc \u0635\u062f\u0627 \u0645\u0646\u062a\u0638\u0631 \u0627\u0633\u062a."
)

/**
 * The only owner of Voice Companion lifecycle state and generation fencing.
 * Callers may not mutate the published state directly; every mutation is
 * performed by a command or a generation-checked transition below.
 */
class VoiceCompanionStateMachine(initial: VoiceCompanionState = VoiceCompanionState()) {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<VoiceCompanionState> = _state.asStateFlow()

    private var generationValue: Long = initial.sessionId
    val generation: Long get() = generationValue

    @Synchronized
    fun transition(to: VoiceCompanionPhase): Boolean = transition(to) { it }

    @Synchronized
    fun transition(to: VoiceCompanionPhase, reducer: (VoiceCompanionState) -> VoiceCompanionState): Boolean {
        if (to !in (LEGAL_TRANSITIONS[_state.value.phase] ?: emptySet())) return false
        publish(reducer(_state.value).copy(phase = to))
        return true
    }

    @Synchronized
    fun update(reducer: (VoiceCompanionState) -> VoiceCompanionState): Boolean {
        if (_state.value.phase == VoiceCompanionPhase.CLOSED) return false
        publish(reducer(_state.value))
        return true
    }

    @Synchronized
    fun beginEnable(): Boolean = transition(VoiceCompanionPhase.ELIGIBILITY_CHECK) { it.copy(enabled = true, error = null) }

    /**
     * Completes enablement. [target] is ARMED when a local wake-word engine is
     * listening for the configured phrase, and STANDBY for manual-only mode.
     */
    @Synchronized
    fun enableSucceeded(presenceMessage: String, target: VoiceCompanionPhase = VoiceCompanionPhase.STANDBY): Boolean {
        require(target == VoiceCompanionPhase.ARMED || target == VoiceCompanionPhase.STANDBY)
        return transition(target) { it.copy(enabled = true, error = null, presenceMessage = presenceMessage) }
    }

    @Synchronized
    fun enableFailed(message: String, keepEnabled: Boolean): Boolean {
        if (_state.value.phase != VoiceCompanionPhase.ELIGIBILITY_CHECK) return false
        publish(_state.value.copy(enabled = keepEnabled, phase = VoiceCompanionPhase.ERROR, error = message))
        return true
    }

    /** Starts a new session and invalidates every callback from prior sessions. */
    @Synchronized
    fun beginSession(): Long? {
        if (_state.value.phase !in setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ERROR) || !_state.value.enabled) return null
        generationValue += 1
        if (!transition(VoiceCompanionPhase.SESSION_STARTING) { it.copy(sessionId = generationValue, error = null, confirmationPrompt = null, pendingConfirmation = null, pendingDeviceAction = null) }) {
            return null
        }
        return generationValue
    }

    @Synchronized
    fun accepts(callbackGeneration: Long): Boolean =
        callbackGeneration == generationValue && _state.value.phase != VoiceCompanionPhase.CLOSED

    @Synchronized
    fun transitionForGeneration(callbackGeneration: Long, to: VoiceCompanionPhase, reducer: (VoiceCompanionState) -> VoiceCompanionState = { it }): Boolean {
        if (!accepts(callbackGeneration)) return false
        return transition(to, reducer)
    }

    @Synchronized
    fun updateForGeneration(callbackGeneration: Long, reducer: (VoiceCompanionState) -> VoiceCompanionState): Boolean {
        if (!accepts(callbackGeneration)) return false
        return update(reducer)
    }

    /** Cancels the active session and invalidates all pending asynchronous work. */
    @Synchronized
    fun cancel(targetPhase: VoiceCompanionPhase = if (_state.value.enabled) VoiceCompanionPhase.ARMED else VoiceCompanionPhase.DISABLED, clearError: Boolean = true): Boolean {
        if (_state.value.phase == VoiceCompanionPhase.CLOSED) return false
        require(targetPhase == VoiceCompanionPhase.ARMED || targetPhase == VoiceCompanionPhase.ERROR || targetPhase == VoiceCompanionPhase.DISABLED || targetPhase == VoiceCompanionPhase.STANDBY)
        generationValue += 1
        publish(
            _state.value.copy(
                phase = targetPhase,
                sessionId = generationValue,
                transcript = "",
                assistantText = "",
                confirmationPrompt = null,
                pendingConfirmation = null,
                pendingDeviceAction = null,
                audioLevel = 0f,
                error = if (clearError) null else _state.value.error,
            ),
        )
        return true
    }

    @Synchronized
    fun disable(): Boolean {
        if (_state.value.phase == VoiceCompanionPhase.CLOSED) return false
        generationValue += 1
        publish(
            _state.value.copy(
                phase = VoiceCompanionPhase.DISABLED,
                enabled = false,
                sessionId = generationValue,
                transcript = "",
                assistantText = "",
                confirmationPrompt = null,
                pendingConfirmation = null,
                pendingDeviceAction = null,
                audioLevel = 0f,
                error = null,
            ),
        )
        return true
    }

    @Synchronized
    fun fail(message: String, callbackGeneration: Long? = null): Boolean {
        if (callbackGeneration != null && !accepts(callbackGeneration)) return false
        if (_state.value.phase == VoiceCompanionPhase.CLOSED) return false
        publish(_state.value.copy(phase = VoiceCompanionPhase.ERROR, error = message))
        return true
    }

    /** Idempotent terminal shutdown. CLOSED has no outgoing transitions. */
    @Synchronized
    fun terminate(): Boolean {
        if (_state.value.phase == VoiceCompanionPhase.CLOSED) return true
        generationValue += 1
        publish(_state.value.copy(phase = VoiceCompanionPhase.CLOSED, enabled = false, sessionId = generationValue))
        return true
    }

    private fun publish(next: VoiceCompanionState) {
        check(next.sessionId <= generationValue) { "State session generation cannot exceed the machine generation." }
        _state.value = next
    }

    companion object {
        private val LEGAL_TRANSITIONS = mapOf(
            VoiceCompanionPhase.DISABLED to setOf(VoiceCompanionPhase.ELIGIBILITY_CHECK, VoiceCompanionPhase.CLOSED),
            VoiceCompanionPhase.ELIGIBILITY_CHECK to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ERROR, VoiceCompanionPhase.DISABLED),
            VoiceCompanionPhase.ARMED to setOf(VoiceCompanionPhase.WAKE_CANDIDATE, VoiceCompanionPhase.SESSION_STARTING, VoiceCompanionPhase.WAITING_PERMISSION, VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.DISABLED),
            VoiceCompanionPhase.WAKE_CANDIDATE to setOf(VoiceCompanionPhase.SPEAKER_VERIFY, VoiceCompanionPhase.ARMED, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.SPEAKER_VERIFY to setOf(VoiceCompanionPhase.SESSION_STARTING, VoiceCompanionPhase.ARMED, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.SESSION_STARTING to setOf(VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.LISTENING, VoiceCompanionPhase.ERROR, VoiceCompanionPhase.ENDING),
            VoiceCompanionPhase.STANDBY to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.LISTENING, VoiceCompanionPhase.WAITING_PERMISSION, VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.LISTENING to setOf(VoiceCompanionPhase.TRANSCRIBING, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.TRANSCRIBING to setOf(VoiceCompanionPhase.AGENT_PROCESSING, VoiceCompanionPhase.WAITING_PERMISSION, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.AGENT_PROCESSING to setOf(VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.EXECUTING, VoiceCompanionPhase.SPEAKING, VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.WAITING_PERMISSION to setOf(VoiceCompanionPhase.AGENT_PROCESSING, VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.EXECUTING, VoiceCompanionPhase.SPEAKING, VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.WAITING_CONFIRMATION to setOf(VoiceCompanionPhase.EXECUTING, VoiceCompanionPhase.AGENT_PROCESSING, VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.EXECUTING to setOf(VoiceCompanionPhase.SPEAKING, VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.SPEAKING to setOf(VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.RECOVERING to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.EXECUTING, VoiceCompanionPhase.SPEAKING, VoiceCompanionPhase.ERROR, VoiceCompanionPhase.ENDING),
            VoiceCompanionPhase.ERROR to setOf(VoiceCompanionPhase.ELIGIBILITY_CHECK, VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.SESSION_STARTING, VoiceCompanionPhase.WAITING_PERMISSION, VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.DISABLED),
            VoiceCompanionPhase.ENDING to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.DISABLED, VoiceCompanionPhase.CLOSED),
            VoiceCompanionPhase.CLOSED to emptySet(),
        )
    }
}

interface WakeWordEngine {
    val isAvailable: Boolean
    val availabilityMessage: String
    suspend fun start(wakeName: String, onDetected: suspend (ByteArray) -> Unit): Result<Unit>
    fun stop()

    /**
     * Asynchronous runtime failures that happen after [start] already returned
     * successfully (model load, microphone loss, ASR error). Without this the
     * controller would keep reporting a listening state for a dead session.
     * Implementations that cannot fail asynchronously keep the no-op default.
     */
    var onRuntimeFailure: (String) -> Unit
        get() = {}
        set(_) = Unit
}

interface SpeakerVerificationEngine {
    val isAvailable: Boolean
    val availabilityMessage: String
    suspend fun verify(audio: ByteArray): SpeakerVerificationResult
}

sealed interface SpeakerVerificationResult {
    data object Verified : SpeakerVerificationResult
    data object NotVerified : SpeakerVerificationResult
    data object LowConfidence : SpeakerVerificationResult
    data object ModelUnavailable : SpeakerVerificationResult
    data object ProfileNotEnrolled : SpeakerVerificationResult
}

interface VoiceProfileStore {
    suspend fun loadEncryptedProfile(): ByteArray?
    suspend fun saveEncryptedProfile(profile: ByteArray)
    suspend fun clear()
}

enum class VoiceEnrollmentState { IDLE, RECORDING, SAVED, ERROR }

/** Real local speaker-profile enrollment. Implementations must capture audio only
 * after an explicit user action and persist only an encrypted embedding. */
interface VoiceProfileEnrollment {
    val isAvailable: Boolean
    val availabilityMessage: String
    suspend fun enroll(): Result<Unit>
    fun cancel()
}

sealed interface VoiceRecoveryResult {
    data object None : VoiceRecoveryResult
    data object InProgress : VoiceRecoveryResult
    data class Reply(val text: String) : VoiceRecoveryResult
    data class Confirmation(val pending: VoicePendingConfirmation) : VoiceRecoveryResult
    data class DeviceAction(val summary: String, val pending: VoicePendingConfirmation?) : VoiceRecoveryResult
    /**
     * [unreachable] distinguishes a network/offline failure (keep the current
     * confirmation and allow retry) from an authoritative terminal answer
     * (run gone / expired / invalid).
     */
    data class Failure(val message: String, val unreachable: Boolean = false) : VoiceRecoveryResult
}

/** Typed submission outcome for a pending confirmation decision. */
enum class VoiceConfirmationSubmission { ACCEPTED, CONFLICT, NOT_DELIVERED }

interface VoiceConversationGateway {
    fun streamResponse(transcript: String): kotlinx.coroutines.flow.Flow<VoiceConversationEvent>
    suspend fun resolveConfirmation(approve: Boolean): Boolean

    /**
     * Typed approve/reject submission. The default keeps legacy Boolean
     * semantics; the production gateway distinguishes an expired/stale
     * decision (CONFLICT, reconcile via recovery) from a network failure
     * (NOT_DELIVERED, keep the confirmation and retry).
     */
    suspend fun submitConfirmation(approve: Boolean): VoiceConfirmationSubmission =
        if (resolveConfirmation(approve)) VoiceConfirmationSubmission.ACCEPTED
        else VoiceConfirmationSubmission.NOT_DELIVERED

    /** Reset only the active voice conversation identity; no run is replayed. */
    fun startNewConversation() = Unit

    /**
     * Fence in-flight voice work when the authenticated account changes.
     * Implementations must not clear the newly selected account's durable
     * namespace; they only invalidate transient state and stale callbacks.
     */
    fun onAccountScopeChanged(currentOwnerKey: String?) = Unit

    /** Reconcile the durable voice run after process recreation/resume. */
    suspend fun recoverActiveRun(): VoiceRecoveryResult = VoiceRecoveryResult.None

    /** Cancel the authoritative backend run, when one is active. */
    suspend fun cancelActiveTurn(): Boolean = false

    /** Reconcile an already-dispatched device action with its original run. */
    suspend fun awaitOutcomeAfterDeviceAction(): VoiceDecisionOutcome =
        VoiceDecisionOutcome.Failure("The device operation continuation could not be retrieved.")

    /**
     * After an approved confirmation the Central Agent run resumes server-side.
     * The gateway reconciles the waiting run and reports its next event so the
     * frame can keep showing the real outcome. The default is a truthful
     * failure — a gateway that cannot reconcile must never fabricate a reply.
     */
    suspend fun awaitOutcomeAfterDecision(): VoiceDecisionOutcome =
        VoiceDecisionOutcome.Failure("امکان دریافت ادامهٔ نتیجهٔ عملیات فراهم نشد.")
}

/** The reconciled outcome of a confirmation decision. */
sealed interface VoiceDecisionOutcome {
    /** The run produced this final assistant text. */
    data class Reply(val text: String) : VoiceDecisionOutcome

    /** The run requires another explicit confirmation. */
    data class NeedsConfirmation(val pending: VoicePendingConfirmation) : VoiceDecisionOutcome

    /** The run is still pending; keep the device-executing state and retry recovery later. */
    data class InProgress(val message: String) : VoiceDecisionOutcome

    /** The run failed or could not be reconciled. */
    data class Failure(val message: String) : VoiceDecisionOutcome
}

interface VoiceSpeechRecognizer {
    var onListening: () -> Unit
    var onAudioLevel: (Float) -> Unit
    var onPartialResult: (String) -> Unit
    var onFinalResult: (String) -> Unit
    var onError: (String) -> Unit
    fun start(): Boolean
    fun cancel()
    fun release()
}

interface VoiceSpeechSynthesizer {
    var onStarted: () -> Unit
        get() = {}
        set(_) = Unit
    var onDone: () -> Unit
    var onError: () -> Unit
    fun speak(text: String): Boolean
    fun stop()
    fun release()
}

interface VoiceCompanionServiceController {
    var onStopRequested: () -> Unit
    var onServiceUnavailable: (String) -> Unit
    var onFrameCancelRequested: () -> Unit
    var onFrameDismissRequested: () -> Unit

    /** Floating-frame confirm/reject for the exact pending operation. */
    var onFrameConfirmRequested: () -> Unit
        get() = {}
        set(_) = Unit

    var onFrameRejectRequested: () -> Unit
        get() = {}
        set(_) = Unit

    /** Tap-to-speak on the frame for the next conversation turn. */
    var onFrameSpeakRequested: () -> Unit
        get() = {}
        set(_) = Unit

    suspend fun start(): Result<Unit>
    fun showFrame(state: VoiceCompanionState): Result<Unit> = Result.success(Unit)
    fun updateFrameState(state: VoiceCompanionState)
    fun dismissFrame()
    fun beginAudioCapture(): Result<Unit>
    fun endAudioCapture()
    fun stop()
}

interface VoiceCompanionEligibility {
    fun hasMicrophonePermission(): Boolean
    fun hasNotificationPermission(): Boolean
    fun hasOverlayPermission(): Boolean
    fun isDeviceUnlocked(): Boolean
}

class AndroidVoiceCompanionEligibility(private val context: Context) : VoiceCompanionEligibility {
    override fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED

    override fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED

    override fun hasOverlayPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || android.provider.Settings.canDrawOverlays(context)

    override fun isDeviceUnlocked(): Boolean = context.isDeviceUnlocked()
}

sealed interface VoiceConversationEvent {
    data class Delta(val text: String) : VoiceConversationEvent
    data object Completed : VoiceConversationEvent
    data class Failed(val message: String) : VoiceConversationEvent
    data class ConfirmationRequired(
        val summary: String,
        val pending: VoicePendingConfirmation? = null,
    ) : VoiceConversationEvent

    /** The Central Agent is waiting for an Android-side tool result. */
    data class DeviceActionRequired(
        val summary: String,
        val pending: VoicePendingConfirmation? = null,
    ) : VoiceConversationEvent

    /** The Central Agent needs user input; no tool is executed automatically. */
    data class UserInputRequired(
        val prompt: String,
        val pending: VoicePendingConfirmation? = null,
    ) : VoiceConversationEvent
}

class UnavailableWakeWordEngine : WakeWordEngine {
    override val isAvailable = false
    override val availabilityMessage = "مدل/SDK آفلاین تشخیص بیدارباش فارسی و نام سفارشی در مخزن موجود نیست."
    override suspend fun start(wakeName: String, onDetected: suspend (ByteArray) -> Unit): Result<Unit> = Result.failure(IllegalStateException(availabilityMessage))
    override fun stop() = Unit
}

class UnavailableSpeakerVerificationEngine : SpeakerVerificationEngine {
    override val isAvailable = false
    override val availabilityMessage = "مدل/SDK واقعی speaker-embedding برای احراز هویت محلی در دسترس نیست."
    override suspend fun verify(audio: ByteArray): SpeakerVerificationResult = SpeakerVerificationResult.ModelUnavailable
}

fun Context.isDeviceUnlocked(): Boolean =
    (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive == true &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked

class AndroidVoiceCompanionServiceController(private val context: Context) : VoiceCompanionServiceController {
    private val lock = Any()
    private var connection: ServiceConnection? = null
    private var connectedBinder: VoiceCompanionService.LocalBinder? = null
    private var bound = false
    private var stopping = false
    private val startMutex = Mutex()

    override var onStopRequested: () -> Unit = {}
    override var onServiceUnavailable: (String) -> Unit = {}
    override var onFrameCancelRequested: () -> Unit = {}
    override var onFrameDismissRequested: () -> Unit = {}
    override var onFrameConfirmRequested: () -> Unit = {}
    override var onFrameRejectRequested: () -> Unit = {}
    override var onFrameSpeakRequested: () -> Unit = {}

    override suspend fun start(): Result<Unit> = startMutex.withLock {
        synchronized(lock) {
            if (connectedBinder?.isForegroundStarted == true) return@withLock Result.success(Unit)
        }

        val connected = CompletableDeferred<VoiceCompanionService.LocalBinder>()
        val serviceIntent = Intent(context, VoiceCompanionService::class.java).setAction(VoiceCompanionService.ACTION_ENABLE)
        val newConnection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val binder = service as? VoiceCompanionService.LocalBinder
                if (binder == null) {
                    connected.completeExceptionally(IllegalStateException("Voice Companion service binding was invalid."))
                    return
                }
                synchronized(lock) {
                    connectedBinder = binder
                    stopping = false
                }
                binder.setCallbacks(
                    onStop = { onStopRequested() },
                    onInterruption = { onServiceUnavailable("Voice Companion audio was interrupted.") },
                    onFrameCancel = { onFrameCancelRequested() },
                    onFrameDismiss = { onFrameDismissRequested() },
                    onFrameConfirm = { onFrameConfirmRequested() },
                    onFrameReject = { onFrameRejectRequested() },
                    onFrameSpeak = { onFrameSpeakRequested() },
                )
                connected.complete(binder)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                synchronized(lock) { connectedBinder = null }
                if (!stopping) onServiceUnavailable("Voice Companion service stopped unexpectedly.")
            }

            override fun onBindingDied(name: ComponentName?) {
                synchronized(lock) { connectedBinder = null }
                if (!stopping) onServiceUnavailable("Voice Companion service binding was lost.")
            }
        }

        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                ContextCompat.startForegroundService(context, serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
            val didBind = context.bindService(serviceIntent, newConnection, Context.BIND_AUTO_CREATE)
            if (!didBind) {
                // startForegroundService may already have launched the service;
                // a failed bind must not leave an unowned foreground service alive.
                stop()
                return@withLock Result.failure(IllegalStateException("Android refused to bind Voice Companion service."))
            }
            synchronized(lock) {
                connection = newConnection
                bound = true
            }
            val binder = withTimeoutOrNull(5_000) { connected.await() }
                ?: throw IllegalStateException("Voice Companion service did not confirm startup in time.")
            binder.startupFailure?.let { throw IllegalStateException(it) }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            stop()
            throw cancelled
        } catch (failure: Exception) {
            stop()
            Result.failure(failure)
        }
    }

    override fun showFrame(state: VoiceCompanionState): Result<Unit> = runCatching {
        val binder = synchronized(lock) { connectedBinder } ?: error("Voice Companion service is not connected.")
        if (!binder.showFrame(state)) error("Android denied the floating frame.")
    }

    override fun updateFrameState(state: VoiceCompanionState) {
        synchronized(lock) { connectedBinder }?.updateFrameState(state)
    }

    override fun dismissFrame() {
        synchronized(lock) { connectedBinder }?.dismissFrame()
    }

    override fun beginAudioCapture(): Result<Unit> = runCatching {
        val binder = synchronized(lock) { connectedBinder }
            ?: throw IllegalStateException("Voice Companion service is not connected.")
        if (!binder.beginAudioCapture()) throw IllegalStateException("Android audio focus is unavailable.")
    }

    override fun endAudioCapture() {
        synchronized(lock) { connectedBinder }?.endAudioCapture()
    }

    override fun stop() {
        val previousConnection: ServiceConnection?
        val wasBound: Boolean
        synchronized(lock) {
            stopping = true
            previousConnection = connection
            wasBound = bound
            connection = null
            bound = false
            connectedBinder = null
        }
        if (wasBound && previousConnection != null) runCatching { context.unbindService(previousConnection) }
        context.stopService(Intent(context, VoiceCompanionService::class.java))
    }
}
suspend fun Context.startVoiceCompanionService() = AndroidVoiceCompanionServiceController(this).start()
fun Context.stopVoiceCompanionService() = AndroidVoiceCompanionServiceController(this).stop()
