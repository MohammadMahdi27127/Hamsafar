package app.hamsafar.android.feature.chat

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

/** Converts assistant Markdown to concise, speakable Persian text. */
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
 * Local Mana Persian Piper engine backed by the official sherpa-onnx Android
 * AAR and fa_IR-mana-medium model. Model files are extracted once to private
 * app storage, synthesis is serialized, and no platform TTS fallback exists.
 */
class ManaPersianPiperEngine(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "hamsafar-mana-piper") }
    private val callbackHandler = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val queue = ArrayDeque<String>()
    private var workerRunning = false
    private var generation = 0L
    private var audioTrack: AudioTrack? = null
    private var ttsObject: Any? = null
    @Volatile private var released = false

    var onReady: (Boolean) -> Unit = {}
    var onStarted: () -> Unit = {}
    var onDone: () -> Unit = {}
    var onError: () -> Unit = {}

    val isAvailable: Boolean
        get() = assetBundleAvailable(context) && runCatching {
            Class.forName("com.k2fsa.sherpa.onnx.OfflineTts")
            Class.forName("com.k2fsa.sherpa.onnx.OfflineTtsConfig")
            true
        }.getOrDefault(false)

    fun speak(text: String): Boolean {
        val cleaned = MarkdownSpeech.clean(text)
        if (cleaned.isBlank() || released || !isAvailable) {
            notifyError()
            return false
        }
        synchronized(lock) {
            queue.addLast(cleaned)
            scheduleWorkerLocked()
        }
        return true
    }

    fun stop() {
        synchronized(lock) {
            generation++
            queue.clear()
            releaseTrackLocked()
        }
    }

    fun release() {
        if (released) return
        released = true
        stop()
        runCatching { ttsObject?.let { it.javaClass.getMethod("release").invoke(it) } }
        ttsObject = null
        executor.shutdownNow()
    }

    private fun scheduleWorkerLocked() {
        if (workerRunning || released) return
        workerRunning = true
        val runGeneration = generation
        executor.execute { drain(runGeneration) }
    }

    private fun drain(runGeneration: Long) {
        while (true) {
            val text = synchronized(lock) {
                if (generation != runGeneration || released) {
                    workerRunning = false
                    return
                }
                if (queue.isEmpty()) {
                    workerRunning = false
                    return
                }
                queue.removeFirst()
            }
            if (!ensureTts()) {
                notifyError()
                synchronized(lock) {
                    queue.clear()
                    workerRunning = false
                }
                return
            }
            val generated = runCatching { generate(text) }.getOrNull()
            if (generated == null || !play(generated.first, generated.second, runGeneration)) {
                if (!released && synchronized(lock) { generation == runGeneration }) notifyError()
                synchronized(lock) {
                    queue.clear()
                    workerRunning = false
                }
                return
            }
            notifyDone()
        }
    }

    private fun dispatchCallback(block: () -> Unit) {
        if (released) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            callbackHandler.post { if (!released) block() }
        }
    }

    private fun notifyReady(available: Boolean) = dispatchCallback { onReady(available) }
    private fun notifyStarted() = dispatchCallback { onStarted() }
    private fun notifyDone() = dispatchCallback { onDone() }
    private fun notifyError() = dispatchCallback { onError() }

    private fun ensureTts(): Boolean {
        if (ttsObject != null) return true
        return runCatching {
            val installDir = File(context.filesDir, "mana-piper")
            val root = File(installDir, "vits-piper-fa_IR-mana-medium")
            if (!File(root, "model.onnx").isFile || !File(root, "tokens.txt").isFile) {
                installModelArchive(installDir)
            }
            val dataDir = File(root, "espeak-ng-data")
            check(dataDir.isDirectory) { "Mana espeak data is missing" }

            val vitsClass = Class.forName("com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig")
            val vits = vitsClass.getConstructor().newInstance()
            vitsClass.getMethod("setModel", String::class.java).invoke(vits, File(root, "model.onnx").absolutePath)
            vitsClass.getMethod("setTokens", String::class.java).invoke(vits, File(root, "tokens.txt").absolutePath)
            vitsClass.getMethod("setDataDir", String::class.java).invoke(vits, dataDir.absolutePath)

            val modelClass = Class.forName("com.k2fsa.sherpa.onnx.OfflineTtsModelConfig")
            val model = modelClass.getConstructor().newInstance()
            modelClass.getMethod("setVits", vitsClass).invoke(model, vits)
            modelClass.getMethod("setNumThreads", Int::class.javaPrimitiveType).invoke(model, 2)
            modelClass.getMethod("setDebug", Boolean::class.javaPrimitiveType).invoke(model, false)
            modelClass.getMethod("setProvider", String::class.java).invoke(model, "cpu")

            val configClass = Class.forName("com.k2fsa.sherpa.onnx.OfflineTtsConfig")
            val config = configClass.getConstructor().newInstance()
            configClass.getMethod("setModel", modelClass).invoke(config, model)
            configClass.getMethod("setRuleFsts", String::class.java).invoke(config, "")
            configClass.getMethod("setRuleFars", String::class.java).invoke(config, "")

            val offlineClass = Class.forName("com.k2fsa.sherpa.onnx.OfflineTts")
            ttsObject = offlineClass
                .getConstructor(android.content.res.AssetManager::class.java, configClass)
                .newInstance(null, config)
            notifyReady(true)
            true
        }.getOrElse {
            notifyReady(false)
            false
        }
    }

    private fun generate(text: String): Pair<FloatArray, Int> {
        val tts = ttsObject ?: error("Mana Piper is not initialized")
        val generated = tts.javaClass
            .getMethod("generate", String::class.java, Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
            .invoke(tts, text, 0, 1.0f)
        val samples = generated.javaClass.getMethod("getSamples").invoke(generated) as FloatArray
        val sampleRate = generated.javaClass.getMethod("getSampleRate").invoke(generated) as Int
        return samples to sampleRate
    }

    private fun play(samples: FloatArray, sampleRate: Int, runGeneration: Long): Boolean {
        if (samples.isEmpty()) return false
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val focusAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val focusRequest = if (Build.VERSION.SDK_INT >= 26) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(focusAttributes)
                .setOnAudioFocusChangeListener { change ->
                    if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop()
                }
                .build()
        } else null
        val focusGranted = if (focusRequest != null) {
            audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        if (!focusGranted) return false

        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val minSize = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(minSize.coerceAtLeast(4096))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        synchronized(lock) {
            if (generation != runGeneration || released) {
                track.release()
                abandonFocus(audioManager, focusRequest)
                return false
            }
            audioTrack = track
        }
        return try {
            track.play()
            notifyStarted()
            val pcm = ShortArray(2048)
            var offset = 0
            while (offset < samples.size) {
                synchronized(lock) { if (generation != runGeneration || released) return false }
                val count = minOf(pcm.size, samples.size - offset)
                for (i in 0 until count) pcm[i] = (samples[offset + i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
                if (track.write(pcm, 0, count, AudioTrack.WRITE_BLOCKING) < 0) return false
                offset += count
            }
            // AudioTrack.write() only means that PCM was accepted by the
            // playback buffer.  Do not report TTS completion (or allow a next
            // queued utterance to start) until the speaker has drained it.
            val expectedFrames = samples.size
            while (track.playbackHeadPosition.toLong() < expectedFrames.toLong()) {
                synchronized(lock) { if (generation != runGeneration || released) return false }
                Thread.sleep(20L)
            }
            true
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } finally {
            synchronized(lock) {
                if (audioTrack === track) {
                    audioTrack = null
                    runCatching { track.stop() }
                    runCatching { track.release() }
                }
            }
            abandonFocus(audioManager, focusRequest)
        }
    }

    private fun abandonFocus(manager: AudioManager, request: AudioFocusRequest?) {
        if (request != null && Build.VERSION.SDK_INT >= 26) manager.abandonAudioFocusRequest(request)
        else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(null)
        }
    }

    private fun releaseTrackLocked() {
        audioTrack?.let { track ->
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
        audioTrack = null
    }

    private fun installModelArchive(installDir: File) {
        installDir.mkdirs()
        ZipInputStream(context.assets.open("vits-piper-fa_IR-mana-medium.zip")).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val target = File(installDir, entry.name).canonicalFile
                check(target.path.startsWith(installDir.canonicalPath + File.separator)) { "Invalid Mana model archive path" }
                if (entry.isDirectory) target.mkdirs() else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { output -> zip.copyTo(output) }
                }
                zip.closeEntry()
            }
        }
    }

    companion object {
        fun assetBundleAvailable(context: Context): Boolean = runCatching {
            context.assets.open("vits-piper-fa_IR-mana-medium.zip").use { it.read() >= 0 }
        }.getOrDefault(false)
    }
}

/** Existing chat API retained, now backed by the real Mana-Persian-Piper engine. */
class PersianTextToSpeech(private val context: Context) {
    private val engine = ManaPersianPiperEngine(context)

    var onReady: (Boolean) -> Unit
        get() = engine.onReady
        set(value) { engine.onReady = value }
    var onStarted: () -> Unit
        get() = engine.onStarted
        set(value) { engine.onStarted = value }
    var onDone: () -> Unit
        get() = engine.onDone
        set(value) { engine.onDone = value }
    var onError: () -> Unit
        get() = engine.onError
        set(value) { engine.onError = value }

    val persianAvailable: Boolean get() = engine.isAvailable
    fun speak(text: String): Boolean = engine.speak(text)
    fun stop() = engine.stop()
    fun release() = engine.release()
}
