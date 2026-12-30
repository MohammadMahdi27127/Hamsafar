package app.hamsafar.android.feature.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** User-facing errors shared by chat, dictation and Voice Companion. */
enum class SpeechRecognitionError(val message: String) {
    PERMISSION("اجازهٔ دسترسی به میکروفون داده نشد."),
    NO_MATCH("چیزی شنیده نشد؛ دوباره تلاش کنید."),
    SPEECH_TIMEOUT("صدایی شنیده نشد. دوباره صحبت کنید."),
    BUSY("تشخیص گفتار مشغول است. کمی بعد دوباره تلاش کنید."),
    AUDIO("میکروفون در دسترس نیست."),
    LANGUAGE_NOT_SUPPORTED("مدل فارسی tyni ASR در دسترس نیست."),
    UNAVAILABLE("موتور واقعی tyni ASR روی این نصب در دسترس نیست."),
    CANCELLED("شنیدن لغو شد."),
    UNKNOWN("تشخیص گفتار انجام نشد."),
}

/** Which surface requested the current capture (one capture at a time). */
internal enum class SttTarget { NONE, COMPOSER, VOICE }

/**
 * Shared Android speech entry point. It deliberately owns a TyniAsrEngine and
 * does not fall back to Android SpeechRecognizer or a network provider.
 */
class SpeechRecognitionController(
    private val context: Context,
    // Model extraction is deliberately deferred to TyniAsrEngine's worker.  The
    // controller is created from Compose and must never perform a 40+ MiB gzip
    // extraction on the main thread merely to render the chat screen.
    private val engine: SpeechToTextEngine = TyniAsrEngine(context),
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicLong(0L)
    private val captureActive = AtomicBoolean(false)

    var onReadyForSpeech: () -> Unit = {}
    var onAudioLevel: (Float) -> Unit = {}
    var onEndOfSpeech: () -> Unit = {}
    var onPartialResult: (String) -> Unit = {}
    var onFinalResult: (String) -> Unit = {}
    var onError: (SpeechRecognitionError) -> Unit = {}

    val isAvailable: Boolean
        get() = engine.status is SpeechEngineStatus.Ready

    fun start(localeTag: String = "fa-IR") {
        if (!captureActive.compareAndSet(false, true)) {
            onError(SpeechRecognitionError.BUSY)
            return
        }
        val run = generation.incrementAndGet()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            captureActive.set(false)
            dispatch(run) { onError(SpeechRecognitionError.PERMISSION) }
            return
        }
        if (!isAvailable) {
            captureActive.set(false)
            dispatch(run) { onError(SpeechRecognitionError.UNAVAILABLE) }
            return
        }
        val started = engine.start(
            localeTag,
            AsrRecognitionCallbacks(
                onListening = { dispatch(run) { onReadyForSpeech() } },
                onAudioLevel = { level -> dispatch(run) { onAudioLevel(level) } },
                onPartial = { text ->
                    dispatch(run) { onPartialResult(PersianTextNormalizer.normalize(text)) }
                },
                onFinal = { text ->
                    val normalized = PersianTextNormalizer.normalize(text)
                    if (generation.get() == run) captureActive.set(false)
                    if (normalized.isBlank()) dispatch(run) { onError(SpeechRecognitionError.NO_MATCH) }
                    else dispatch(run) { onFinalResult(normalized) }
                },
                onError = { message ->
                    if (generation.get() == run) captureActive.set(false)
                    dispatch(run) { onError(mapError(message)) }
                },
            ),
        )
        if (!started) {
            captureActive.set(false)
            dispatch(run) { onError(SpeechRecognitionError.UNAVAILABLE) }
        }
    }

    fun stop() {
        engine.stop()
        val run = generation.get()
        dispatch(run) { onEndOfSpeech() }
    }

    fun cancel() {
        generation.incrementAndGet()
        captureActive.set(false)
        engine.cancel()
    }

    fun release() {
        generation.incrementAndGet()
        captureActive.set(false)
        engine.release()
    }

    private fun dispatch(run: Long, action: () -> Unit) {
        mainHandler.post {
            if (generation.get() == run) action()
        }
    }

    private fun mapError(message: String): SpeechRecognitionError = when {
        message.contains("اجازه", ignoreCase = true) || message.contains("permission", ignoreCase = true) -> SpeechRecognitionError.PERMISSION
        message.contains("میکروفون", ignoreCase = true) -> SpeechRecognitionError.AUDIO
        message.contains("مشغول", ignoreCase = true) -> SpeechRecognitionError.BUSY
        message.contains("مدل", ignoreCase = true) || message.contains("native", ignoreCase = true) -> SpeechRecognitionError.UNAVAILABLE
        else -> SpeechRecognitionError.UNKNOWN
    }
}
