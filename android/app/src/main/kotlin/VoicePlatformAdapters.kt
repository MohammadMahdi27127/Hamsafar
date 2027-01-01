package app.hamsafar.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import app.hamsafar.android.core.common.VoiceRuntimeReadiness
import app.hamsafar.android.core.common.WakePhraseMatcher
import app.hamsafar.android.feature.chat.AsrRecognitionCallbacks
import app.hamsafar.android.feature.chat.PersianTextToSpeech
import app.hamsafar.android.feature.chat.SharedTyniAsrEngine
import app.hamsafar.android.feature.chat.SpeechEngineStatus
import app.hamsafar.android.feature.chat.SpeechRecognitionController
import app.hamsafar.android.feature.chat.SpeechToTextEngine
import app.hamsafar.android.feature.voice.EnrollmentAudio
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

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

    /**
     * Asynchronous runtime failures (model load, microphone loss, ASR errors)
     * that happen after [start] returned successfully. The controller must
     * surface these instead of leaving a false "listening" state.
     */
    override var onRuntimeFailure: (String) -> Unit = {}

    override val isAvailable: Boolean
        get() = engine.status is SpeechEngineStatus.Ready

    override val availabilityMessage: String
        get() = (engine.status as? SpeechEngineStatus.Unavailable)?.reason
            ?: "موتور فارسی tyni برای کلمهٔ بیدارباش آماده نیست."

    override suspend fun start(wakeName: String, onDetected: suspend (ByteArray) -> Unit): Result<Unit> {
        if (!isAvailable) return Result.failure(IllegalStateException(availabilityMessage))
        synchronized(lock) {
            if (active) return Result.failure(IllegalStateException("موتور تشخیص گفتار در حال استفاده است."))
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
                onError = ::handleRuntimeFailure,
            ),
        )
        if (!started) {
            synchronized(lock) { active = false }
            return Result.failure(IllegalStateException("موتور تشخیص گفتار برای کلمهٔ بیدارباش شروع نشد."))
        }
        return Result.success(Unit)
    }

    /**
     * Reports an asynchronous failure once, and only while this listener still
     * owns the session, so a late callback from a cancelled session cannot
     * disturb a newer one.
     */
    private fun handleRuntimeFailure(message: String) {
        val notify = synchronized(lock) {
            if (!active) return
            active = false
            detectionSent = false
            onDetected = null
            pcm = FloatArray(0)
            true
        }
        if (notify) onRuntimeFailure(message)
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

    /**
     * Stops only this listener's session. The shared Tyni runtime is released
     * only when this listener actually owns it, so stopping the wake listener
     * can never cancel chat dictation or an active Voice Companion turn.
     */
    override fun stop() {
        val owned = synchronized(lock) {
            val wasActive = active
            active = false
            detectionSent = false
            onDetected = null
            pcm = FloatArray(0)
            wasActive
        }
        if (owned) engine.cancel()
    }

    fun release() {
        stop()
        callbackScope.cancel()
    }
}

/**
 * Real sherpa-onnx speaker embedding verifier for the bundled model.
 *
 * Readiness is truthful: [isAvailable] is only true after the native library
 * loaded, the model was extracted and loaded, and a real embedding extractor
 * with a usable dimension was constructed. Asset presence alone is never
 * reported as ready. Initialization is performed once, off the main thread,
 * and the typed result is cached and observable.
 */
class SherpaSpeakerVerificationEngine(
    context: Context,
    private val profileStore: VoiceProfileStore,
) : SpeakerVerificationEngine {
    private val appContext = context.applicationContext
    private val modelName = "3dspeaker_speech_campplus_sv_zh-cn_16k-common.onnx"
    private val modelFile = File(appContext.filesDir, "voice-speaker/$modelName")
    private val lock = Any()
    private var extractor: SpeakerEmbeddingExtractor? = null
    private var embeddingDimension = 0
    private val initMutex = Mutex()
    private val _readiness = MutableStateFlow<VoiceRuntimeReadiness>(VoiceRuntimeReadiness.NotConfigured)

    /** Observable, typed readiness of the real speaker-embedding runtime. */
    val readiness: StateFlow<VoiceRuntimeReadiness> = _readiness.asStateFlow()

    override val isAvailable: Boolean
        get() = _readiness.value.isReady

    override val availabilityMessage: String
        get() = _readiness.value.message

    /**
     * Loads the native library, installs the model and constructs the real
     * extractor exactly once. Safe to call repeatedly and from any thread; the
     * heavy work always runs on [Dispatchers.Default].
     */
    suspend fun ensureReady(): VoiceRuntimeReadiness {
        _readiness.value.takeIf { it.isReady }?.let { return it }
        return initMutex.withLock {
            _readiness.value.takeIf { it.isReady }?.let { return@withLock it }
            val result = withContext(Dispatchers.Default) { initialize() }
            _readiness.value = result
            result
        }
    }

    private fun initialize(): VoiceRuntimeReadiness {
        val assetPresent = runCatching { appContext.assets.open(modelName).close() }.isSuccess
        val installed = modelFile.isFile && modelFile.length() > 0L
        if (!assetPresent && !installed) {
            return VoiceRuntimeReadiness.AssetMissing(modelName)
        }
        val nativeLoad = runCatching { System.loadLibrary(NATIVE_LIBRARY) }
        if (nativeLoad.isFailure) {
            return VoiceRuntimeReadiness.NativeLibraryUnavailable(
                NATIVE_LIBRARY,
                nativeLoad.exceptionOrNull()?.message ?: nativeLoad.exceptionOrNull()?.javaClass?.simpleName.orEmpty(),
            )
        }
        val model = runCatching { installModel() }.getOrElse { failure ->
            return VoiceRuntimeReadiness.ModelLoadFailed(
                modelName,
                failure.message ?: failure.javaClass.simpleName,
            )
        }
        val config = SpeakerEmbeddingExtractorConfig(model.absolutePath, 2, false, "cpu")
        val created = runCatching { SpeakerEmbeddingExtractor(null, config) }.getOrElse { failure ->
            return VoiceRuntimeReadiness.ModelLoadFailed(
                modelName,
                failure.message ?: failure.javaClass.simpleName,
            )
        }
        val dimension = runCatching { created.dim() }.getOrDefault(0)
        if (dimension <= 0) {
            runCatching { created.release() }
            return VoiceRuntimeReadiness.InitializationFailed("ابعاد نامعتبر بردار گوینده")
        }
        val streamProbe = runCatching {
            val stream = created.createStream()
            try {
                stream.inputFinished()
                created.isReady(stream)
            } finally {
                stream.release()
            }
        }
        if (streamProbe.isFailure) {
            runCatching { created.release() }
            return VoiceRuntimeReadiness.InitializationFailed(
                streamProbe.exceptionOrNull()?.message
                    ?: streamProbe.exceptionOrNull()?.javaClass?.simpleName.orEmpty(),
            )
        }
        synchronized(lock) {
            extractor?.let { runCatching { it.release() } }
            extractor = created
            embeddingDimension = dimension
        }
        return VoiceRuntimeReadiness.Ready
    }

    /** Releases the cached extractor; the next [ensureReady] rebuilds it. */
    fun release() {
        synchronized(lock) {
            extractor?.let { runCatching { it.release() } }
            extractor = null
            embeddingDimension = 0
        }
        _readiness.value = VoiceRuntimeReadiness.NotConfigured
    }

    override suspend fun verify(audio: ByteArray): SpeakerVerificationResult {
        val readiness = ensureReady()
        if (!readiness.isReady) return SpeakerVerificationResult.ModelUnavailable
        val stored = profileStore.loadEncryptedProfile()
            ?: return SpeakerVerificationResult.ProfileNotEnrolled
        val profile = runCatching { SpeakerProfile.deserialize(stored) }.getOrNull()
            ?: return SpeakerVerificationResult.ProfileNotEnrolled
        val current = runCatching { embedding(audio) }.getOrElse { failure ->
            _readiness.value = VoiceRuntimeReadiness.RuntimeError(
                failure.message ?: failure.javaClass.simpleName,
            )
            return SpeakerVerificationResult.ModelUnavailable
        } ?: return SpeakerVerificationResult.ModelUnavailable
        return if (SpeakerProfile.cosineSimilarity(profile, current) >= SpeakerProfile.DEFAULT_THRESHOLD) {
            SpeakerVerificationResult.Verified
        } else {
            SpeakerVerificationResult.LowConfidence
        }
    }

    suspend fun enroll(audio: ByteArray): Result<Unit> {
        val readiness = ensureReady()
        if (!readiness.isReady) {
            return Result.failure(IllegalStateException(readiness.message))
        }
        return withContext(Dispatchers.Default) {
            runCatching {
                val embedding = embedding(audio)
                    ?: error("از صدای ثبت‌شده نمایه‌ای ساخته نشد.")
                profileStore.saveEncryptedProfile(SpeakerProfile.serialize(embedding))
            }
        }
    }

    private fun embedding(audio: ByteArray): FloatArray? {
        if (audio.isEmpty()) return null
        val localExtractor = synchronized(lock) { extractor } ?: return null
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

    private companion object {
        const val NATIVE_LIBRARY = "sherpa-onnx-jni"
    }
}

/** Captures a short, explicit enrollment sample and stores only its embedding. */
class TyniVoiceProfileEnrollment(
    context: Context,
    private val verifier: SherpaSpeakerVerificationEngine,
) : VoiceProfileEnrollment {
    private val appContext = context.applicationContext
    private val engine = SharedTyniAsrEngine.get(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private var active = false
    private var timer: Job? = null
    private var pcm = FloatArray(0)
    private var completion: CompletableDeferred<ByteArray>? = null

    /**
     * True only when both real runtimes have been verified: the Tyni native
     * model/session probe succeeded and the Sherpa embedding extractor was
     * actually constructed. Asset presence alone is never enough.
     */
    override val isAvailable: Boolean
        get() = SharedTyniAsrEngine.readiness().isReady && verifier.isAvailable

    override val availabilityMessage: String
        get() = when {
            !SharedTyniAsrEngine.readiness().isReady -> SharedTyniAsrEngine.readiness().message
            !verifier.isAvailable -> verifier.availabilityMessage
            else -> "برای ثبت نمونهٔ صدا آماده است."
        }

    /**
     * Records a short sample and stores its encrypted embedding.
     *
     * The capture timer is authoritative: enrollment needs PCM audio, not a
     * final transcript, so completion never depends on an ASR callback. Every
     * failure path returns a [Result] with a Persian reason; only genuine
     * coroutine cancellation propagates as an exception.
     */
    override suspend fun enroll(): Result<Unit> {
        if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return Result.failure(IllegalStateException("اجازهٔ میکروفون داده نشده است."))
        }
        val tyni = SharedTyniAsrEngine.verifyRuntime(appContext)
        if (!tyni.isReady) return Result.failure(IllegalStateException(tyni.message))
        val sherpa = verifier.ensureReady()
        if (!sherpa.isReady) return Result.failure(IllegalStateException(sherpa.message))
        val done = CompletableDeferred<ByteArray>()
        synchronized(lock) {
            if (active) return Result.failure(IllegalStateException("ثبت نمونهٔ صدا از قبل در حال انجام است."))
            active = true
            pcm = FloatArray(0)
            completion = done
        }
        return try {
            val started = engine.start(
                "fa-IR",
                AsrRecognitionCallbacks(
                    onPcm = { append(it) },
                    onError = { failure -> failEnrollment(failure) },
                ),
            )
            if (!started) {
                return Result.failure(
                    IllegalStateException("میکروفون در اختیار برنامهٔ دیگری است؛ کمی بعد دوباره تلاش کنید."),
                )
            }
            timer = scope.launch {
                delay(RECORDING_DURATION_MS)
                completeWithCapturedAudio()
            }
            val audio = withTimeout(RECORDING_TIMEOUT_MS) { done.await() }
            val samples = PcmCodec.bytesToFloat(audio)
            EnrollmentAudio.validate(samples)?.let { reason ->
                return Result.failure(IllegalStateException(reason))
            }
            verifier.enroll(audio)
        } catch (timeout: TimeoutCancellationException) {
            cancel()
            Result.failure(
                IllegalStateException("ضبط نمونهٔ صدا در زمان مقرر کامل نشد؛ دوباره تلاش کنید."),
            )
        } catch (cancelled: CancellationException) {
            cancel()
            throw cancelled
        } catch (failure: Exception) {
            cancel()
            Result.failure(failure)
        } finally {
            releaseEnrollmentSlot()
        }
    }

    private fun append(samples: FloatArray) = synchronized(lock) {
        if (!active || samples.isEmpty()) return@synchronized
        val keep = EnrollmentAudio.SAMPLE_RATE * 6
        val next = FloatArray((pcm.size + samples.size).coerceAtMost(keep))
        val sourceStart = (pcm.size + samples.size - next.size).coerceAtLeast(0)
        if (sourceStart < pcm.size) pcm.copyInto(next, 0, sourceStart, pcm.size)
        val sampleStart = (sourceStart - pcm.size).coerceAtLeast(0)
        samples.copyInto(next, next.size - (samples.size - sampleStart), sampleStart)
        pcm = next
    }

    /** Completes enrollment with the audio captured so far, independent of ASR. */
    private fun completeWithCapturedAudio() {
        val deferred: CompletableDeferred<ByteArray>?
        val audio: ByteArray
        synchronized(lock) {
            if (!active) return
            deferred = completion
            audio = PcmCodec.floatToBytes(pcm)
        }
        engine.stop()
        deferred?.complete(audio)
    }

    private fun failEnrollment(message: String) {
        val deferred = synchronized(lock) { if (active) completion else null }
        deferred?.completeExceptionally(IllegalStateException(message))
    }

    private fun releaseEnrollmentSlot() {
        timer?.cancel()
        timer = null
        synchronized(lock) {
            active = false
            pcm = FloatArray(0)
            completion = null
        }
    }

    /**
     * Cancels only this enrollment's capture. The shared Tyni runtime is
     * released only when this enrollment actually owns the active session, so
     * cancelling enrollment can never stop chat dictation or the wake listener.
     */
    override fun cancel() {
        val owned = synchronized(lock) { active }
        releaseEnrollmentSlot()
        if (owned) engine.cancel()
    }

    private companion object {
        /** How long the user is asked to speak. */
        const val RECORDING_DURATION_MS = 5_000L
        /** Hard ceiling for the whole capture step, including engine startup. */
        const val RECORDING_TIMEOUT_MS = 9_000L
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
