package app.hamsafar.android.feature.chat

import android.Manifest
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Process
import android.os.Handler
import android.os.Looper
import app.hamsafar.android.core.common.VoiceRuntimeReadiness
import java.io.BufferedInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Provider-neutral status for the locally installed speech engine. */
sealed interface SpeechEngineStatus {
    data object Ready : SpeechEngineStatus
    data class Unavailable(val reason: String) : SpeechEngineStatus
}

data class AsrRecognitionCallbacks(
    val onListening: () -> Unit = {},
    val onAudioLevel: (Float) -> Unit = {},
    /** Raw PCM samples for an explicitly authorized local audio consumer. */
    val onPcm: (FloatArray) -> Unit = {},
    val onPartial: (String) -> Unit = {},
    val onFinal: (String) -> Unit = {},
    val onError: (String) -> Unit = {},
)

/** Callbacks for the process-wide microphone capture owner without ASR. */
data class PcmCaptureCallbacks(
    val onListening: () -> Unit = {},
    val onAudioLevel: (Float) -> Unit = {},
    val onPcm: (FloatArray) -> Unit = {},
    val onError: (String) -> Unit = {},
)

/**
 * The one authoritative AudioRecord owner. Acoustic consumers such as the
 * sherpa-onnx KWS wake engine use this contract instead of creating a second
 * recorder.
 */
interface PcmCaptureSession {
    fun stop()
    fun cancel()
}

interface PcmCaptureOwner {
    /** Legacy boolean entry point retained for existing speech consumers. */
    fun startCapture(callbacks: PcmCaptureCallbacks): Boolean

    /** Session-scoped capture handle for acoustic consumers. */
    fun startCaptureSession(callbacks: PcmCaptureCallbacks): PcmCaptureSession? =
        if (startCapture(callbacks)) {
            object : PcmCaptureSession {
                override fun stop() = stopCapture()
                override fun cancel() = cancelCapture()
            }
        } else {
            null
        }

    fun stopCapture()
    fun cancelCapture()
}

/** Shared speech-to-text contract used by chat, dictation and Voice Companion. */
interface SpeechToTextEngine {
    val status: SpeechEngineStatus
    fun start(localeTag: String = "fa-IR", callbacks: AsrRecognitionCallbacks): Boolean
    fun stop()
    fun cancel()
    fun release()
}

/**
 * Process-wide Tyni runtime shared by every microphone surface (chat voice,
 * composer dictation and Voice Companion). One native model instance serves
 * all of them; the engine's single-session guard is therefore also the
 * cross-surface microphone owner (a second surface gets BUSY instead of a
 * second AudioRecord). Callers never release this instance: it lives for the
 * process, matching the app's existing lifecycle.
 */
object SharedTyniAsrEngine {
    @Volatile
    private var instance: SpeechToTextEngine? = null

    fun get(context: Context): SpeechToTextEngine {
        val current = instance
        if (current != null) return current
        return synchronized(this) {
            val existing = instance
            if (existing != null) {
                existing
            } else {
                TyniAsrEngine(context.applicationContext).also { instance = it }
            }
        }
    }

    /** The concrete runtime, when it has already been created. */
    fun runtime(): TyniAsrEngine? = instance as? TyniAsrEngine

    /**
     * Typed readiness of the shared runtime. [VoiceRuntimeReadiness.NotConfigured]
     * until [verifyRuntime] has actually probed the native runtime.
     */
    fun readiness(): VoiceRuntimeReadiness = runtime()?.readiness?.value ?: VoiceRuntimeReadiness.NotConfigured

    /**
     * Probes the real native runtime (model load + session create/free) once and
     * caches the typed result. Never reports Ready from asset presence alone.
     */
    suspend fun verifyRuntime(context: Context): VoiceRuntimeReadiness =
        (get(context) as? TyniAsrEngine)?.verifyRuntime() ?: VoiceRuntimeReadiness.NotConfigured

    /** The same exclusive capture owner used by Tyni, without starting ASR. */
    fun pcmCapture(context: Context): PcmCaptureOwner? = get(context) as? PcmCaptureOwner
}

/** Persian normalization that preserves user wording while unifying keyboard variants. */
object PersianTextNormalizer {
    fun normalize(input: String): String = input
        .replace('\u064A', '\u06CC') // Arabic Yeh -> Persian Yeh
        .replace('\u0649', '\u06CC') // Alef Maksura -> Persian Yeh
        .replace('\u0643', '\u06A9') // Arabic Kaf -> Persian Kaf
        .replace('\u200C', '\u200C') // keep ZWNJ; it carries Persian meaning
        .replace(Regex("[ \\t]+"), " ")
        .trim()
}

/** Presentation level calculated from real PCM samples; silence remains exactly zero. */
internal object SpeechAudioLevel {
    fun from(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sum = 0.0
        samples.forEach { sample ->
            val bounded = sample.coerceIn(-1f, 1f).toDouble()
            sum += bounded * bounded
        }
        return (kotlin.math.sqrt(sum / samples.size).toFloat() * 4f).coerceIn(0f, 1f)
    }
}
/** JNI boundary matching tinyasr's official C API. No fallback engine is used. */
private object TyniNativeBridge {
    private var loaded = false
    private var loadError: String? = null

    @Synchronized
    fun ensureLoaded(): Boolean {
        if (loaded) return true
        if (loadError != null) return false
        return try {
            System.loadLibrary("tinyasr_jni")
            loaded = true
            true
        } catch (t: Throwable) {
            loadError = t.message ?: t.javaClass.simpleName
            false
        }
    }

    fun error(): String = loadError ?: "کتابخانهٔ native تینی ASR بارگذاری نشده است."

    external fun createModel(asrPath: String, vadPath: String, threads: Int): Long
    external fun freeModel(model: Long)
    external fun createSession(model: Long, language: String): Long
    external fun freeSession(session: Long)
    external fun push(session: Long, samples: FloatArray): String?
    external fun finish(session: Long): String?
}

/**
 * Real tinyasr adapter. It captures 16 kHz mono PCM with AudioRecord and feeds
 * the official tinyasr C API through JNI. If the native bridge is not packaged,
 * the engine reports a truthful unavailable state and never falls back to
 * Android SpeechRecognizer or a network recognizer.
 */
class TyniAsrEngine(
    private val context: Context,
    private val modelDirectory: File = File(context.filesDir, "tinyasr"),
) : SpeechToTextEngine, PcmCaptureOwner {
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "hamsafar-tyni-asr").apply { priority = Thread.NORM_PRIORITY }
    }
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)
    private var task: Future<*>? = null
    private var recorder: AudioRecord? = null
    private var modelHandle = 0L
    private var sessionHandle = 0L
    private var callbacks = AsrRecognitionCallbacks()
    private var pcmCallbacks = PcmCaptureCallbacks()
    private val captureGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var activeCaptureGeneration = 0L
    private val finishRequested = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val nativeLock = Any()

    override val status: SpeechEngineStatus
        get() {
            val asr = File(modelDirectory, "fa.tzf")
            val vad = File(modelDirectory, "silero_vad.onnx")
            return when {
                !TyniNativeBridge.ensureLoaded() -> SpeechEngineStatus.Unavailable(
                    "موتور واقعی tyni ASR در این بیلد native نشده است: ${TyniNativeBridge.error()}"
                )
                (!asr.isFile || asr.length() == 0L) && !assetExists(context, "fa.tzf") -> SpeechEngineStatus.Unavailable("مدل فارسی tyni ASR نصب نشده است.")
                (!vad.isFile || vad.length() == 0L) && !assetExists(context, "silero_vad.onnx") -> SpeechEngineStatus.Unavailable("مدل VAD مورد نیاز tyni ASR نصب نشده است.")
                else -> SpeechEngineStatus.Ready
            }
        }

    private val _readiness = MutableStateFlow<VoiceRuntimeReadiness>(VoiceRuntimeReadiness.NotConfigured)

    /**
     * Typed readiness of the real native runtime. Stays
     * [VoiceRuntimeReadiness.NotConfigured] until [verifyRuntime] has actually
     * loaded the model and created a recognition session, so a packaged asset
     * is never reported as a working engine.
     */
    val readiness: StateFlow<VoiceRuntimeReadiness> = _readiness.asStateFlow()

    private val verifyMutex = Mutex()

    /**
     * Performs a real end-to-end runtime check once: installs the models,
     * loads the native model, creates a recognition session and frees both.
     * The typed result is cached; the heavy work never runs on the caller's
     * thread and never runs while a capture session owns the runtime.
     */
    suspend fun verifyRuntime(): VoiceRuntimeReadiness {
        _readiness.value.takeIf { it.isReady }?.let { return it }
        if (running.get()) return _readiness.value
        return verifyMutex.withLock {
            _readiness.value.takeIf { it.isReady }?.let { return@withLock it }
            if (running.get()) return@withLock _readiness.value
            val result = withContext(Dispatchers.Default) { probeRuntime() }
            _readiness.value = result
            result
        }
    }

    private fun probeRuntime(): VoiceRuntimeReadiness {
        if (!TyniNativeBridge.ensureLoaded()) {
            return VoiceRuntimeReadiness.NativeLibraryUnavailable(
                "tinyasr_jni",
                TyniNativeBridge.error(),
            )
        }
        try {
            installModelsFromAssets(context, modelDirectory)
        } catch (missing: FileNotFoundException) {
            return VoiceRuntimeReadiness.AssetMissing(missing.message ?: "fa.tzf")
        } catch (failure: Throwable) {
            return VoiceRuntimeReadiness.ModelLoadFailed(
                "fa.tzf",
                failure.message ?: failure.javaClass.simpleName,
            )
        }
        val asr = File(modelDirectory, "fa.tzf")
        val vad = File(modelDirectory, "silero_vad.onnx")
        if (!asr.isFile || asr.length() == 0L) return VoiceRuntimeReadiness.AssetMissing("fa.tzf")
        if (!vad.isFile || vad.length() == 0L) return VoiceRuntimeReadiness.AssetMissing("silero_vad.onnx")
        val handle = synchronized(nativeLock) {
            TyniNativeBridge.createModel(asr.absolutePath, vad.absolutePath, 1)
        }
        if (handle == 0L) {
            return VoiceRuntimeReadiness.ModelLoadFailed("fa.tzf", "بارگذاری مدل توسط موتور native رد شد.")
        }
        return try {
            val session = synchronized(nativeLock) { TyniNativeBridge.createSession(handle, "fa") }
            if (session == 0L) {
                VoiceRuntimeReadiness.InitializationFailed("جلسهٔ تشخیص گفتار ساخته نشد.")
            } else {
                synchronized(nativeLock) { TyniNativeBridge.freeSession(session) }
                VoiceRuntimeReadiness.Ready
            }
        } catch (failure: Throwable) {
            VoiceRuntimeReadiness.InitializationFailed(
                failure.message ?: failure.javaClass.simpleName,
            )
        } finally {
            synchronized(nativeLock) { TyniNativeBridge.freeModel(handle) }
        }
    }

    override fun start(localeTag: String, callbacks: AsrRecognitionCallbacks): Boolean {
        if (localeTag.lowercase() !in setOf("fa-ir", "fa", "fa_ir")) {
            callbacks.onError("موتور tyni فقط برای زبان فارسی پیکربندی شده است.")
            return false
        }
        if (!running.compareAndSet(false, true)) {
            // Another surface owns the shared microphone. Report failure
            // without emitting a second error: the controller maps a
            // non-started engine while Ready to SpeechRecognitionError.BUSY.
            return false
        }
        this.callbacks = callbacks
        this.pcmCallbacks = PcmCaptureCallbacks()
        activeCaptureGeneration = 0L
        finishRequested.set(false)
        lastCommittedText = ""
        if (released.get()) {
            running.set(false)
            return false
        }
        task = worker.submit { captureAndRecognize() }
        return true
    }

    /** Starts the same AudioRecord owner without starting Tyni ASR. */
    override fun startCapture(callbacks: PcmCaptureCallbacks): Boolean =
        startCaptureSession(callbacks) != null

    override fun startCaptureSession(callbacks: PcmCaptureCallbacks): PcmCaptureSession? {
        if (!running.compareAndSet(false, true)) return null
        if (released.get()) {
            running.set(false)
            return null
        }
        val generation = captureGeneration.incrementAndGet()
        activeCaptureGeneration = generation
        pcmCallbacks = callbacks
        this.callbacks = AsrRecognitionCallbacks()
        finishRequested.set(false)
        task = worker.submit { capturePcmOnly(generation) }
        return object : PcmCaptureSession {
            override fun stop() = stopCapture(generation)
            override fun cancel() = cancelCapture(generation)
        }
    }

    override fun stopCapture() = stop()

    override fun cancelCapture() = cancel()

    private fun stopCapture(generation: Long) {
        if (activeCaptureGeneration != generation) return
        stop()
    }

    private fun cancelCapture(generation: Long) {
        if (activeCaptureGeneration != generation) return
        cancel()
    }

    override fun stop() {
        if (!running.get()) return
        finishRequested.set(true)
        runCatching { recorder?.stop() }
    }

    override fun cancel() {
        if (!running.getAndSet(false)) return
        finishRequested.set(false)
        runCatching { recorder?.stop() }
        task?.cancel(true)
        task = null
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        cancel()
        synchronized(nativeLock) {
            runCatching {
                if (modelHandle != 0L && TyniNativeBridge.ensureLoaded()) TyniNativeBridge.freeModel(modelHandle)
            }
            modelHandle = 0L
        }
        worker.shutdownNow()
    }

    private fun captureAndRecognize() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        try {
            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                callbacks.onError("اجازهٔ دسترسی به میکروفون داده نشد.")
                return
            }
            if (!running.get() || released.get()) return
            installModelsFromAssets(context, modelDirectory)
            val currentStatus = status
            if (currentStatus !is SpeechEngineStatus.Ready) {
                callbacks.onError((currentStatus as SpeechEngineStatus.Unavailable).reason)
                return
            }
            synchronized(nativeLock) {
                if (running.get() && !released.get() && modelHandle == 0L) {
                    modelHandle = TyniNativeBridge.createModel(
                        File(modelDirectory, "fa.tzf").absolutePath,
                        File(modelDirectory, "silero_vad.onnx").absolutePath,
                        1,
                    )
                }
            }
            if (modelHandle == 0L) {
                callbacks.onError("مدل فارسی tyni ASR بارگذاری نشد.")
                return
            }
            synchronized(nativeLock) {
                if (!running.get() || released.get()) return
                sessionHandle = TyniNativeBridge.createSession(modelHandle, "fa")
            }
            if (sessionHandle == 0L) {
                callbacks.onError("جلسهٔ tyni ASR ایجاد نشد.")
                return
            }
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuffer <= 0) {
                callbacks.onError("میکروفون برای tyni ASR در دسترس نیست.")
                return
            }
            val bufferSize = (minBuffer * 2).coerceAtLeast(SAMPLE_RATE / 5)
            val audio = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
            recorder = audio
            audio.startRecording()
            if (audio.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                callbacks.onError("ضبط صدای محلی شروع نشد.")
                return
            }
            callbacks.onListening()
            val pcm = ShortArray(bufferSize / 2)
            val floats = FloatArray(pcm.size)
            while (running.get() && !Thread.currentThread().isInterrupted && !finishRequested.get()) {
                val count = audio.read(pcm, 0, pcm.size)
                if (count <= 0) continue
                for (i in 0 until count) {
                    val sample = pcm[i].toFloat() / Short.MAX_VALUE
                    floats[i] = sample
                }
                callbacks.onAudioLevel(SpeechAudioLevel.from(floats.copyOf(count)))
                callbacks.onPcm(floats.copyOf(count))
                val events = synchronized(nativeLock) {
                    if (sessionHandle == 0L) null else TyniNativeBridge.push(sessionHandle, floats.copyOf(count))
                }
                deliverEvents(events, final = false)
                if (finishRequested.get()) break
            }
            if (running.get()) {
                val finalEvents = synchronized(nativeLock) {
                    if (sessionHandle == 0L) null else TyniNativeBridge.finish(sessionHandle)
                }
                deliverEvents(finalEvents, final = true)
                callbacks.onFinal(lastCommittedText)
            }
        } catch (t: Throwable) {
            if (running.get() && !finishRequested.get()) {
                callbacks.onError(
                    if (t is SecurityException) "اجازهٔ دسترسی به میکروفون داده نشد."
                    else "تشخیص گفتار فارسی انجام نشد.",
                )
            }
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            recorder = null
            freeSession()
            running.set(false)
            finishRequested.set(false)
        }
    }

    /** Captures PCM for an acoustic consumer without starting a second engine. */
    private fun capturePcmOnly(generation: Long) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val currentCallbacks = pcmCallbacks
        try {
            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                currentCallbacks.onError("اجازهٔ دسترسی به میکروفون داده نشد.")
                return
            }
            if (!running.get() || released.get()) return
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuffer <= 0) {
                currentCallbacks.onError("میکروفون در دسترس نیست.")
                return
            }
            val bufferSize = (minBuffer * 2).coerceAtLeast(SAMPLE_RATE / 5)
            val audio = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
            recorder = audio
            audio.startRecording()
            if (audio.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                currentCallbacks.onError("ضبط صدای محلی شروع نشد.")
                return
            }
            currentCallbacks.onListening()
            val pcm = ShortArray(bufferSize / 2)
            val floats = FloatArray(pcm.size)
            while (running.get() && !Thread.currentThread().isInterrupted && !finishRequested.get()) {
                val count = audio.read(pcm, 0, pcm.size)
                if (count < 0) {
                    currentCallbacks.onError("خواندن صدای میکروفون شکست خورد.")
                    break
                }
                if (count == 0) continue
                for (i in 0 until count) floats[i] = pcm[i].toFloat() / Short.MAX_VALUE
                val frame = floats.copyOf(count)
                currentCallbacks.onAudioLevel(SpeechAudioLevel.from(frame))
                currentCallbacks.onPcm(frame)
            }
        } catch (t: Throwable) {
            if (running.get() && !finishRequested.get()) {
                currentCallbacks.onError(
                    if (t is SecurityException) "اجازهٔ دسترسی به میکروفون داده نشد."
                    else "ضبط صدای محلی انجام نشد.",
                )
            }
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            recorder = null
            running.set(false)
            finishRequested.set(false)
            if (activeCaptureGeneration == generation) {
                activeCaptureGeneration = 0L
                pcmCallbacks = PcmCaptureCallbacks()
            }
        }
    }

    private var lastCommittedText: String = ""

    private fun deliverEvents(json: String?, final: Boolean) {
        if (json.isNullOrBlank()) return
        runCatching {
            val events = JSONArray(json)
            for (index in 0 until events.length()) {
                val event = events.optJSONObject(index) ?: continue
                when (event.optString("type")) {
                    "commit", "replace" -> {
                        val text = wordsText(event.optJSONArray("words"))
                        if (text.isNotBlank()) lastCommittedText = PersianTextNormalizer.normalize(text)
                    }
                    "partial" -> {
                        val open = wordsText(event.optJSONArray("open"))
                        val tail = wordsText(event.optJSONArray("tail"))
                        val text = PersianTextNormalizer.normalize("$lastCommittedText $open $tail")
                        if (text.isNotBlank()) callbacks.onPartial(text)
                    }
                }
            }
        }.onFailure {
            if (final) callbacks.onError("پاسخ موتور tyni ASR قابل خواندن نبود.")
        }
    }

    private fun wordsText(words: JSONArray?): String {
        if (words == null) return ""
        val result = StringBuilder()
        for (i in 0 until words.length()) {
            val item = words.optJSONObject(i)
            val text = item?.optString("text").orEmpty()
            if (text.isNotBlank()) {
                if (result.isNotEmpty() && !text.first().isPunctuation()) result.append(' ')
                result.append(text)
            }
        }
        return result.toString()
    }

    private fun Char.isPunctuation(): Boolean = this in "،؛؟.!,:;)]}»"

    private fun freeSession() {
        synchronized(nativeLock) {
            if (sessionHandle != 0L && TyniNativeBridge.ensureLoaded()) {
                runCatching { TyniNativeBridge.freeSession(sessionHandle) }
            }
            sessionHandle = 0L
        }
        lastCommittedText = ""
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        /**
         * Android's asset merger transparently removes the .gz suffix for gzip
         * assets. Accept both the source-tree name and the APK name, and detect
         * gzip by its magic bytes so model installation works in either form.
         */
        private fun openModelAsset(context: Context, baseName: String): InputStream? =
            listOf("$baseName.gz", baseName).firstNotNullOfOrNull { candidate ->
                runCatching { context.assets.open(candidate) }.getOrNull()
            }

        private fun assetExists(context: Context, baseName: String): Boolean =
            openModelAsset(context, baseName)?.use { true } ?: false

        fun installModelsFromAssets(context: Context, directory: File = File(context.filesDir, "tinyasr")): File {
            directory.mkdirs()
            listOf("fa.tzf", "silero_vad.onnx").forEach { name ->
                val target = File(directory, name)
                if (!target.isFile || target.length() == 0L) {
                    val source = openModelAsset(context, name)
                        ?: throw FileNotFoundException("Missing speech model asset: $name")
                    BufferedInputStream(source).use { buffered ->
                        buffered.mark(2)
                        val first = buffered.read()
                        val second = buffered.read()
                        buffered.reset()
                        val input = if (first == 0x1f && second == 0x8b) {
                            GZIPInputStream(buffered)
                        } else {
                            buffered
                        }
                        input.use { decoded ->
                            FileOutputStream(target).use { output -> decoded.copyTo(output) }
                        }
                    }
                }
            }
            return directory
        }
    }
}
