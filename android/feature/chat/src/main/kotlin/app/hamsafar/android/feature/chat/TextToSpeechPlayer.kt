package app.hamsafar.android.feature.chat

import android.content.Context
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
    var onDone: () -> Unit = {}
    var onError: (() -> Unit) = {}

    private var engine: TextToSpeech? = null
    private var pendingInitStatus: Int? = null
    private var lastUtteranceId: String? = null
    private var released = false

    var persianAvailable: Boolean? = null
        private set

    init {
        startEngine()
    }

    private fun startEngine() {
        val created = TextToSpeech(context.applicationContext) { status -> handleInit(status) }
        engine = created
        pendingInitStatus?.let { handleInit(it) }
    }

    private fun handleInit(status: Int) {
        if (engine == null) {
            pendingInitStatus = status
            return
        }
        if (status != TextToSpeech.SUCCESS) {
            persianAvailable = false
            onReady(false)
            return
        }
        applyPersianLanguage()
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
        onReady(persianAvailable == true)
    }

    private fun applyPersianLanguage() {
        val tts = engine ?: return
        val result = runCatching { tts.setLanguage(Locale("fa", "IR")) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        persianAvailable = result >= TextToSpeech.LANG_AVAILABLE
        runCatching { tts.setSpeechRate(0.95f) }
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
