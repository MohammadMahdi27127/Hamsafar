package app.hamsafar.android

import android.content.Context
import app.hamsafar.android.feature.chat.PersianTextToSpeech
import app.hamsafar.android.feature.voice.VoiceSpeechRecognizer
import app.hamsafar.android.feature.voice.VoiceSpeechSynthesizer
import app.hamsafar.android.feature.chat.SpeechRecognitionController

/** Adapters keep the controller independent from concrete Chat speech classes. */
class AndroidVoiceSpeechRecognizer(context: Context) : VoiceSpeechRecognizer {
    private val delegate = SpeechRecognitionController(context)

    override var onListening: () -> Unit
        get() = delegate.onReadyForSpeech
        set(value) { delegate.onReadyForSpeech = value }
    override var onAudioLevel: (Float) -> Unit
        get() = delegate.onAudioLevel
        set(value) { delegate.onAudioLevel = value }
    override var onPartialResult: (String) -> Unit
        get() = delegate.onPartialResult
        set(value) { delegate.onPartialResult = value }
    override var onFinalResult: (String) -> Unit
        get() = delegate.onFinalResult
        set(value) { delegate.onFinalResult = value }
    private var errorHandler: (String) -> Unit = {}
    override var onError: (String) -> Unit
        get() = errorHandler
        set(value) {
            errorHandler = value
            delegate.onError = { errorHandler(it.message) }
        }

    override fun start(): Boolean {
        if (!delegate.isAvailable) {
            onError("تشخیص گفتار روی این دستگاه در دسترس نیست.")
            return false
        }
        delegate.start()
        return true
    }

    override fun cancel() = delegate.cancel()
    override fun release() = delegate.release()
}

class AndroidVoiceSpeechSynthesizer(context: Context) : VoiceSpeechSynthesizer {
    private val delegate = PersianTextToSpeech(context)

    override var onStarted: () -> Unit
        get() = delegate.onStarted
        set(value) { delegate.onStarted = value }
    override var onDone: () -> Unit
        get() = delegate.onDone
        set(value) { delegate.onDone = value }
    override var onError: () -> Unit
        get() = delegate.onError
        set(value) { delegate.onError = value }

    override fun speak(text: String): Boolean = delegate.speak(text)
    override fun stop() = delegate.stop()
    override fun release() = delegate.release()
}
