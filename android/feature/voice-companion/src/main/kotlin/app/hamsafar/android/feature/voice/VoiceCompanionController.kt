package app.hamsafar.android.feature.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates one Voice Companion session through the single authoritative
 * state machine.
 *
 * Lifecycle separation (Phase A): starting the foreground service, binding,
 * beginning/ending audio capture, keeping the session alive, cancelling the
 * current turn, dismissing the frame and stopping the complete service are
 * distinct operations. Ending microphone capture never destroys the service —
 * the floating frame must stay visible through transcription, Agent
 * processing, confirmation, execution and TTS, and the user can speak another
 * turn without restarting the service.
 */
class VoiceCompanionController(
    context: Context,
    private val scope: CoroutineScope,
    private val gateway: VoiceConversationGateway,
    private val wakeWordEngine: WakeWordEngine = UnavailableWakeWordEngine(),
    private val speakerVerificationEngine: SpeakerVerificationEngine = UnavailableSpeakerVerificationEngine(),
    private val recognizer: VoiceSpeechRecognizer,
    private val speech: VoiceSpeechSynthesizer,
    private val service: VoiceCompanionServiceController = AndroidVoiceCompanionServiceController(context.applicationContext),
    private val eligibility: VoiceCompanionEligibility = AndroidVoiceCompanionEligibility(context.applicationContext),
    private val machine: VoiceCompanionStateMachine = VoiceCompanionStateMachine(),
    private val deviceActionGateway: VoiceDeviceActionGateway? = null,
    private val requestDevicePermission: (String) -> Unit = {},
    private val speechStartTimeoutMs: Long = DEFAULT_SPEECH_START_TIMEOUT_MS,
) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(VoiceCompanionPreferences.PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val haptics = VoiceHaptics(appContext)
    val configuredWakePhrase: String
        get() = VoiceCompanionPreferences.normalizeWakePhrase(
            preferences.getString(VoiceCompanionPreferences.WAKE_PHRASE_KEY, null).orEmpty(),
        ) ?: VoiceCompanionPreferences.DEFAULT_WAKE_PHRASE
    private var responseJob: Job? = null
    private var recoveryJob: Job? = null
    private var recoveryGeneration: Long = 0L
    private var cancelJob: Job? = null
    private var speechStartJob: Job? = null
    private var wakeJob: Job? = null
    /** True while the original Agent run is waiting for an Android action result. */
    private var deviceContinuationActive = false
    private var frameOpen = false
    private var lockReceiverRegistered = false
    private val frameStateJob: Job = scope.launch { machine.state.collect(service::updateFrameState) }
    private val deviceActionStateJob: Job? = deviceActionGateway?.let { gateway ->
        scope.launch {
            gateway.pendingDeviceAction.collect { pending ->
                val current = machine.state.value
                if (current.phase == VoiceCompanionPhase.CLOSED) return@collect
                if (pending == null) {
                    if (current.pendingDeviceAction != null) {
                        // Do not move to STANDBY before the original Agent Run
                        // continuation has produced its final answer.
                        if (deviceContinuationActive) {
                            machine.update { it.copy(pendingDeviceAction = null, confirmationPrompt = null, error = null) }
                        } else if (!machine.transition(VoiceCompanionPhase.STANDBY) {
                                it.copy(pendingDeviceAction = null, confirmationPrompt = null, error = null)
                            }) {
                            machine.update { it.copy(pendingDeviceAction = null, confirmationPrompt = null, error = null) }
                        }
                    }
                    return@collect
                }
                // The same invocation can legitimately move from an OS
                // permission gate to a user confirmation gate. Ignore only
                // an identical pending envelope, not an event whose kind has
                // changed for the same invocation.
                if (current.pendingDeviceAction?.invocationId == pending.invocationId &&
                    current.pendingDeviceAction.kind == pending.kind &&
                    current.pendingDeviceAction.permissionId == pending.permissionId
                ) return@collect
                val target = if (pending.kind == VoiceDeviceActionKind.CONFIRMATION) {
                    VoiceCompanionPhase.WAITING_CONFIRMATION
                } else VoiceCompanionPhase.WAITING_PERMISSION
                if (!machine.transition(target) {
                        it.copy(
                            pendingDeviceAction = pending,
                            confirmationPrompt = pending.summary,
                            error = null,
                        )
                    }) {
                    machine.update {
                        it.copy(pendingDeviceAction = pending, confirmationPrompt = pending.summary, error = null)
                    }
                }
            }
        }
    }
    val state: StateFlow<VoiceCompanionState> = machine.state

    init {
        speech.onDone = {}
        speech.onError = {}
        service.onStopRequested = ::disable
        service.onServiceUnavailable = ::handleServiceFailure
        // Frame actions: cancel = end this turn, keep the frame; dismiss = end everything.
        service.onFrameCancelRequested = ::stop
        service.onFrameDismissRequested = ::dismissFrame
        service.onFrameConfirmRequested = ::confirmPendingAction
        service.onFrameRejectRequested = ::rejectPendingAction
        service.onFrameSpeakRequested = ::startExplicitTurn
    }

    fun enable(onReady: (() -> Unit)? = null) {
        if (!machine.beginEnable()) return
        when {
            !eligibility.hasMicrophonePermission() -> failEnable("اجازهٔ میکروفون داده نشده است.")
            !eligibility.hasNotificationPermission() -> failEnable("برای نمایش وضعیت صوتی، اجازهٔ اعلان لازم است.")
            !eligibility.hasOverlayPermission() -> failEnable("برای نمایش فریم شناور، اجازهٔ نمایش روی برنامه‌ها را فعال کنید.")
            !eligibility.isDeviceUnlocked() -> failEnable("Voice Companion فقط وقتی دستگاه باز است فعال می‌شود.")
            else -> {
                val enableGeneration = machine.generation
                responseJob = scope.launch {
                    val started = service.start()
                    if (machine.generation != enableGeneration || state.value.phase != VoiceCompanionPhase.ELIGIBILITY_CHECK) {
                        service.stop()
                        return@launch
                    }
                    if (started.isFailure) {
                        failEnable(started.exceptionOrNull()?.message ?: "سرویس Voice Companion شروع نشد.")
                    } else {
                        preferences.edit().putBoolean(KEY_ENABLED, true).commit()
                        // Keep the machine in STANDBY until the sherpa-onnx KWS
                        // engine has actually initialized and the shared capture
                        // owner has started. ARMED is a runtime claim, not a preference.
                        machine.enableSucceeded(
                            presenceMessage(),
                            target = VoiceCompanionPhase.STANDBY,
                        )
                        registerLockReceiver()
                        startWakeListening()
                        // The ready callback may start a turn immediately. Do
                        // not let launchSession cancel this enable coroutine
                        // through the shared responseJob slot.
                        responseJob = null
                        onReady?.invoke()
                    }
                }
            }
        }
    }

    /** Re-enable the persisted companion after process recreation, then recover its run. */
    fun resumePersistedSession() {
        if (state.value.phase == VoiceCompanionPhase.CLOSED) return
        if (state.value.enabled) {
            recoverActiveRun()
            return
        }
        if (!preferences.getBoolean(KEY_ENABLED, false)) return
        enable(onReady = ::recoverActiveRun)
    }

    /** Reconcile a persisted Voice Companion run after process recreation/resume. */
    fun recoverActiveRun() {
        val current = state.value
        if (!current.enabled || current.phase == VoiceCompanionPhase.CLOSED) return
        if (current.phase !in setOf(VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ARMED, VoiceCompanionPhase.RECOVERING)) return
        if (recoveryJob?.isActive == true) return
        if (current.phase != VoiceCompanionPhase.RECOVERING && !machine.transition(VoiceCompanionPhase.RECOVERING)) return
        val generation = ++recoveryGeneration
        recoveryJob = scope.launch {
            try {
                when (val result = gateway.recoverActiveRun()) {
                VoiceRecoveryResult.None -> machine.transition(VoiceCompanionPhase.STANDBY)
                VoiceRecoveryResult.InProgress -> machine.update {
                    it.copy(error = null, presenceMessage = "The previous Central Agent run is still processing.")
                }
                is VoiceRecoveryResult.Reply -> {
                    val answer = result.text.trim()
                    if (answer.isBlank()) machine.fail("The Central Agent returned an empty response.")
                    else {
                        machine.update { it.copy(assistantText = answer, error = null) }
                        speakAnswer(answer, state.value.sessionId)
                    }
                }
                is VoiceRecoveryResult.Confirmation -> machine.transition(VoiceCompanionPhase.WAITING_CONFIRMATION) {
                    it.copy(confirmationPrompt = result.pending.summary, pendingConfirmation = result.pending, error = null)
                }
                is VoiceRecoveryResult.DeviceAction -> {
                    deviceContinuationActive = true
                    machine.transition(VoiceCompanionPhase.EXECUTING) {
                        it.copy(confirmationPrompt = result.summary, pendingConfirmation = result.pending, error = null)
                    }
                    continueDeviceAction(state.value.sessionId)
                }
                    is VoiceRecoveryResult.Failure -> machine.fail(result.message)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (machine.accepts(current.sessionId)) {
                    machine.fail(failure.message ?: "The Central Agent recovery failed.")
                }
            } finally {
                if (recoveryGeneration == generation) recoveryJob = null
            }
        }
    }

    /** Explicitly starts a fresh Central Agent conversation for the next turn. */
    fun startNewConversation() {
        // Replace only the voice conversation identity. Any outstanding run
        // remains durable and recoverable elsewhere; it is never replayed as
        // part of the new conversation.
        recoveryGeneration += 1
        recoveryJob?.cancel()
        recoveryJob = null
        gateway.startNewConversation()
        machine.update { it.copy(transcript = "", assistantText = "", pendingConfirmation = null, confirmationPrompt = null, error = null) }
    }

    private fun cancelBackendTurnIfNeeded() {
        cancelJob?.cancel()
        cancelJob = scope.launch {
            try {
                gateway.cancelActiveTurn()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Cancellation failure must not crash the UI scope; the
                // durable run remains available for later recovery.
            }
        }
    }

    /** Full shutdown: user disabled the feature (toggle, notification action or frame close). */
    fun disable() {
        cancelBackendTurnIfNeeded()
        responseJob?.cancel()
        responseJob = null
        speechStartJob?.cancel()
        speechStartJob = null
        recoveryGeneration += 1
        recoveryJob?.cancel()
        recoveryJob = null
        wakeJob?.cancel()
        wakeJob = null
        recognizer.cancel()
        service.endAudioCapture()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        service.dismissFrame()
        service.stop()
        preferences.edit().putBoolean(KEY_ENABLED, false).commit()
        machine.disable()
    }

    /**
     * User dismissed the floating frame: the conversation ends and the
     * complete service (notification, overlay, audio focus) is released.
     * The next activation goes through the explicit manual path again.
     */
    fun dismissFrame() = disable()

    /**
     * Account-scope fencing for the confirmation UI.
     *
     * When the authenticated account changes, the previous account's pending
     * confirmation (and its visible conversation state) must never remain
     * actionable in the new account. This clears only the UI/session state:
     * the durable Agent Run stays with its original owner and is recoverable
     * after that account signs back in; nothing is cancelled or approved here.
     */
    fun onAccountScopeChanged() {
        responseJob?.cancel()
        responseJob = null
        speechStartJob?.cancel()
        speechStartJob = null
        recoveryGeneration += 1
        recoveryJob?.cancel()
        recoveryJob = null
        recognizer.cancel()
        service.endAudioCapture()
        speech.stop()
        wakeWordEngine.stop()
        deviceContinuationActive = false
        if (machine.state.value.phase == VoiceCompanionPhase.CLOSED) return
        val enabled = machine.state.value.enabled
        machine.cancel(
            targetPhase = when {
                !enabled -> VoiceCompanionPhase.DISABLED
                wakeWordEngine.isAvailable -> VoiceCompanionPhase.ARMED
                else -> VoiceCompanionPhase.STANDBY
            },
        )
        if (enabled && wakeWordEngine.isAvailable) startWakeListening()
    }

    fun destroy() {
        // Activity/process recreation is not a user cancellation. Leave the
        // durable AgentRun untouched so the next controller can reconcile it.
        responseJob?.cancel()
        responseJob = null
        speechStartJob?.cancel()
        speechStartJob = null
        recoveryGeneration += 1
        recoveryJob?.cancel()
        recoveryJob = null
        wakeJob?.cancel()
        wakeJob = null
        cancelJob?.cancel()
        recognizer.cancel()
        service.endAudioCapture()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        service.dismissFrame()
        service.stop()
        frameStateJob.cancel()
        deviceActionStateJob?.cancel()
        recognizer.release()
        speech.release()
        machine.terminate()
    }

    /** Enables the feature and starts a manual turn after service startup has completed. */
    fun activateManually() {
        if (state.value.enabled) {
            startExplicitTurn()
            return
        }
        // Chain the manual turn from the successful enable transition rather
        // than racing a second collector against the asynchronous service
        // startup. This also makes manual activation deterministic after
        // process recreation and in tests using an unconfined dispatcher.
        enable(onReady = ::startExplicitTurn)
    }

    /**
     * Retry activation after a surfaced error (launcher dialog action).
     * Every failure class (overlay/service/audio/ASR) ends in ERROR with a
     * Persian message; retry re-runs the same guarded activation path.
     */
    fun retryAfterError() {
        if (state.value.phase != VoiceCompanionPhase.ERROR) return
        activateManually()
    }

    /**
     * Dismiss a surfaced error without starting a session. Keeps an enabled
     * companion in a calm standby state and fully disables a failed enable.
     */
    fun acknowledgeError() {
        if (state.value.phase != VoiceCompanionPhase.ERROR) return
        if (state.value.enabled) {
            machine.cancel(VoiceCompanionPhase.STANDBY, clearError = true)
        } else {
            machine.disable()
        }
    }

    /** Manual activation is available while local wake/speaker models are blocked. */
    fun startExplicitTurn() {
        val current = state.value
        if (!current.enabled || current.phase == VoiceCompanionPhase.CLOSED) return
        // Barge-in: while the answer is being spoken, the microphone button
        // must actually start listening again instead of silently doing
        // nothing. Stop TTS and return to a calm standby before the normal
        // guarded session start (stale speech callbacks are generation-fenced).
        if (current.phase == VoiceCompanionPhase.SPEAKING) {
            speech.stop()
            if (!machine.cancel(VoiceCompanionPhase.STANDBY, clearError = true)) return
        }
        val failure = when {
            !eligibility.isDeviceUnlocked() -> "برای شروع گفت‌وگو، ابتدا قفل دستگاه را باز کنید."
            !eligibility.hasMicrophonePermission() -> "اجازهٔ میکروفون داده نشده است."
            !eligibility.hasNotificationPermission() -> "برای نمایش وضعیت صوتی، اجازهٔ اعلان لازم است."
            !eligibility.hasOverlayPermission() -> "برای نمایش فریم شناور، اجازهٔ نمایش روی برنامه‌ها را فعال کنید."
            else -> null
        }
        if (failure != null) {
            machine.fail(failure)
            return
        }
        // beginSession only succeeds from ARMED/STANDBY/ERROR, which also
        // prevents clobbering an active turn with a second activation.
        val id = machine.beginSession() ?: return
        // Free the microphone from wake listening before capture starts.
        wakeWordEngine.stop()
        launchSession(id)
    }

    /**
     * Local wake-word loop: active only while the companion is ARMED and no
     * session is running. A detection hands the recent audio to speaker
     * verification before any session opens.
     */
    private fun startWakeListening() {
        if (!wakeWordEngine.isAvailable) return
        if (state.value.phase !in setOf(VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ARMED)) return
        wakeJob?.cancel()
        val wakeGeneration = machine.generation
        wakeWordEngine.onRuntimeFailure = { message ->
            if (machine.accepts(wakeGeneration) && state.value.phase == VoiceCompanionPhase.ARMED) {
                service.endAudioCapture()
                wakeWordEngine.stop()
                machine.cancel(VoiceCompanionPhase.STANDBY)
                machine.update {
                    it.copy(presenceMessage = message.ifBlank { "\u06af\u0648\u0634 \u062f\u0627\u062f\u0646 \u0628\u0631\u0627\u06cc \u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634 \u0645\u062a\u0648\u0642\u0641 \u0634\u062f." })
                }
            }
        }
        wakeJob = scope.launch {
            val audioFocus = service.beginAudioCapture()
            if (audioFocus.isFailure) {
                if (machine.accepts(wakeGeneration)) {
                    machine.cancel(VoiceCompanionPhase.STANDBY)
                    machine.update {
                        it.copy(presenceMessage = "\u0645\u06cc\u06a9\u0631\u0648\u0641\u0648\u0646 \u0628\u0631\u0627\u06cc \u06af\u0648\u0634 \u062f\u0627\u062f\u0646 \u0628\u0647 \u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634 \u062f\u0631 \u062f\u0633\u062a\u0631\u0633 \u0646\u06cc\u0633\u062a.")
                    }
                }
                return@launch
            }
            val result = wakeWordEngine.start(configuredWakePhrase) { audio ->
                service.endAudioCapture()
                handleWakeDetection(audio, wakeGeneration)
            }
            if (result.isSuccess) {
                if (machine.accepts(wakeGeneration) && state.value.phase == VoiceCompanionPhase.STANDBY) {
                    machine.transitionForGeneration(wakeGeneration, VoiceCompanionPhase.ARMED) {
                        it.copy(error = null, presenceMessage = presenceMessage())
                    }
                } else if (!machine.accepts(wakeGeneration) || state.value.phase != VoiceCompanionPhase.ARMED) {
                    // A manual turn, disable, or account switch won the race.
                    wakeWordEngine.stop()
                    service.endAudioCapture()
                }
            } else {
                service.endAudioCapture()
                if (machine.accepts(wakeGeneration) &&
                    state.value.phase in setOf(VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ARMED)
                ) {
                    if (state.value.phase == VoiceCompanionPhase.ARMED) {
                        machine.cancel(VoiceCompanionPhase.STANDBY)
                    }
                    machine.update {
                        it.copy(
                            presenceMessage = result.exceptionOrNull()?.message
                                ?: "\u06af\u0648\u0634 \u062f\u0627\u062f\u0646 \u0628\u0631\u0627\u06cc \u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634 \u0645\u062a\u0648\u0642\u0641 \u0634\u062f.",
                        )
                    }
                }
            }
        }
    }

    private suspend fun handleWakeDetection(audio: ByteArray, wakeGeneration: Long) {
        // A detection belongs to the generation that armed the KWS engine. An old
        // callback must not affect a newer ARMED session.
        val id = wakeGeneration
        if (state.value.phase != VoiceCompanionPhase.ARMED || !machine.accepts(id)) return
        if (!machine.transitionForGeneration(id, VoiceCompanionPhase.WAKE_CANDIDATE)) return
        wakeWordEngine.stop()
        if (!machine.transitionForGeneration(id, VoiceCompanionPhase.SPEAKER_VERIFY)) return
        val decision = WakeFlowPolicy.decide(speakerVerificationEngine.verify(audio))
        if (!machine.accepts(id)) return
        when (decision) {
            WakeDecision.PROCEED -> {
                if (machine.transitionForGeneration(id, VoiceCompanionPhase.SESSION_STARTING)) launchSession(id)
            }
            WakeDecision.REJECT_AND_REARM -> {
                machine.transitionForGeneration(id, VoiceCompanionPhase.ARMED) {
                    it.copy(presenceMessage = "صدای شنیده‌شده با کاربر ثبت‌شده مطابقت نداشت؛ دوباره بگویید.")
                }
                startWakeListening()
            }
        }
    }

    /**
     * Shared tail of every session start: the state machine is already in
     * SESSION_STARTING; the service, frame, audio focus and recognizer start
     * in order and any failure fails the session without publishing LISTENING.
     */
    private fun launchSession(id: Long) {
        responseJob?.cancel()
        speech.stop()
        responseJob = scope.launch {
            val started = service.start()
            if (!machine.accepts(id)) {
                service.stop()
                return@launch
            }
            if (started.isFailure) {
                machine.fail(started.exceptionOrNull()?.message ?: "سرویس Voice Companion شروع نشد.", id)
                service.stop()
                return@launch
            }
            val frame = service.showFrame(state.value)
            if (frame.isFailure) {
                machine.fail(frame.exceptionOrNull()?.message ?: "نمای شناور در دسترس نیست.", id)
                service.stop()
                return@launch
            }
            frameOpen = true
            val audioFocus = service.beginAudioCapture()
            if (audioFocus.isFailure) {
                machine.fail("دسترسی صوتی از Android دریافت نشد.", id)
                service.stop()
                return@launch
            }
            registerLockReceiver()
            configureRecognizerCallbacks(id)
            if (!recognizer.start()) {
                machine.fail("تشخیص گفتار روی این دستگاه شروع نشد.", id)
                stopCaptureOnly()
            }
        }
    }

    /** Stops active capture promptly when Android permission or unlock eligibility changed. */
    fun recheckEligibility() {
        val current = state.value
        if (!current.enabled || current.phase == VoiceCompanionPhase.CLOSED || current.phase == VoiceCompanionPhase.DISABLED) return
        val failure = when {
            !eligibility.hasMicrophonePermission() -> "اجازه میکروفون لغو شده است."
            !eligibility.isDeviceUnlocked() -> "دستگاه قفل شده است."
            else -> null
        } ?: return

        responseJob?.cancel()
        responseJob = null
        wakeJob?.cancel()
        wakeJob = null
        recognizer.cancel()
        service.endAudioCapture()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        frameOpen = false
        service.dismissFrame()
        service.stop()
        machine.cancel(VoiceCompanionPhase.ERROR, clearError = false)
        machine.fail(failure)
    }

    /**
     * Cancel the current conversation turn but keep the service and the
     * floating frame alive: the user can start another turn with the frame's
     * microphone button without a new service startup. When no frame is open
     * and a local wake engine exists, listening for the wake word resumes.
     * When the feature is not enabled this behaves as a full stop.
     */
    fun stop() {
        val currentPhase = state.value.phase
        if (currentPhase in setOf(
                VoiceCompanionPhase.AGENT_PROCESSING,
                VoiceCompanionPhase.WAITING_CONFIRMATION,
                VoiceCompanionPhase.WAITING_PERMISSION,
                VoiceCompanionPhase.EXECUTING,
                VoiceCompanionPhase.RECOVERING,
            )) {
            cancelBackendTurnIfNeeded()
        }
        deviceContinuationActive = false
        responseJob?.cancel()
        responseJob = null
        speechStartJob?.cancel()
        speechStartJob = null
        recoveryGeneration += 1
        recoveryJob?.cancel()
        recoveryJob = null
        wakeJob?.cancel()
        wakeJob = null
        recognizer.cancel()
        service.endAudioCapture()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        val enabled = state.value.enabled
        val target = when {
            !enabled -> VoiceCompanionPhase.DISABLED
            frameOpen -> VoiceCompanionPhase.STANDBY
            wakeWordEngine.isAvailable -> VoiceCompanionPhase.ARMED
            else -> VoiceCompanionPhase.STANDBY
        }
        machine.cancel(targetPhase = target)
        if (!enabled) {
            frameOpen = false
            service.dismissFrame()
            service.stop()
        } else if (target == VoiceCompanionPhase.ARMED) {
            startWakeListening()
        }
    }

    fun approvePendingDeviceAction() {
        val gateway = deviceActionGateway ?: return
        val pending = state.value.pendingDeviceAction ?: return
        if (pending.kind == VoiceDeviceActionKind.PERMISSION) {
            val permissionId = pending.permissionId
            if (permissionId.isNullOrBlank()) {
                machine.fail("The permission identifier for this request is unavailable.")
            } else {
                requestDevicePermission(permissionId)
            }
            return
        }
        responseJob?.cancel()
        responseJob = scope.launch {
            val ok = gateway.approveDeviceAction(pending)
            if (ok && gateway.pendingDeviceAction.value == null) {
                machine.update { it.copy(pendingDeviceAction = null, confirmationPrompt = null, error = null) }
            } else if (!ok) {
                machine.fail("\u062a\u0623\u06cc\u06cc\u062f \u0639\u0645\u0644\u06cc\u0627\u062a \u062f\u0633\u062a\u06af\u0627\u0647 \u0627\u0646\u062c\u0627\u0645 \u0646\u0634\u062f.")
            }
        }
    }

    fun refreshPendingDevicePermission() {
        val gateway = deviceActionGateway ?: return
        val pending = state.value.pendingDeviceAction ?: return
        if (pending.kind != VoiceDeviceActionKind.PERMISSION) return
        responseJob?.cancel()
        responseJob = scope.launch {
            val ok = gateway.refreshDevicePermission(pending)
            if (ok && gateway.pendingDeviceAction.value == null) {
                machine.update { it.copy(pendingDeviceAction = null, confirmationPrompt = null, error = null) }
            }
        }
    }

    fun onDevicePermissionResult(granted: Boolean) {
        val gateway = deviceActionGateway ?: return
        val pending = state.value.pendingDeviceAction ?: return
        if (pending.kind != VoiceDeviceActionKind.PERMISSION) return
        responseJob?.cancel()
        responseJob = scope.launch {
            val ok = gateway.resolveDevicePermission(pending, granted)
            if (ok && gateway.pendingDeviceAction.value == null) {
                machine.update { it.copy(pendingDeviceAction = null, confirmationPrompt = null, error = null) }
            } else if (!ok) {
                machine.fail(
                    if (granted) "\u0645\u062c\u0648\u0632 \u062f\u0627\u062f\u0647 \u0634\u062f\u060c \u0627\u0645\u0627 \u0627\u0628\u0632\u0627\u0631 \u0647\u0646\u0648\u0632 \u0622\u0645\u0627\u062f\u0647\u0654 \u0627\u062f\u0627\u0645\u0647 \u0646\u06cc\u0633\u062a."
                    else "\u0645\u062c\u0648\u0632 \u0644\u0627\u0632\u0645 \u0631\u062f \u0634\u062f\u061b \u0639\u0645\u0644\u06cc\u0627\u062a \u0627\u062c\u0631\u0627 \u0646\u0634\u062f."
                )
            }
        }
    }

    fun rejectPendingDeviceAction() {
        val gateway = deviceActionGateway ?: return
        val pending = state.value.pendingDeviceAction ?: return
        responseJob?.cancel()
        responseJob = scope.launch {
            val ok = gateway.rejectDeviceAction(pending)
            if (ok && gateway.pendingDeviceAction.value == null) {
                machine.update {
                    it.copy(
                        pendingDeviceAction = null,
                        confirmationPrompt = null,
                        error = "\u062f\u0631\u062e\u0648\u0627\u0633\u062a \u062f\u0633\u062a\u06af\u0627\u0647 \u0631\u062f \u0634\u062f\u061b \u0647\u06cc\u0686 \u0639\u0645\u0644\u06cc\u0627\u062a\u06cc \u0627\u062c\u0631\u0627 \u0646\u0634\u062f.",
                    )
                }
            } else if (!ok) {
                machine.fail("\u0631\u062f \u06a9\u0631\u062f\u0646 \u062f\u0631\u062e\u0648\u0627\u0633\u062a \u062f\u0633\u062a\u06af\u0627\u0647 \u0627\u0646\u062c\u0627\u0645 \u0646\u0634\u062f.")
            }
        }
    }

    fun confirmPendingAction() {
        if (state.value.pendingDeviceAction != null) {
            approvePendingDeviceAction()
            return
        }
        val current = state.value
        val pending = current.pendingConfirmation
        if (current.phase != VoiceCompanionPhase.WAITING_CONFIRMATION ||
            current.confirmationPrompt == null || pending?.isBound != true
        ) return
        val id = current.sessionId
        if (!machine.transitionForGeneration(id, VoiceCompanionPhase.AGENT_PROCESSING) {
                it.copy(confirmationPrompt = null, pendingConfirmation = null, error = null, assistantText = "")
            }
        ) {
            return
        }
        responseJob?.cancel()
        responseJob = scope.launch {
            when (val submission = gateway.submitConfirmation(true)) {
                VoiceConfirmationSubmission.ACCEPTED -> Unit
                VoiceConfirmationSubmission.NOT_DELIVERED -> {
                    if (!machine.accepts(id)) return@launch
                    // Case 1: temporary network/server failure. Nothing was
                    // approved locally; keep the exact bound confirmation
                    // actionable so the user can retry.
                    machine.transitionForGeneration(id, VoiceCompanionPhase.WAITING_CONFIRMATION) {
                        it.copy(
                            pendingConfirmation = pending,
                            confirmationPrompt = pending.summary ?: it.confirmationPrompt,
                            error = "ارتباط با سرور برقرار نشد؛ دوباره تلاش کنید یا درخواست را رد کنید.",
                        )
                    }
                    return@launch
                }
                VoiceConfirmationSubmission.CONFLICT -> {
                    // Case 2/3: the backend reports the confirmation expired,
                    // stale or already resolved. Reconcile with the
                    // authoritative recovery endpoint instead of resubmitting
                    // the dead token.
                    reconcileAfterDecision(id, pending, rejected = false)
                    return@launch
                }
            }
            if (!machine.accepts(id)) return@launch
            when (val outcome = gateway.awaitOutcomeAfterDecision()) {
                is VoiceDecisionOutcome.Reply -> {
                    val answer = outcome.text.trim()
                    if (answer.isBlank()) {
                        machine.fail("پاسخ خالی از Central Agent دریافت شد.", id)
                    } else {
                        machine.updateForGeneration(id) { it.copy(assistantText = answer) }
                        speakAnswer(answer, id)
                    }
                }
                is VoiceDecisionOutcome.NeedsConfirmation ->
                    machine.transitionForGeneration(id, VoiceCompanionPhase.WAITING_CONFIRMATION) {
                        it.copy(
                            confirmationPrompt = outcome.pending.summary,
                            pendingConfirmation = outcome.pending,
                        )
                    }
                is VoiceDecisionOutcome.InProgress -> machine.updateForGeneration(id) {
                    it.copy(error = null, presenceMessage = outcome.message)
                }
                is VoiceDecisionOutcome.Failure -> machine.fail(outcome.message, id)
            }
        }
    }

    fun rejectPendingAction() {
        if (state.value.pendingDeviceAction != null) {
            rejectPendingDeviceAction()
            return
        }
        val current = state.value
        val pending = current.pendingConfirmation
        if (current.phase != VoiceCompanionPhase.WAITING_CONFIRMATION || pending?.isBound != true) return
        val id = current.sessionId
        if (!machine.transitionForGeneration(id, VoiceCompanionPhase.AGENT_PROCESSING) {
                it.copy(confirmationPrompt = null, pendingConfirmation = null, error = null)
            }
        ) return
        responseJob?.cancel()
        responseJob = scope.launch {
            when (val submission = gateway.submitConfirmation(false)) {
                VoiceConfirmationSubmission.ACCEPTED -> Unit
                VoiceConfirmationSubmission.NOT_DELIVERED -> {
                    if (!machine.accepts(id)) return@launch
                    // The rejection never reached the authoritative backend;
                    // nothing was decided, so keep the confirmation visible
                    // and retryable instead of claiming the request was rejected.
                    machine.transitionForGeneration(id, VoiceCompanionPhase.WAITING_CONFIRMATION) {
                        it.copy(
                            pendingConfirmation = pending,
                            confirmationPrompt = pending.summary ?: it.confirmationPrompt,
                            error = "رد درخواست به سرور نرسید؛ دوباره تلاش کنید.",
                        )
                    }
                    return@launch
                }
                VoiceConfirmationSubmission.CONFLICT -> {
                    reconcileAfterDecision(id, pending, rejected = true)
                    return@launch
                }
            }
            if (!machine.accepts(id)) return@launch
            machine.cancel(VoiceCompanionPhase.STANDBY, clearError = true)
            machine.update { it.copy(presenceMessage = "درخواست شما رد شد و عملیاتی اجرا نشد.") }
        }
    }

    /**
     * Reconcile after the backend refused an approve/reject decision because
     * the confirmation expired or was already resolved/invalidated.
     *
     * Uses the existing recovery endpoint (which rotates a fresh, backend-
     * issued token when the confirmation is genuinely still pending). The
     * Android side never fabricates a token, never resubmits the dead one, and
     * never executes the operation itself.
     */
    private fun reconcileAfterDecision(
        id: Long,
        original: VoicePendingConfirmation,
        rejected: Boolean,
    ) {
        responseJob?.cancel()
        responseJob = scope.launch {
            when (val result = gateway.recoverActiveRun()) {
                is VoiceRecoveryResult.Confirmation -> {
                    if (!machine.accepts(id)) return@launch
                    machine.transitionForGeneration(id, VoiceCompanionPhase.WAITING_CONFIRMATION) {
                        it.copy(
                            pendingConfirmation = result.pending,
                            confirmationPrompt = result.pending.summary,
                            error = if (result.pending.invocationId == original.invocationId) {
                                // Same operation with a fresh authoritative token.
                                "مهلت تأیید تازه شد؛ لطفاً دوباره تأیید یا رد کنید."
                            } else {
                                "درخواست قبلی دیگر معتبر نیست؛ درخواست جدید در انتظار تأیید است."
                            },
                        )
                    }
                }
                is VoiceRecoveryResult.Reply -> {
                    if (!machine.accepts(id)) return@launch
                    val answer = result.text.trim()
                    if (answer.isBlank()) {
                        machine.fail("پاسخ خالی از Central Agent دریافت شد.", id)
                    } else {
                        machine.updateForGeneration(id) {
                            it.copy(
                                pendingConfirmation = null,
                                confirmationPrompt = null,
                                assistantText = answer,
                                error = null,
                            )
                        }
                        speakAnswer(answer, id)
                    }
                }
                is VoiceRecoveryResult.DeviceAction -> {
                    if (!machine.accepts(id)) return@launch
                    deviceContinuationActive = true
                    machine.transitionForGeneration(id, VoiceCompanionPhase.EXECUTING) {
                        it.copy(
                            confirmationPrompt = result.summary,
                            pendingConfirmation = null,
                            error = null,
                        )
                    }
                    continueDeviceAction(id)
                }
                VoiceRecoveryResult.InProgress -> {
                    if (!machine.accepts(id)) return@launch
                    // The run is still progressing authoritatively (for example
                    // the decision was already accepted elsewhere). Stop
                    // offering the decision; the normal run/device flow
                    // delivers the eventual result.
                    machine.updateForGeneration(id) {
                        it.copy(
                            pendingConfirmation = null,
                            confirmationPrompt = null,
                            error = null,
                            presenceMessage = "درخواست در حال پردازش است؛ نتیجه پس از پایان اجرا نمایش داده می‌شود.",
                        )
                    }
                }
                VoiceRecoveryResult.None -> clearExpiredConfirmation(id, rejected)
                is VoiceRecoveryResult.Failure -> {
                    if (!machine.accepts(id)) return@launch
                    if (result.unreachable) {
                        // The recovery attempt itself hit the network: the
                        // authoritative state is unknown, so keep the exact
                        // confirmation actionable.
                        machine.transitionForGeneration(id, VoiceCompanionPhase.WAITING_CONFIRMATION) {
                            it.copy(
                                pendingConfirmation = original,
                                confirmationPrompt = original.summary ?: it.confirmationPrompt,
                                error = "ارتباط با سرور برقرار نشد؛ دوباره تلاش کنید یا درخواست را رد کنید.",
                            )
                        }
                    } else {
                        // Authoritative terminal state: expired or invalid.
                        clearExpiredConfirmation(id, rejected)
                    }
                }
            }
        }
    }

    /** Clears a confirmation that the backend no longer considers valid. */
    private fun clearExpiredConfirmation(id: Long, rejected: Boolean) {
        if (!machine.accepts(id)) return
        machine.cancel(
            targetPhase = if (state.value.enabled) VoiceCompanionPhase.STANDBY
            else VoiceCompanionPhase.DISABLED,
            clearError = true,
        )
        machine.update {
            it.copy(
                presenceMessage = if (rejected) {
                    "درخواست قبلی دیگر در انتظار تأیید نیست و هیچ عملیاتی اجرا نشد."
                } else {
                    "مهلت تأیید این درخواست به پایان رسیده است و هیچ عملیاتی اجرا نشد. لطفاً درخواست را دوباره مطرح کنید."
                },
            )
        }
    }

    private fun configureRecognizerCallbacks(id: Long) {
        recognizer.onListening = {
            // Real capture has started; one subtle tick (never a repeating
            // pattern) confirms it haptically on capable devices.
            haptics.listeningStarted()
            machine.transitionForGeneration(id, VoiceCompanionPhase.LISTENING) {
                it.copy(
                    transcript = "",
                    assistantText = "",
                    error = null,
                    confirmationPrompt = null,
                    pendingConfirmation = null,
                    presenceMessage = presenceMessage(),
                )
            }
        }
        recognizer.onAudioLevel = { level ->
            machine.updateForGeneration(id) { it.copy(audioLevel = level.coerceIn(0f, 1f)) }
        }
        recognizer.onPartialResult = { partial ->
            machine.updateForGeneration(id) { it.copy(transcript = partial) }
        }
        recognizer.onFinalResult = { final ->
            // Capture ends here; the service and the floating frame stay alive
            // through Agent processing, confirmation and TTS.
            service.endAudioCapture()
            if (machine.transitionForGeneration(id, VoiceCompanionPhase.TRANSCRIBING) {
                    it.copy(transcript = final, audioLevel = 0f)
                }
            ) {
                submit(final, id)
            }
        }
        recognizer.onError = { message ->
            // Keep the session and frame: the error is visible and the user
            // can retry the turn from the frame's microphone button.
            service.endAudioCapture()
            machine.fail(message, id)
        }
    }

    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) stop()
        }
    }

    private fun registerLockReceiver() {
        if (lockReceiverRegistered) return
        val registered = runCatching {
            ContextCompat.registerReceiver(appContext, lockReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        }.isSuccess
        lockReceiverRegistered = registered
    }

    private fun unregisterLockReceiver() {
        if (!lockReceiverRegistered) return
        lockReceiverRegistered = false
        runCatching { appContext.unregisterReceiver(lockReceiver) }
    }

    private fun submit(text: String, id: Long) {
        if (text.isBlank()) {
            machine.fail("متن گفتار خالی بود.", id)
            return
        }
        responseJob?.cancel()
        responseJob = scope.launch {
            try {
                if (!machine.transitionForGeneration(id, VoiceCompanionPhase.AGENT_PROCESSING)) return@launch
            val result = StringBuilder()
            var deviceActionRequired = false
            gateway.streamResponse(text).collect { event ->
                if (!machine.accepts(id)) return@collect
                when (event) {
                    is VoiceConversationEvent.Delta -> machine.updateForGeneration(id) { it.copy(assistantText = result.append(event.text).toString()) }
                    VoiceConversationEvent.Completed -> {
                        val answer = result.toString().trim()
                        if (answer.isBlank()) {
                            machine.fail("پاسخ خالی از Central Agent دریافت شد.", id)
                        } else {
                            speakAnswer(answer, id)
                        }
                    }
                    is VoiceConversationEvent.ConfirmationRequired -> machine.transitionForGeneration(id, VoiceCompanionPhase.WAITING_CONFIRMATION) {
                        it.copy(
                            confirmationPrompt = event.summary,
                            pendingConfirmation = event.pending,
                            error = if (event.pending?.isBound == true) null else "\u0627\u0637\u0644\u0627\u0639\u0627\u062a \u06a9\u0627\u0641\u06cc \u0628\u0631\u0627\u06cc \u062a\u0623\u06cc\u06cc\u062f \u0627\u0632 \u0633\u0648\u06cc \u0633\u0631\u0648\u0631 \u062f\u0631\u06cc\u0627\u0641\u062a \u0646\u0634\u062f."
                        )
                    }
                    is VoiceConversationEvent.DeviceActionRequired -> {
                        deviceActionRequired = true
                        deviceContinuationActive = true
                        machine.transitionForGeneration(id, VoiceCompanionPhase.EXECUTING) {
                            it.copy(confirmationPrompt = event.summary, pendingConfirmation = event.pending, error = null)
                        }
                    }
                    is VoiceConversationEvent.UserInputRequired -> machine.transitionForGeneration(id, VoiceCompanionPhase.WAITING_PERMISSION) {
                        it.copy(
                            confirmationPrompt = event.prompt,
                            pendingConfirmation = event.pending,
                            error = null,
                        )
                    }
                    is VoiceConversationEvent.Failed -> machine.fail(event.message, id)
                }
            }
                if (deviceActionRequired && machine.accepts(id)) {
                    continueDeviceAction(id)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (machine.accepts(id)) {
                    machine.fail(failure.message ?: "ارتباط با Central Agent برقرار نشد.", id)
                }
            }
        }
    }

    private suspend fun continueDeviceAction(id: Long) {
        when (val outcome = gateway.awaitOutcomeAfterDeviceAction()) {
            is VoiceDecisionOutcome.Reply -> {
                deviceContinuationActive = false
                val answer = outcome.text.trim()
                if (answer.isBlank()) machine.fail("The Central Agent returned an empty response.", id)
                else {
                    machine.updateForGeneration(id) { it.copy(assistantText = answer, pendingConfirmation = null, confirmationPrompt = null, error = null) }
                    speakAnswer(answer, id)
                }
            }
            is VoiceDecisionOutcome.NeedsConfirmation -> {
                deviceContinuationActive = false
                machine.transitionForGeneration(id, VoiceCompanionPhase.WAITING_CONFIRMATION) {
                    it.copy(confirmationPrompt = outcome.pending.summary, pendingConfirmation = outcome.pending, error = null)
                }
            }
            is VoiceDecisionOutcome.InProgress -> {
                // Keep EXECUTING visible. The durable AgentRun remains in the
                // store and a later resume/recovery call can continue it.
                deviceContinuationActive = true
                machine.updateForGeneration(id) { it.copy(error = null, presenceMessage = outcome.message) }
            }
            is VoiceDecisionOutcome.Failure -> {
                deviceContinuationActive = false
                machine.fail(outcome.message, id)
            }
        }
    }

    /** Reports SPEAKING only once TTS accepted playback and returns to STANDBY when it finishes. */
    private fun speakAnswer(answer: String, id: Long) {
        speechStartJob?.cancel()
        speechStartJob = null
        val playbackPending = AtomicBoolean(true)
        val callbackActive = AtomicBoolean(true)
        speech.onStarted = {
            if (callbackActive.get()) {
                playbackPending.set(false)
                speechStartJob?.cancel()
                speechStartJob = null
                machine.transitionForGeneration(id, VoiceCompanionPhase.SPEAKING)
            }
        }
        speech.onDone = {
            if (callbackActive.compareAndSet(true, false)) {
                playbackPending.set(false)
                speechStartJob?.cancel()
                speechStartJob = null
                machine.transitionForGeneration(id, VoiceCompanionPhase.STANDBY) { current -> current.copy(error = null) }
            }
        }
        speech.onError = {
            if (callbackActive.compareAndSet(true, false)) {
                playbackPending.set(false)
                speechStartJob?.cancel()
                speechStartJob = null
                machine.fail("پخش پاسخ صوتی روی این دستگاه انجام نشد.", id)
            }
        }
        speechStartJob = scope.launch {
            delay(speechStartTimeoutMs)
            if (playbackPending.compareAndSet(true, false)) {
                callbackActive.set(false)
                if (machine.accepts(id)) {
                    machine.fail("پخش پاسخ صوتی روی این دستگاه آغاز نشد.", id)
                }
            }
        }
        if (!speech.speak(answer)) {
            callbackActive.set(false)
            playbackPending.set(false)
            speechStartJob?.cancel()
            speechStartJob = null
            machine.fail("تبدیل متن به گفتار فارسی روی این دستگاه در دسترس نیست.", id)
        }
    }

    private fun stopCaptureOnly() {
        recognizer.cancel()
        service.endAudioCapture()
    }

    private fun handleServiceFailure(message: String) {
        responseJob?.cancel()
        responseJob = null
        wakeJob?.cancel()
        wakeJob = null
        recognizer.cancel()
        service.endAudioCapture()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        frameOpen = false
        service.dismissFrame()
        service.stop()
        machine.fail(message, state.value.sessionId)
    }

    private fun failEnable(message: String) {
        preferences.edit().putBoolean(KEY_ENABLED, true).commit()
        machine.enableFailed(message, keepEnabled = true)
        machine.update { it.copy(presenceMessage = presenceMessage()) }
    }

    private fun presenceMessage(): String = when {
        !wakeWordEngine.isAvailable ->
            "\u06a9\u0644\u0645\u0647\u0654 \u00ab$configuredWakePhrase\u00bb \u0630\u062e\u06cc\u0631\u0647 \u0634\u062f\u0647 \u0627\u0633\u062a\u061b ${wakeWordEngine.availabilityMessage}"
        !speakerVerificationEngine.isAvailable ->
            "\u062f\u0631 \u062d\u0627\u0644 \u06af\u0648\u0634 \u062f\u0627\u062f\u0646 \u0628\u0647 \u00ab$configuredWakePhrase\u00bb \u0647\u0633\u062a\u0645\u061b ${speakerVerificationEngine.availabilityMessage}"
        else -> "\u062f\u0631 \u062d\u0627\u0644 \u06af\u0648\u0634 \u062f\u0627\u062f\u0646 \u0628\u0647 \u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634 \u00ab$configuredWakePhrase\u00bb \u0647\u0633\u062a\u0645."
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
        /** Prevent a missing native TTS onStarted callback from hanging a turn forever. */
        const val DEFAULT_SPEECH_START_TIMEOUT_MS = 15_000L
    }
}
