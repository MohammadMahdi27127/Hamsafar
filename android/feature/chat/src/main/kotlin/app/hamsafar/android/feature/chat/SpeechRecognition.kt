package app.hamsafar.android.feature.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

enum class SpeechRecognitionError(val message: String) {    PERMISSION("اجازه دسترسی به میکروفون داده نشد."),
    NO_MATCH("چیزی شنیده نشد؛ دوباره تلاش کنید."),
    SPEECH_TIMEOUT("صدایی شنیده نشد. دوباره صحبت کنید."),
    NETWORK("برای تشخیص گفتار اتصال شبکه لازم است."),
    BUSY("تشخیص گفتار مشغول است. کمی بعد دوباره تلاش کنید."),
    SERVER("سرویس تشخیص گفتار پاسخ نداد."),
    AUDIO("میکروفون در دسترس نیست."),
    LANGUAGE_NOT_SUPPORTED("تشخیص گفتار فارسی روی این دستگاه نصب نیست."),
    UNAVAILABLE("تشخیص گفتار روی این دستگاه در دسترس نیست."),
    CANCELLED("شنیدن لغو شد."),
    UNKNOWN("تشخیص گفتار انجام نشد."),
}

/** Which surface requested the current capture (one capture at a time). */
internal enum class SttTarget { NONE, COMPOSER, VOICE }

/**
 * Thin lifecycle wrapper around Android [SpeechRecognizer].
 *
 * - One capture at a time; the recognizer is created per capture and
 *   destroyed on result/error/cancel (never left listening).
 * - Persian (`fa-IR`) is requested, but platform/service support is
 *   reported through errors instead of being assumed.
 * - Raw audio is never recorded or retained by the app.
 */
class SpeechRecognitionController(private val context: Context) {

    var onReadyForSpeech: () -> Unit = {}
    var onAudioLevel: (Float) -> Unit = {}
    var onEndOfSpeech: () -> Unit = {}
    var onPartialResult: (String) -> Unit = {}
    var onFinalResult: (String) -> Unit = {}
    var onError: (SpeechRecognitionError) -> Unit = {}

    private var recognizer: SpeechRecognizer? = null
    private var active = false

    val isAvailable: Boolean
        get() = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

    fun start(localeTag: String = PERSIAN_LOCALE) {
        if (active) {
            onError(SpeechRecognitionError.BUSY)
            return
        }
        if (!isAvailable) {
            onError(SpeechRecognitionError.UNAVAILABLE)
            return
        }
        val created = runCatching {
            SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        }.getOrNull()
        if (created == null) {
            onError(SpeechRecognitionError.UNAVAILABLE)
            return
        }
        active = true
        created.setRecognitionListener(listener)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        val started = runCatching { created.startListening(intent) }.isSuccess
        if (!started) {
            finish()
            onError(SpeechRecognitionError.UNAVAILABLE)
        }
    }

    /** Stops recording but still delivers a final result when available. */
    fun stop() {
        recognizer?.let { runCatching { it.stopListening() } }
    }

    /** Aborts immediately; no result callbacks after this. */
    fun cancel() {
        if (!active) return
        active = false
        recognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        recognizer = null
    }

    fun release() = cancel()

    private fun finish() {
        active = false
        recognizer?.let { runCatching { it.destroy() } }
        recognizer = null
    }

    private fun deliverFinal(text: String) {
        if (!active) return
        finish()
        if (text.isNotBlank()) onFinalResult(text.trim()) else onError(SpeechRecognitionError.NO_MATCH)
    }

    private fun deliverError(error: SpeechRecognitionError) {
        if (!active) return
        finish()
        onError(error)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (active) this@SpeechRecognitionController.onReadyForSpeech()
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            if (active && rmsdB.isFinite()) {
                // Android supplies the recognizer's live RMS estimate in dB.
                // Normalize only for presentation; no audio samples are retained.
                onAudioLevel(((rmsdB + 2f) / 14f).coerceIn(0f, 1f))
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (active) this@SpeechRecognitionController.onEndOfSpeech()
        }

        override fun onError(error: Int) {
            deliverError(
                when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechRecognitionError.PERMISSION
                    SpeechRecognizer.ERROR_NO_MATCH -> SpeechRecognitionError.NO_MATCH
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechRecognitionError.SPEECH_TIMEOUT
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> SpeechRecognitionError.NETWORK
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> SpeechRecognitionError.BUSY
                    SpeechRecognizer.ERROR_SERVER -> SpeechRecognitionError.SERVER
                    SpeechRecognizer.ERROR_AUDIO -> SpeechRecognitionError.AUDIO
                    SpeechRecognizer.ERROR_CLIENT -> SpeechRecognitionError.CANCELLED
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> SpeechRecognitionError.LANGUAGE_NOT_SUPPORTED
                    else -> SpeechRecognitionError.UNKNOWN
                }
            )
        }

        override fun onResults(results: Bundle?) {
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
            deliverFinal(text)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (active) {
                partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let(onPartialResult)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private companion object {
        const val PERSIAN_LOCALE = "fa-IR"
    }
}
