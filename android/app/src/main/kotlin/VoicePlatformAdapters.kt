package app.hamsafar.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import app.hamsafar.android.core.common.WakePhraseMatcher
import app.hamsafar.android.feature.chat.AsrRecognitionCallbacks
import app.hamsafar.android.feature.chat.PersianTextToSpeech
import app.hamsafar.android.feature.chat.SharedTyniAsrEngine
import app.hamsafar.android.feature.chat.SpeechEngineStatus
import app.hamsafar.android.feature.chat.SpeechRecognitionController
import app.hamsafar.android.feature.chat.SpeechToTextEngine
import app.hamsafar.android.feature.voice.SpeakerProfile
import app.hamsafar.android.feature.voice.SpeakerVerificationEngine
import app.hamsafar.android.feature.voice.SpeakerVerificationResult
import app.hamsafar.android.feature.voice.VoiceProfileEnrollment
import app.hamsafar.android.feature.voice.VoiceProfileStore
import app.hamsafar.android.feature.voice.VoiceSpeechRecognizer
import app.hamsafar.android.feature.voice.VoiceSpeechSynthesizer
import app.hamsafar.android.feature.voice.WakeWordEngine
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume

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
            onError("\u062a\u0634\u062e\u06cc\u0635 \u06af\u0641\u062a\u0627\u0631 \u0631\u0648\u06cc \u0627\u06cc\u0646 \u062f\u0633\u062a\u06af\u0627\u0647 \u062f\u0631 \u062f\u0633\u062a\u0631\u0633 \u0646\u06cc\u0633\u062a.")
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

/**
 * Local wake listener backed by the same process-wide Tyni ASR engine used by
 * chat and Voice Companion. It never opens a second AudioRecord.
 */
class TyniWakeWordEngine(context: Context) : WakeWordEngine {
    private val engine: SpeechToTextEngine = SharedTyniAsrEngine.get(context.applicationContext)
    private val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private var active = false
    private var detectionSent = false
    private var phrase = ""
    private var pcm = FloatArray(0)
    private var onDetected: (suspend (ByteArray) -> Unit)? = null

    override val isAvailable: Boolean
        get() = engine.status is SpeechEngineStatus.Ready

    override val availabilityMessage: String
        get() = (engine.status as? SpeechEngineStatus.Unavailable)?.reason
            ?: "\u0645\u0648\u062a\u0648\u0631 \u0641\u0627\u0631\u0633\u06cc tyni \u0628\u0631\u0627\u06cc \u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634 \u0622\u0645\u0627\u062f\u0647 \u0646\u06cc\u0633\u062a."

    override suspend fun start(wakeName: String, onDetected: suspend (ByteArray) -> Unit): Result<Unit> {
        if (!isAvailable) return Result.failure(IllegalStateException(availabilityMessage))
        synchronized(lock) {
            if (active) return Result.failure(IllegalStateException("\u0645\u0648\u062a\u0648\u0631 \u062a\u0634\u062e\u06cc\u0635 \u06af\u0641\u062a\u0627\u0631 \u062f\u0631 \u062d\u0627\u0644 \u0627\u0633\u062a\u0641\u0627\u062f\u0647 \u0627\u0633\u062a."))
            active = true
            detectionSent = false
            phrase = wakeName
            pcm = FloatArray(0)
            this.onDetected = onDetected
        }
        val started = engine.start(
            "fa-IR",
            AsrRecognitionCallbacks(
                onPartial = ::checkTranscript,
                onFinal = ::checkTranscript,
                onPcm = ::appendPcm,
                onError = { synchronized(lock) { active = false } },
            ),
        )
        if (!started) {
            synchronized(lock) { active = false }
            return Result.failure(IllegalStateException("\u0645\u0648\u062a\u0648\u0631 \u062a\u0634\u062e\u06cc\u0635 \u06af\u0641\u062a\u0627\u0631 \u0628\u0631\u0627\u06cc \u06a9\u0644\u0645\u0647\u0654 \u0628\u06cc\u062f\u0627\u0631\u0628\u0627\u0634 \u0634\u0631\u0648\u0639 \u0646\u0634\u062f."))
        }
        return Result.success(Unit)
    }

    private fun appendPcm(samples: FloatArray) {
        synchronized(lock) {
            if (!active || detectionSent || samples.isEmpty()) return
            val keep = 16_000 * 6
            val next = FloatArray((pcm.size + samples.size).coerceAtMost(keep))
            val sourceStart = (pcm.size + samples.size - next.size).coerceAtLeast(0)
            if (sourceStart < pcm.size) pcm.copyInto(next, 0, sourceStart, pcm.size)
            val sampleStart = (sourceStart - pcm.size).coerceAtLeast(0)
            samples.copyInto(next, next.size - (samples.size - sampleStart), sampleStart)
            pcm = next
        }
    }

    private fun checkTranscript(text: String) {
        val callback: (suspend (ByteArray) -> Unit)
        val audio: ByteArray
        synchronized(lock) {
            if (!active || detectionSent || !WakePhraseMatcher.matches(text, phrase)) return
            detectionSent = true
            active = false
            callback = onDetected ?: return
            audio = PcmCodec.floatToBytes(pcm)
            onDetected = null
        }
        engine.cancel()
        callbackScope.launch { callback(audio) }
    }

    override fun stop() {
        synchronized(lock) {
            active = false
            detectionSent = false
            onDetected = null
            pcm = FloatArray(0)
        }
        engine.cancel()
    }

    fun release() {
        stop()
        callbackScope.cancel()
    }
}

/** Real sherpa-onnx speaker embedding verifier for the bundled model. */
class SherpaSpeakerVerificationEngine(
    context: Context,
    private val profileStore: VoiceProfileStore,
) : SpeakerVerificationEngine {
    private val appContext = context.applicationContext
    private val modelName = "3dspeaker_speech_campplus_sv_zh-cn_16k-common.onnx"
    private val modelFile = File(appContext.filesDir, "voice-speaker/$modelName")
    private val lock = Any()
    private var extractor: SpeakerEmbeddingExtractor? = null

    override val isAvailable: Boolean
        get() = runCatching {
            appContext.assets.open(modelName).close()
            Class.forName("com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor")
            true
        }.getOrDefault(false)

    override val availabilityMessage: String
        get() = if (isAvailable) "\u0645\u062f\u0644 \u0627\u062d\u0631\u0627\u0632 \u0647\u0648\u06cc\u062a \u0635\u0648\u062a\u06cc \u0622\u0645\u0627\u062f\u0647 \u0627\u0633\u062a." else
            "\u0645\u062f\u0644 \u0627\u062d\u0631\u0627\u0632 \u0647\u0648\u06cc\u062a \u0635\u0648\u062a\u06cc \u0631\u0648\u06cc \u0627\u06cc\u0646 \u062f\u0633\u062a\u06af\u0627\u0647 \u062f\u0631 \u062f\u0633\u062a\u0631\u0633 \u0646\u06cc\u0633\u062a."

    override suspend fun verify(audio: ByteArray): SpeakerVerificationResult = withContext(Dispatchers.Default) {
        val stored = profileStore.loadEncryptedProfile()
            ?: return@withContext SpeakerVerificationResult.ProfileNotEnrolled
        val profile = runCatching { SpeakerProfile.deserialize(stored) }.getOrNull()
            ?: return@withContext SpeakerVerificationResult.ProfileNotEnrolled
        val current = runCatching { embedding(audio) }.getOrNull()
            ?: return@withContext SpeakerVerificationResult.ModelUnavailable
        if (SpeakerProfile.cosineSimilarity(profile, current) >= SpeakerProfile.DEFAULT_THRESHOLD) {
            SpeakerVerificationResult.Verified
        } else {
            SpeakerVerificationResult.LowConfidence
        }
    }

    suspend fun enroll(audio: ByteArray): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val embedding = embedding(audio) ?: error("\u0627\u0632 \u0635\u062f\u0627\u06cc \u062b\u062b\u062a\u200c\u0634\u062f\u0647 \u0646\u0645\u0627\u06cc\u0647\u200c\u0627\u06cc \u0633\u0627\u062e\u062a\u0647 \u0646\u0634\u062f.")
            profileStore.saveEncryptedProfile(SpeakerProfile.serialize(embedding))
        }
    }

    private fun embedding(audio: ByteArray): FloatArray? {
        if (audio.isEmpty() || !isAvailable) return null
        val model = installModel()
        val config = SpeakerEmbeddingExtractorConfig(model.absolutePath, 2, false, "cpu")
        val localExtractor = synchronized(lock) {
            extractor ?: SpeakerEmbeddingExtractor(null, config).also { extractor = it }
        }
        val stream: OnlineStream = localExtractor.createStream()
        return try {
            stream.acceptWaveform(PcmCodec.bytesToFloat(audio), 16_000)
            stream.inputFinished()
            if (!localExtractor.isReady(stream)) null else SpeakerProfile.normalize(localExtractor.compute(stream))
        } finally {
            stream.release()
        }
    }

    private fun installModel(): File {
        if (modelFile.isFile && modelFile.length() > 0L) return modelFile
        modelFile.parentFile?.mkdirs()
        appContext.assets.open(modelName).use { input ->
            FileOutputStream(modelFile).use { output -> input.copyTo(output) }
        }
        return modelFile
    }
}

/** Captures a short, explicit enrollment sample and stores only its embedding. */
class TyniVoiceProfileEnrollment(
    context: Context,
    private val verifier: SherpaSpeakerVerificationEngine,
) : VoiceProfileEnrollment {
    private val appContext = context.applicationContext
    private val engine = SharedTyniAsrEngine.get(appContext)
    private val lock = Any()
    private var active = false
    private var timer: Job? = null
    private var pcm = FloatArray(0)

    override val isAvailable: Boolean
        get() = engine.status is SpeechEngineStatus.Ready && verifier.isAvailable

    override val availabilityMessage: String
        get() = if (verifier.isAvailable) "\u0628\u0631\u0627\u06cc \u062b\u062b\u062a \u0646\u0645\u0648\u0646\u0647\u0654 \u0635\u062f\u0627 \u0622\u0645\u0627\u062f\u0647 \u0627\u0633\u062a." else verifier.availabilityMessage

    override suspend fun enroll(): Result<Unit> {
        if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return Result.failure(IllegalStateException("\u0627\u062c\u0627\u0632\u0647\u0654 \u0645\u06cc\u06a9\u0631\u0648\u0641\u0648\u0646 \u062f\u0627\u062f\u0647 \u0646\u0634\u062f\u0647 \u0627\u0633\u062a."))
        }
        if (!isAvailable) return Result.failure(IllegalStateException(availabilityMessage))
        synchronized(lock) {
            if (active) return Result.failure(IllegalStateException("\u062b\u062b\u062a \u0646\u0645\u0648\u0646\u0647\u0654 \u0635\u062f\u0627 \u0627\u0632 \u0642\u0628\u0644 \u062f\u0631 \u062d\u0627\u0644 \u0627\u0646\u062c\u0627\u0645 \u0627\u0633\u062a."))
            active = true
            pcm = FloatArray(0)
        }
        return try {
            val audio = withTimeout(8_000L) {
                suspendCancellableCoroutine<ByteArray> { continuation ->
                    val started = engine.start(
                        "fa-IR",
                        AsrRecognitionCallbacks(
                            onPcm = { append(it) },
                            onFinal = { finish(continuation) },
                            onError = { failure -> fail(continuation, failure) },
                        ),
                    )
                    if (!started) fail(continuation, "\u0636\u0628\u0637 \u0646\u0645\u0648\u0646\u0647\u0654 \u0635\u062f\u0627 \u0634\u0631\u0648\u0639 \u0646\u0634\u062f.")
                    timer = CoroutineScope(Dispatchers.Default).launch {
                        delay(5_000L)
                        synchronized(lock) { if (active) engine.stop() }
                    }
                    continuation.invokeOnCancellation { cancel() }
                }
            }
            verifier.enroll(audio)
        } catch (cancelled: CancellationException) {
            cancel()
            throw cancelled
        } catch (failure: Exception) {
            cancel()
            Result.failure(failure)
        } finally {
            synchronized(lock) { active = false }
            timer?.cancel()
            timer = null
        }
    }

    private fun append(samples: FloatArray) = synchronized(lock) {
        if (!active || samples.isEmpty()) return@synchronized
        val keep = 16_000 * 5
        val next = FloatArray((pcm.size + samples.size).coerceAtMost(keep))
        val sourceStart = (pcm.size + samples.size - next.size).coerceAtLeast(0)
        if (sourceStart < pcm.size) pcm.copyInto(next, 0, sourceStart, pcm.size)
        val sampleStart = (sourceStart - pcm.size).coerceAtLeast(0)
        samples.copyInto(next, next.size - (samples.size - sampleStart), sampleStart)
        pcm = next
    }

    private fun finish(continuation: kotlinx.coroutines.CancellableContinuation<ByteArray>) {
        val audio = synchronized(lock) { active = false; PcmCodec.floatToBytes(pcm) }
        if (audio.isEmpty()) continuation.resumeWith(Result.failure(IllegalStateException("\u0646\u0645\u0648\u0646\u0647\u0654 \u0635\u0648\u062a\u06cc \u06a9\u0627\u0641\u06cc \u062f\u0631\u06cc\u0627\u0641\u062a \u0646\u0634\u062f.")))
        else continuation.resume(audio)
    }

    private fun fail(continuation: kotlinx.coroutines.CancellableContinuation<ByteArray>, message: String) {
        synchronized(lock) { active = false }
        if (continuation.isActive) continuation.resumeWith(Result.failure(IllegalStateException(message)))
    }

    override fun cancel() {
        timer?.cancel()
        timer = null
        synchronized(lock) { active = false; pcm = FloatArray(0) }
        engine.cancel()
    }
}

private object PcmCodec {
    fun floatToBytes(samples: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach(buffer::putFloat)
        return buffer.array()
    }

    fun bytesToFloat(bytes: ByteArray): FloatArray {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buffer.float }
    }
}
