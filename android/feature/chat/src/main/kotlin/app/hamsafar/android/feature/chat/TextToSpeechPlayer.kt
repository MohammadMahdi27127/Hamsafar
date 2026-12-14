package app.hamsafar.android.feature.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Converts assistant Markdown into clean, speakable Persian text.
 * Fenced code (including the structured-question payload) is removed,
 * table delimiters / link syntax / emphasis markers are stripped, and
 * wording is preserved.
 */
internal object MarkdownSpeech {

    private val fencedCode = Regex("```[\\s\\S]*?```")
    private val htmlTags = Regex("<[^>]+>")
    private val images = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val links = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val heading = Regex("^\\s{0,3}#{1,6}\\s*", RegexOption.MULTILINE)
    private val blockQuote = Regex("^\\s{0,3}>\\s?", RegexOption.MULTILINE)
    private val listMarker = Regex("^\\s*(?:[-*+]|\\d+[.)])\\s+", RegexOption.MULTILINE)
    private val tableDivider = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(?:\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$", RegexOption.MULTILINE)
    private val horizontalRule = Regex("^\\s*(?:-{3,}|\\*{3,}|_{3,})\\s*$", RegexOption.MULTILINE)
    private val inlineCode = Regex("`([^`]+)`")
    private val emphasis = Regex("(\\*\\*|__|~~|\\*|_)")
    private val spaces = Regex("[ \\t\\u00A0]+")
    private val blankLines = Regex("\\n{2,}")

    fun clean(markdown: String): String {
        var text = markdown
            .replace(fencedCode, " ")
            .replace(htmlTags, " ")
            .replace(images) { it.groupValues.getOrElse(1) { "" } }
            .replace(links) { it.groupValues.getOrElse(1) { "" } }
            .replace(tableDivider, " ")
            .replace(horizontalRule, " ")
            .replace(heading, "")
            .replace(blockQuote, "")
            .replace(listMarker, "")
            .replace(inlineCode, "$1")
            .replace(emphasis, "")
            .replace("|", "، ")
        text = text.replace(spaces, " ").replace(blankLines, "\n").trim()
        return text
    }
}

/**
 * Android [TextToSpeech] wrapper for Persian assistant playback.
 *
 * - Initializes asynchronously; [persianAvailable] stays null until the
 *   engine answers, then reports whether fa-IR is actually installed.
 * - Never overlaps with microphone capture (the caller only speaks after
 *   recognition has finished).
 * - Long responses are split into utterances; [onDone] fires after the
 *   last chunk.
 */
class PersianTextToSpeech(private val context: Context) {

    var onReady: (Boolean) -> Unit = {}
        set(value) {
            field = value
            persianAvailable?.let(value)
        }
    var onDone: () -> Unit = {}
    var onError: (() -> Unit) = {}

    private var engine: TextToSpeech? = null
    private var pendingInitStatus: Int? = null
    private var lastUtteranceId: String? = null
    private var released = false

    private var candidates: List<String?> = emptyList()
    private var candidateIndex = 0
    private var generation = 0

    var persianAvailable: Boolean? = null
        private set

    /** Engine package that answered in Persian, or null while undecided. */
    var enginePackage: String? = null
        private set

    init {
        startEngine()
    }

    /**
     * Persian voice data is not part of every installed engine (Google TTS
     * ships it without fa-IR). Try the system default first, then every
     * installed TTS engine, and keep the first one that reports fa support.
     */
    private fun startEngine() {
        candidates = buildCandidates()
        candidateIndex = 0
        tryNextEngine()
    }

    private fun buildCandidates(): List<String?> {
        val result = mutableListOf<String?>(null)
        val services = runCatching {
            context.packageManager.queryIntentServices(
                Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE),
                0,
            )
        }.getOrDefault(emptyList())
        services.mapNotNull { it.serviceInfo?.packageName }
            .filter { it.isNotBlank() }
            .distinct()
            .forEach { result += it }
        android.util.Log.i("HamsafarTts", "candidates=$result")
        return result
    }

    private fun tryNextEngine() {
        if (released) return
        if (candidateIndex >= candidates.size) {
            persianAvailable = false
            onReady(false)
            return
        }
        val name = candidates[candidateIndex]
        generation++
        val attempt = generation
        engine = TextToSpeech(
            context.applicationContext,
            { status -> if (attempt == generation) handleInit(status) },
            name,
        )
        pendingInitStatus?.let {
            pendingInitStatus = null
            handleInit(it)
        }
    }

    private fun handleInit(status: Int) {
        android.util.Log.i("HamsafarTts", "init engine=${candidates.getOrNull(candidateIndex)} status=$status")
        if (engine == null) {
            pendingInitStatus = status
            return
        }
        if (status != TextToSpeech.SUCCESS) {
            discardAndTryNext()
            return
        }
        engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                if (utteranceId != null && utteranceId == lastUtteranceId) onDone()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                onError()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                onError()
            }
        })
        if (applyPersianLanguage()) {
            enginePackage = candidates[candidateIndex]
            onReady(true)
        } else {
            discardAndTryNext()
        }
    }

    private fun discardAndTryNext() {
        val old = engine
        engine = null
        runCatching { old?.shutdown() }
        candidateIndex++
        tryNextEngine()
    }

    private fun applyPersianLanguage(): Boolean {
        val tts = engine ?: return false
        val locales = listOf(
            Locale("fa", "IR"),
            Locale("fa"),
            Locale.forLanguageTag("fa-IR"),
        )
        var chosen: Locale? = null
        var lastResult = TextToSpeech.LANG_NOT_SUPPORTED
        for (locale in locales) {
            val result = runCatching { tts.setLanguage(locale) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            lastResult = result
            if (result >= TextToSpeech.LANG_AVAILABLE) {
                chosen = locale
                break
            }
        }
        if (chosen == null) {
            android.util.Log.w("HamsafarTts", "no fa on ${candidates.getOrNull(candidateIndex)} last=$lastResult")
            persianAvailable = false
            return lastResult >= TextToSpeech.LANG_AVAILABLE
        }
        runCatching {
            tts.voices
                ?.firstOrNull {
                    it.locale.language.equals("fa", ignoreCase = true) &&
                        !it.isNetworkConnectionRequired
                }
                ?.let { voice -> tts.voice = voice }
        }
        persianAvailable = true
        android.util.Log.i("HamsafarTts", "fa ok on ${candidates.getOrNull(candidateIndex)}")
        runCatching { tts.setSpeechRate(0.95f) }
        return true
    }

    /** Speaks cleaned text. Returns false when Persian TTS is unavailable. */
    fun speak(text: String): Boolean {
        val tts = engine ?: return false
        if (persianAvailable != true) return false
        val clean = MarkdownSpeech.clean(text)
        if (clean.isBlank()) return false
        val chunks = chunk(clean)
        if (chunks.isEmpty()) return false
        runCatching { tts.stop() }
        lastUtteranceId = "hamsafar-${chunks.lastIndex}"
        chunks.forEachIndexed { index, chunk ->
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "hamsafar-$index")
            }
            val result = runCatching {
                tts.speak(chunk, TextToSpeech.QUEUE_ADD, params, "hamsafar-$index")
            }.getOrDefault(TextToSpeech.ERROR)
            if (result != TextToSpeech.SUCCESS) {
                onError()
                return false
            }
        }
        return true
    }

    fun stop() {
        runCatching { engine?.stop() }
    }

    fun release() {
        if (released) return
        released = true
        runCatching { engine?.stop() }
        runCatching { engine?.shutdown() }
        engine = null
    }

    private fun chunk(text: String): List<String> {
        if (text.length <= MAX_CHUNK) return listOf(text)
        val chunks = mutableListOf<String>()
        var remaining = text
        while (remaining.length > MAX_CHUNK) {
            val window = remaining.take(MAX_CHUNK)
            val splitAt = listOf(
                window.lastIndexOf('.'),
                window.lastIndexOf('؟'),
                window.lastIndexOf('!'),
                window.lastIndexOf('\n'),
                window.lastIndexOf(' '),
            ).maxOrNull()?.takeIf { it > MAX_CHUNK / 3 } ?: MAX_CHUNK
            chunks += remaining.take(splitAt).trim()
            remaining = remaining.drop(splitAt).trimStart()
        }
        if (remaining.isNotBlank()) chunks += remaining
        return chunks.filter { it.isNotBlank() }
    }

    private companion object {
        const val MAX_CHUNK = 3200
    }
}
