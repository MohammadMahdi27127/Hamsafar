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

/** Coordinates one voice session through the single authoritative state machine. */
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
    private val preferences = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var responseJob: Job? = null
    private val frameStateJob: Job = scope.launch { machine.state.collect(service::updateFrameState) }
    val state: StateFlow<VoiceCompanionState> = machine.state

    init {
        speech.onDone = {}
        speech.onError = {}
        service.onStopRequested = ::disable
        service.onServiceUnavailable = ::handleServiceFailure
        service.onFrameCancelRequested = ::stop
        service.onFrameDismissRequested = ::stop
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
                        machine.enableSucceeded("Manual mode enabled; wake-word listening is unavailable.")
                        registerLockReceiver()
                    }
                }
            }
        }
    }

    fun disable() {
        responseJob?.cancel()
        responseJob = null
        recognizer.cancel()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        service.stop()
        preferences.edit().putBoolean(KEY_ENABLED, false).commit()
        machine.disable()
    }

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
        responseJob?.cancel()
        speech.stop()
        val id = machine.beginSession() ?: return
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
        service.stop()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        service.stop()
        machine.cancel(VoiceCompanionPhase.ERROR, clearError = false)
        machine.fail(failure)
    }

    fun stop() {
        responseJob?.cancel()
        responseJob = null
        recognizer.cancel()
        service.endAudioCapture()
        service.stop()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        service.stop()
        val target = when {
            !state.value.enabled -> VoiceCompanionPhase.DISABLED
            wakeWordEngine.isAvailable && speakerVerificationEngine.isAvailable -> VoiceCompanionPhase.ARMED
            else -> VoiceCompanionPhase.ERROR
        }
        machine.cancel(targetPhase = target, clearError = target != VoiceCompanionPhase.ERROR)
    }

    fun confirmPendingAction() {
        val id = state.value.sessionId
        if (!machine.transitionForGeneration(id, VoiceCompanionPhase.AGENT_PROCESSING) { it.copy(confirmationPrompt = null) }) return
        responseJob = scope.launch {
            val resolved = gateway.resolveConfirmation(true)
            if (!machine.accepts(id)) return@launch
            if (resolved) machine.cancel(idlePhase(), clearError = true)
            else machine.fail("تأیید عملیات از سوی Central Agent پذیرفته نشد.", id)
        }
    }

    fun rejectPendingAction() {
        val id = state.value.sessionId
        if (!machine.accepts(id)) return
        responseJob = scope.launch {
            gateway.resolveConfirmation(false)
            if (!machine.accepts(id)) return@launch
            machine.cancel(idlePhase(), clearError = true)
        }
    }

    private fun configureRecognizerCallbacks(id: Long) {
        recognizer.onListening = {
            machine.transitionForGeneration(id, VoiceCompanionPhase.LISTENING) {
                it.copy(transcript = "", assistantText = "", error = null, presenceMessage = presenceMessage())
            }
        }
        recognizer.onAudioLevel = { level ->
            machine.updateForGeneration(id) { it.copy(audioLevel = level.coerceIn(0f, 1f)) }
        }
        recognizer.onPartialResult = { partial ->
            machine.updateForGeneration(id) { it.copy(transcript = partial) }
        }
        recognizer.onFinalResult = { final ->
            service.endAudioCapture()
            service.stop()
            unregisterLockReceiver()
            if (machine.transitionForGeneration(id, VoiceCompanionPhase.TRANSCRIBING) { it.copy(transcript = final) }) {
                submit(final, id)
            }
        }
        recognizer.onError = { message ->
            service.endAudioCapture()
            service.stop()
            unregisterLockReceiver()
            machine.fail(message, id)
        }
    }

    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) stop()
        }
    }

    private fun registerLockReceiver() {
        runCatching {
            ContextCompat.registerReceiver(appContext, lockReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    private fun unregisterLockReceiver() {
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
                            machine.fail("Empty response from Central Agent.", id)
                        } else {
                            speech.onDone = { machine.transitionForGeneration(id, VoiceCompanionPhase.STANDBY) { current -> current.copy(error = null) } }
                            speech.onError = { machine.fail("Speech playback failed on this device.", id) }
                            if (machine.transitionForGeneration(id, VoiceCompanionPhase.SPEAKING)) {
                                if (!speech.speak(answer)) machine.fail("Persian speech is unavailable on this device.", id)
                            }
                        }
                    }
                    is VoiceConversationEvent.ConfirmationRequired -> machine.transitionForGeneration(id, VoiceCompanionPhase.WAITING_CONFIRMATION) { it.copy(confirmationPrompt = event.summary, error = null) }
                    is VoiceConversationEvent.Failed -> machine.fail(event.message, id)
                }
            }
        }
    }

    private fun stopCaptureOnly() {
        recognizer.cancel()
        service.endAudioCapture()
        unregisterLockReceiver()
        service.stop()
    }

    private fun handleServiceFailure(message: String) {
        responseJob?.cancel()
        responseJob = null
        recognizer.cancel()
        service.endAudioCapture()
        service.stop()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        machine.fail(message, state.value.sessionId)
    }

    private fun failEnable(message: String) {
        preferences.edit().putBoolean(KEY_ENABLED, true).commit()
        machine.enableFailed(message, keepEnabled = true)
        machine.update { it.copy(presenceMessage = presenceMessage()) }
    }

    private fun idlePhase(): VoiceCompanionPhase = VoiceCompanionPhase.STANDBY

    private fun presenceMessage(): String = when {
        !wakeWordEngine.isAvailable -> wakeWordEngine.availabilityMessage
        !speakerVerificationEngine.isAvailable -> speakerVerificationEngine.availabilityMessage
        else -> "آماده‌باش محلی فعال است؛ دستگاه باید باز بماند."
    }

    private companion object {
        const val PREFS = "hamsafar_voice_companion"
        const val KEY_ENABLED = "enabled"
    }
}
