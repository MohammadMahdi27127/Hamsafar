package app.hamsafar.android.feature.voice

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import app.hamsafar.android.feature.chat.PersianTextToSpeech
import app.hamsafar.android.feature.chat.SpeechRecognitionController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates one voice session and delegates language understanding to the
 * existing Central Agent gateway. Session ids fence stale callbacks from a
 * previous recognizer or response.
 */
class VoiceCompanionController(
    context: Context,
    private val scope: CoroutineScope,
    private val gateway: VoiceConversationGateway,
    private val wakeWordEngine: WakeWordEngine = UnavailableWakeWordEngine(),
    private val speakerVerificationEngine: SpeakerVerificationEngine = UnavailableSpeakerVerificationEngine(),
) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val generation = AtomicLong(0L)
    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<VoiceCompanionState> = _state.asStateFlow()

    private val recognizer = SpeechRecognitionController(appContext)
    private val speech = PersianTextToSpeech(appContext)
    private var responseJob: Job? = null

    init {
        recognizer.onPartialResult = { partial ->
            if (_state.value.phase == VoiceCompanionPhase.LISTENING) {
                _state.value = _state.value.copy(transcript = partial)
            }
        }
        recognizer.onFinalResult = { final ->
            appContext.stopVoiceCompanionService()
            val id = _state.value.sessionId
            _state.value = _state.value.copy(
                phase = VoiceCompanionPhase.TRANSCRIBING,
                transcript = final,
            )
            submit(final, id)
        }
        recognizer.onError = { error ->
            appContext.stopVoiceCompanionService()
            if (_state.value.phase != VoiceCompanionPhase.DISABLED) {
                _state.value = _state.value.copy(
                    phase = VoiceCompanionPhase.ERROR,
                    error = error.message,
                )
            }
        }
        speech.onDone = {
            if (_state.value.phase == VoiceCompanionPhase.SPEAKING) {
                _state.value = _state.value.copy(phase = VoiceCompanionPhase.READY, error = null)
            }
        }
        speech.onError = {
            _state.value = _state.value.copy(
                phase = VoiceCompanionPhase.ERROR,
                error = "پخش پاسخ صوتی روی دستگاه انجام نشد.",
            )
        }
    }

    fun enable() {
        preferences.edit().putBoolean(KEY_ENABLED, true).commit()
        appContext.startVoiceCompanionService()
        registerLockReceiver()
        _state.value = _state.value.copy(
            enabled = true,
            phase = VoiceCompanionPhase.READY,
            error = null,
            presenceMessage = presenceMessage(),
        )
    }

    fun disable() {
        val id = generation.incrementAndGet()
        responseJob?.cancel()
        responseJob = null
        recognizer.cancel()
        speech.stop()
        wakeWordEngine.stop()
        unregisterLockReceiver()
        preferences.edit().putBoolean(KEY_ENABLED, false).commit()
        appContext.stopVoiceCompanionService()
        _state.value = VoiceCompanionState(
            phase = VoiceCompanionPhase.DISABLED,
            enabled = false,
            sessionId = id,
            presenceMessage = presenceMessage(),
        )
    }

    fun destroy() {
        disable()
        speech.release()
    }

    /** Manual, explicit turn entry point. Wake-word activation remains blocked until a real local model is supplied. */
    fun startExplicitTurn() {
        if (!_state.value.enabled) return
        if (!isDeviceUnlocked()) {
            _state.value = _state.value.copy(phase = VoiceCompanionPhase.ERROR, error = "برای استفاده از Voice Companion ابتدا قفل دستگاه را باز کنید.")
            return
        }
        if (!hasMicrophonePermission()) {
            _state.value = _state.value.copy(phase = VoiceCompanionPhase.ERROR, error = "اجازه میکروفون لازم است.")
            return
        }
        responseJob?.cancel()
        speech.stop()
        val id = generation.incrementAndGet()
        _state.value = _state.value.copy(
            phase = VoiceCompanionPhase.LISTENING,
            transcript = "",
            assistantText = "",
            error = null,
            sessionId = id,
            presenceMessage = presenceMessage(),
        )
        appContext.startVoiceCompanionService()
        registerLockReceiver()
        recognizer.start()
    }

    fun stop() {
        generation.incrementAndGet()
        recognizer.cancel()
        speech.stop()
        responseJob?.cancel()
        unregisterLockReceiver()
        appContext.stopVoiceCompanionService()
        if (_state.value.enabled) _state.value = _state.value.copy(phase = VoiceCompanionPhase.READY)
    }

    /**
     * Approves the pending Agent confirmation surfaced by the gateway. The
     * decision is applied on Android and the Agent is told; the exact action,
     * target and payload stay bound to the backend invocation (input hash +
     * one-time token), so a changed payload invalidates the old authorization.
     */
    fun confirmPendingAction() {
        val id = _state.value.sessionId
        _state.value = _state.value.copy(phase = VoiceCompanionPhase.PROCESSING, confirmationPrompt = null)
        responseJob = scope.launch {
            val resolved = gateway.resolveConfirmation(true)
            if (id != _state.value.sessionId) return@launch
            _state.value = _state.value.copy(
                phase = VoiceCompanionPhase.READY,
                error = if (resolved) null else "تأیید عملیات از سوی Central Agent پذیرفته نشد.",
            )
        }
    }

    fun rejectPendingAction() {
        val id = _state.value.sessionId
        _state.value = _state.value.copy(phase = VoiceCompanionPhase.READY, confirmationPrompt = null)
        responseJob = scope.launch {
            gateway.resolveConfirmation(false)
            if (id != _state.value.sessionId) return@launch
            _state.value = _state.value.copy(phase = VoiceCompanionPhase.READY)
        }
    }

    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // Lock/screen-off must stop wake-word listening and capture.
            if (intent?.action == Intent.ACTION_SCREEN_OFF) stop()
        }
    }

    private fun registerLockReceiver() {
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                lockReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
    }

    private fun unregisterLockReceiver() {
        runCatching { appContext.unregisterReceiver(lockReceiver) }
    }

    private fun submit(text: String, id: Long) {
        if (text.isBlank()) return
        responseJob?.cancel()
        responseJob = scope.launch {
            if (id != _state.value.sessionId) return@launch
            _state.value = _state.value.copy(phase = VoiceCompanionPhase.PROCESSING, error = null)
            val result = StringBuilder()
            gateway.streamResponse(text).collect { event ->
                if (id != _state.value.sessionId) return@collect
                when (event) {
                    is VoiceConversationEvent.Delta -> {
                        result.append(event.text)
                        _state.value = _state.value.copy(assistantText = result.toString())
                    }
                    VoiceConversationEvent.Completed -> {
                        val answer = result.toString().trim()
                        if (answer.isBlank()) {
                            _state.value = _state.value.copy(phase = VoiceCompanionPhase.ERROR, error = "پاسخ خالی از Central Agent دریافت شد.")
                        } else if (!speech.speak(answer)) {
                            _state.value = _state.value.copy(phase = VoiceCompanionPhase.ERROR, error = "گویش فارسی روی این دستگاه در دسترس نیست.")
                        } else {
                            _state.value = _state.value.copy(phase = VoiceCompanionPhase.SPEAKING)
                        }
                    }
                    is VoiceConversationEvent.ConfirmationRequired -> {
                        _state.value = _state.value.copy(
                            phase = VoiceCompanionPhase.CONFIRMATION_REQUIRED,
                            confirmationPrompt = event.summary,
                            error = null,
                        )
                    }
                    is VoiceConversationEvent.Failed -> {
                        _state.value = _state.value.copy(phase = VoiceCompanionPhase.ERROR, error = event.message)
                    }
                }
            }
        }
    }

    private fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun isDeviceUnlocked(): Boolean =
        (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive == true &&
            !appContext.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked

    private fun initialState(): VoiceCompanionState {
        val enabled = preferences.getBoolean(KEY_ENABLED, false)
        return VoiceCompanionState(
            phase = if (enabled) VoiceCompanionPhase.READY else VoiceCompanionPhase.DISABLED,
            enabled = enabled,
            presenceMessage = presenceMessage(),
        )
    }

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





