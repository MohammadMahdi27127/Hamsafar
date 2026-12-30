package app.hamsafar.android.feature.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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
) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(VoiceCompanionPreferences.PREFERENCES_NAME, Context.MODE_PRIVATE)
    val configuredWakePhrase: String
        get() = VoiceCompanionPreferences.normalizeWakePhrase(
            preferences.getString(VoiceCompanionPreferences.WAKE_PHRASE_KEY, null).orEmpty(),
        ) ?: VoiceCompanionPreferences.DEFAULT_WAKE_PHRASE
    private var responseJob: Job? = null
    private var lockReceiverRegistered = false
    private val frameStateJob: Job = scope.launch { machine.state.collect(service::updateFrameState) }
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

    fun enable() {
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
                        machine.enableSucceeded(presenceMessage())
                        registerLockReceiver()
                    }
                }
            }
        }
    }

    /** Full shutdown: user disabled the feature (toggle, notification action or frame close). */
    fun disable() {
        responseJob?.cancel()
        responseJob = null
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

    fun destroy() {
        disable()
        frameStateJob.cancel()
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
        enable()
        scope.launch {
            val enabledState = state.first { it.phase != VoiceCompanionPhase.ELIGIBILITY_CHECK }
            if (enabledState.enabled && enabledState.phase == VoiceCompanionPhase.STANDBY) startExplicitTurn()
        }
    }

    /** Manual activation is available while local wake/speaker models are blocked. */
    fun startExplicitTurn() {
        val current = state.value
        if (!current.enabled || current.phase == VoiceCompanionPhase.CLOSED) return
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
        recognizer.cancel()
        service.endAudioCapture()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        service.dismissFrame()
        service.stop()
        machine.cancel(VoiceCompanionPhase.ERROR, clearError = false)
        machine.fail(failure)
    }

    /**
     * Cancel the current conversation turn but keep the service and the
     * floating frame alive: the user can start another turn with the frame's
     * microphone button without a new service startup. When the feature is
     * not enabled this behaves as a full stop.
     */
    fun stop() {
        responseJob?.cancel()
        responseJob = null
        recognizer.cancel()
        service.endAudioCapture()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        val enabled = state.value.enabled
        machine.cancel(targetPhase = if (enabled) VoiceCompanionPhase.STANDBY else VoiceCompanionPhase.DISABLED)
        if (!enabled) {
            service.dismissFrame()
            service.stop()
        }
    }

    fun confirmPendingAction() {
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
            val resolved = gateway.resolveConfirmation(true)
            if (!machine.accepts(id)) return@launch
            if (!resolved) {
                machine.fail("تأیید عملیات از سوی Central Agent پذیرفته نشد.", id)
                return@launch
            }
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
                is VoiceDecisionOutcome.Failure -> machine.fail(outcome.message, id)
            }
        }
    }

    fun rejectPendingAction() {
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
            val resolved = gateway.resolveConfirmation(false)
            if (!machine.accepts(id)) return@launch
            if (!resolved) {
                machine.fail("رد عملیات از سوی Central Agent پذیرفته نشد.", id)
                return@launch
            }
            machine.cancel(VoiceCompanionPhase.STANDBY, clearError = true)
            machine.update { it.copy(presenceMessage = "درخواست شما رد شد و عملیاتی اجرا نشد.") }
        }
    }

    private fun configureRecognizerCallbacks(id: Long) {
        recognizer.onListening = {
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
            if (!machine.transitionForGeneration(id, VoiceCompanionPhase.AGENT_PROCESSING)) return@launch
            val result = StringBuilder()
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
                    is VoiceConversationEvent.DeviceActionRequired -> machine.transitionForGeneration(id, VoiceCompanionPhase.WAITING_PERMISSION) {
                        it.copy(
                            confirmationPrompt = event.summary,
                            pendingConfirmation = event.pending,
                            error = "\u0627\u062c\u0631\u0627\u06cc \u0627\u0628\u0632\u0627\u0631 \u062f\u0633\u062a\u06af\u0627\u0647 \u062f\u0631 \u0645\u0633\u06cc\u0631 \u062c\u0627\u0631\u06cc \u0648\u0635\u0644 \u0646\u06cc\u0633\u062a."
                        )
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
        }
    }

    /** Reports SPEAKING only once TTS accepted playback and returns to STANDBY when it finishes. */
    private fun speakAnswer(answer: String, id: Long) {
        speech.onDone = { machine.transitionForGeneration(id, VoiceCompanionPhase.STANDBY) { current -> current.copy(error = null) } }
        speech.onError = { machine.fail("پخش پاسخ صوتی روی این دستگاه انجام نشد.", id) }
        if (machine.transitionForGeneration(id, VoiceCompanionPhase.SPEAKING)) {
            if (!speech.speak(answer)) machine.fail("تبدیل متن به گفتار فارسی روی این دستگاه در دسترس نیست.", id)
        }
    }

    private fun stopCaptureOnly() {
        recognizer.cancel()
        service.endAudioCapture()
    }

    private fun handleServiceFailure(message: String) {
        responseJob?.cancel()
        responseJob = null
        recognizer.cancel()
        service.endAudioCapture()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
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
        !wakeWordEngine.isAvailable -> "\u06a9\u0644\u0645\u0647\u0654 \u00ab$configuredWakePhrase\u00bb \u0630\u062e\u06cc\u0631\u0647 \u0634\u062f\u0647 \u0627\u0633\u062a\u061b ${wakeWordEngine.availabilityMessage}"
        !speakerVerificationEngine.isAvailable -> speakerVerificationEngine.availabilityMessage
        else -> "آماده‌باش محلی فعال است؛ دستگاه باید باز بماند."
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
    }
}
