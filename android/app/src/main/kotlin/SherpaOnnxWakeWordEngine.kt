package app.hamsafar.android

import android.content.Context
import android.util.Log
import app.hamsafar.android.core.common.VoiceRuntimeReadiness
import app.hamsafar.android.feature.chat.PcmCaptureCallbacks
import app.hamsafar.android.feature.chat.PcmCaptureOwner
import app.hamsafar.android.feature.chat.PcmCaptureSession
import app.hamsafar.android.feature.chat.SharedTyniAsrEngine
import app.hamsafar.android.feature.voice.WakeWordEngine
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Model identity and tuning for the offline sherpa-onnx Keyword Spotting engine.
 *
 * The default values match the official gigaspeech int8 KWS model and its
 * documented CPU inference settings. All tuning knobs are configuration, so a
 * different phrase/threshold can be shipped without touching engine logic.
 */
data class KwsModelSpec(
    val modelName: String = "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01",
    val directory: String = "kws",
    val encoderFile: String = "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
    val decoderFile: String = "decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
    val joinerFile: String = "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
    val tokensFile: String = "tokens.txt",
    val catalogFile: String = "keywords_catalog.txt",
    val sampleRate: Int = 16_000,
    val featureDim: Int = 80,
    val numThreads: Int = 1,
    val maxActivePaths: Int = 4,
    val keywordsScore: Float = 1.0f,
    val keywordsThreshold: Float = 0.25f,
    val numTrailingBlanks: Int = 1,
    val frameDurationMs: Int = 100,
    val queueCapacity: Int = 8,
) {
    val requiredAssetPaths: List<String>
        get() = listOf(
            "$directory/$encoderFile",
            "$directory/$decoderFile",
            "$directory/$joinerFile",
            "$directory/$tokensFile",
            "$directory/$catalogFile",
        )
}

/** Installed filesystem copy of the KWS model assets. */
data class KwsModelFiles(
    val directory: File,
    val encoder: File,
    val decoder: File,
    val joiner: File,
    val tokens: File,
    val catalog: File,
) {
    fun activeKeywordsFile(): File = File(directory, "keywords_active.txt")
}

sealed interface KwsAvailabilityCheck {
    data object Available : KwsAvailabilityCheck
    data class Missing(val asset: String) : KwsAvailabilityCheck
    data class Failed(val cause: String) : KwsAvailabilityCheck
}

sealed interface KwsInstallResult {
    data class Installed(val files: KwsModelFiles) : KwsInstallResult
    data class MissingAsset(val asset: String) : KwsInstallResult
    data class Failed(val cause: String) : KwsInstallResult
}

/** Installs/verifies model assets; implemented with Android assets in production. */
interface KwsModelStore {
    fun checkAvailable(): KwsAvailabilityCheck
    fun ensureInstalled(): KwsInstallResult
}

/** Loads the sherpa-onnx JNI library once and caches the exact failure reason. */
interface KwsNativeLoader {
    fun isLoaded(): Boolean
    fun ensureLoaded(): Result<Unit>
    fun errorMessage(): String
}

/** Minimal logging seam so engine logic stays unit-testable on the JVM. */
interface KwsLogger {
    fun info(message: String)
    fun warn(message: String)
    fun error(message: String)
}

object NoOpKwsLogger : KwsLogger {
    override fun info(message: String) = Unit
    override fun warn(message: String) = Unit
    override fun error(message: String) = Unit
}

class AndroidKwsLogger : KwsLogger {
    override fun info(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    override fun warn(message: String) {
        runCatching { Log.w(TAG, message) }
    }

    override fun error(message: String) {
        runCatching { Log.e(TAG, message) }
    }

    private companion object {
        const val TAG = "HamsafarKws"
    }
}

class AndroidKwsNativeLoader : KwsNativeLoader {
    @Volatile private var loaded = false
    @Volatile private var loadError: String? = null

    override fun isLoaded(): Boolean = loaded

    @Synchronized
    override fun ensureLoaded(): Result<Unit> {
        if (loaded) return Result.success(Unit)
        loadError?.let { return Result.failure(IllegalStateException(it)) }
        return try {
            System.loadLibrary(NATIVE_LIBRARY)
            loaded = true
            Result.success(Unit)
        } catch (failure: Throwable) {
            val message = failure.message ?: failure.javaClass.simpleName
            loadError = message
            Result.failure(IllegalStateException(message))
        }
    }

    override fun errorMessage(): String = loadError ?: "کتابخانهٔ native بارگذاری نشده است."

    private companion object {
        const val NATIVE_LIBRARY = "sherpa-onnx-jni"
    }
}

/**
 * Copies the pinned KWS model assets from the APK into app-private storage.
 * Copying is atomic per file and never touches the network.
 */
class AndroidKwsModelStore(
    context: Context,
    private val spec: KwsModelSpec = KwsModelSpec(),
) : KwsModelStore {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, spec.directory)

    override fun checkAvailable(): KwsAvailabilityCheck {
        for (asset in spec.requiredAssetPaths) {
            val target = targetFor(asset)
            if (target.isFile && target.length() > 0L) continue
            if (!assetExists(asset)) return KwsAvailabilityCheck.Missing(asset)
        }
        return KwsAvailabilityCheck.Available
    }

    override fun ensureInstalled(): KwsInstallResult {
        if (!root.exists() && !root.mkdirs()) {
            return KwsInstallResult.Failed("could not create model directory ${root.absolutePath}")
        }
        for (asset in spec.requiredAssetPaths) {
            val target = targetFor(asset)
            if (target.isFile && target.length() > 0L) continue
            val part = File(target.parentFile, target.name + ".part")
            try {
                appContext.assets.open(asset).use { input ->
                    FileOutputStream(part).use { output -> input.copyTo(output) }
                }
                if (part.length() == 0L) {
                    part.delete()
                    return KwsInstallResult.MissingAsset(asset)
                }
                if (target.exists() && !target.delete()) {
                    part.delete()
                    return KwsInstallResult.Failed("could not replace ${target.absolutePath}")
                }
                if (!part.renameTo(target)) {
                    part.delete()
                    return KwsInstallResult.Failed("could not install ${target.absolutePath}")
                }
            } catch (missing: FileNotFoundException) {
                part.delete()
                return KwsInstallResult.MissingAsset(asset)
            } catch (failure: Throwable) {
                part.delete()
                return KwsInstallResult.Failed(failure.message ?: failure.javaClass.simpleName)
            }
        }
        return KwsInstallResult.Installed(files())
    }

    private fun files(): KwsModelFiles = KwsModelFiles(
        directory = root,
        encoder = targetFor("${spec.directory}/${spec.encoderFile}"),
        decoder = targetFor("${spec.directory}/${spec.decoderFile}"),
        joiner = targetFor("${spec.directory}/${spec.joinerFile}"),
        tokens = targetFor("${spec.directory}/${spec.tokensFile}"),
        catalog = targetFor("${spec.directory}/${spec.catalogFile}"),
    )

    private fun targetFor(assetPath: String): File {
        val relative = assetPath.removePrefix("${spec.directory}/")
        return File(root, relative)
    }

    private fun assetExists(assetPath: String): Boolean =
        runCatching { appContext.assets.open(assetPath).use { true } }.getOrDefault(false)
}

/** One configured wake phrase and its pre-tokenized sherpa-onnx keyword line. */
data class WakeKeyword(val phrase: String, val tokenizedLine: String)

/**
 * Catalog of supported English wake phrases. Each tokenized line is produced
 * with the official `sherpa-onnx-cli text2token` tool from the model's BPE
 * tokenizer, so adding/tuning a phrase is a data change, not a code change.
 */
class KwsKeywordCatalog private constructor(private val entries: List<WakeKeyword>) {
    private val byPhrase = entries.associateBy { normalizePhrase(it.phrase) }

    val phrases: List<String> = entries.map { it.phrase }

    fun resolve(wakeName: String): WakeKeyword? = byPhrase[normalizePhrase(wakeName)]

    fun defaultEntry(): WakeKeyword = entries.first()

    companion object {
        fun normalizePhrase(value: String): String =
            value.trim().replace(Regex("\\s+"), " ").lowercase()

        fun parse(catalogText: String, tokensText: String): Result<KwsKeywordCatalog> {
            val knownTokens = mutableSetOf<String>()
            for (raw in tokensText.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                val token = line.split(Regex("\\s+")).firstOrNull().orEmpty()
                if (token.isNotEmpty()) knownTokens += token
            }
            if (knownTokens.isEmpty()) {
                return Result.failure(IllegalArgumentException("فایل tokens.txt خالی است."))
            }

            val entries = mutableListOf<WakeKeyword>()
            val seen = mutableSetOf<String>()
            catalogText.lineSequence().forEachIndexed { index, raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
                val separator = line.indexOf('|')
                if (separator <= 0 || separator == line.lastIndex) {
                    return Result.failure(
                        IllegalArgumentException(
                            "خط ${index + 1} باید به شکل «عبارت|توکن‌ها» باشد.",
                        ),
                    )
                }
                val phrase = line.substring(0, separator).trim()
                val tokenized = line.substring(separator + 1).trim()
                if (phrase.isEmpty() || tokenized.isEmpty()) {
                    return Result.failure(
                        IllegalArgumentException("خط ${index + 1} عبارت یا توکن خالی دارد."),
                    )
                }
                var keywordTokenCount = 0
                for (part in tokenized.split(Regex("\\s+"))) {
                    when (part.firstOrNull()) {
                        ':' -> {
                            val score = part.drop(1).toFloatOrNull()
                            if (score == null || !score.isFinite() || score <= 0f) {
                                return Result.failure(
                                    IllegalArgumentException("امتیاز تقویت نامعتبر در خط ${index + 1}: $part"),
                                )
                            }
                        }
                        '#' -> {
                            val threshold = part.drop(1).toFloatOrNull()
                            if (threshold == null || !threshold.isFinite() || threshold !in 0f..1f) {
                                return Result.failure(
                                    IllegalArgumentException("آستانهٔ نامعتبر در خط ${index + 1}: $part"),
                                )
                            }
                        }
                        '@' -> Unit
                        else -> {
                            if (part !in knownTokens) {
                                return Result.failure(
                                    IllegalArgumentException(
                                        "توکن «$part» در tokens.txt وجود ندارد (خط ${index + 1}).",
                                    ),
                                )
                            }
                            keywordTokenCount += 1
                        }
                    }
                }
                if (keywordTokenCount == 0) {
                    return Result.failure(
                        IllegalArgumentException("خط ${index + 1} هیچ توکن کلمهٔ کلیدی ندارد."),
                    )
                }
                val normalized = normalizePhrase(phrase)
                if (!seen.add(normalized)) {
                    return Result.failure(
                        IllegalArgumentException("عبارت بیدارباش تکراری: $phrase"),
                    )
                }
                entries += WakeKeyword(phrase, tokenized)
            }
            if (entries.isEmpty()) {
                return Result.failure(IllegalArgumentException("فایل keywords_catalog.txt خالی است."))
            }
            return Result.success(KwsKeywordCatalog(entries))
        }
    }
}

/** Stream-level native seam for the KWS engine. */
interface KwsStream {
    val isValid: Boolean
    fun acceptWaveform(samples: FloatArray, sampleRate: Int)
    fun release()
}

data class KwsResult(val keyword: String)

/** Native KWS seam; production uses the real sherpa-onnx KeywordSpotter. */
interface KwsDetector {
    fun createStream(keywords: String): KwsStream
    fun isReady(stream: KwsStream): Boolean
    fun decode(stream: KwsStream)
    fun result(stream: KwsStream): KwsResult
    fun reset(stream: KwsStream)
    fun release()
}

interface KwsDetectorFactory {
    fun create(files: KwsModelFiles, keywordsFile: File, spec: KwsModelSpec): KwsDetector
}

/** Real sherpa-onnx KeywordSpotter construction from the pinned int8 model. */
class SherpaKwsDetectorFactory : KwsDetectorFactory {
    override fun create(files: KwsModelFiles, keywordsFile: File, spec: KwsModelSpec): KwsDetector {
        val config = KeywordSpotterConfig(
            featConfig = FeatureConfig(
                sampleRate = spec.sampleRate,
                featureDim = spec.featureDim,
            ),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = files.encoder.absolutePath,
                    decoder = files.decoder.absolutePath,
                    joiner = files.joiner.absolutePath,
                ),
                tokens = files.tokens.absolutePath,
                numThreads = spec.numThreads,
                debug = false,
                provider = "cpu",
                modelType = "zipformer2",
            ),
            maxActivePaths = spec.maxActivePaths,
            keywordsFile = keywordsFile.absolutePath,
            keywordsScore = spec.keywordsScore,
            keywordsThreshold = spec.keywordsThreshold,
            numTrailingBlanks = spec.numTrailingBlanks,
        )
        val spotter = KeywordSpotter(assetManager = null, config = config)
        return SherpaKwsDetector(spotter)
    }
}

private class SherpaKwsStream(val raw: OnlineStream) : KwsStream {
    override val isValid: Boolean get() = raw.ptr != 0L

    override fun acceptWaveform(samples: FloatArray, sampleRate: Int) {
        raw.acceptWaveform(samples, sampleRate)
    }

    override fun release() = raw.release()
}

private class SherpaKwsDetector(private val spotter: KeywordSpotter) : KwsDetector {
    override fun createStream(keywords: String): KwsStream =
        SherpaKwsStream(spotter.createStream(keywords))

    override fun isReady(stream: KwsStream): Boolean =
        spotter.isReady(stream.requireSherpaStream().raw)

    override fun decode(stream: KwsStream) =
        spotter.decode(stream.requireSherpaStream().raw)

    override fun result(stream: KwsStream): KwsResult =
        KwsResult(spotter.getResult(stream.requireSherpaStream().raw).keyword)

    override fun reset(stream: KwsStream) =
        spotter.reset(stream.requireSherpaStream().raw)

    override fun release() = spotter.release()

    private fun KwsStream.requireSherpaStream(): SherpaKwsStream =
        this as? SherpaKwsStream
            ?: error("KWS stream was not created by the sherpa-onnx detector")
}

enum class WakeEngineState {
    NOT_READY,
    READY,
    STARTING,
    ARMED,
    DETECTED,
    FAILED,
}

data class WakeEngineDiagnostics(
    val state: WakeEngineState = WakeEngineState.NOT_READY,
    val lastError: String? = null,
    val lastDetectedKeyword: String? = null,
    val detectionCount: Long = 0,
    val inferenceFrames: Long = 0,
    val lastInferenceMs: Long = 0,
    val droppedChunks: Long = 0,
    val lastDetectionAtMs: Long? = null,
)

/**
 * Offline sherpa-onnx Keyword Spotting wake-word engine.
 *
 * It consumes PCM from the single process-wide capture owner
 * ([SharedTyniAsrEngine.pcmCapture]) and never creates an AudioRecord. Native
 * inference runs on a dedicated bounded-queue worker so the microphone capture
 * thread is never blocked by model inference.
 */
class SherpaOnnxWakeWordEngine(
    private val modelStore: KwsModelStore,
    private val capture: PcmCaptureOwner?,
    private val detectorFactory: KwsDetectorFactory = SherpaKwsDetectorFactory(),
    private val nativeLoader: KwsNativeLoader = AndroidKwsNativeLoader(),
    private val logger: KwsLogger = NoOpKwsLogger,
    private val modelSpec: KwsModelSpec = KwsModelSpec(),
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val callbackScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : WakeWordEngine {
    private val lock = Any()
    private val nativeLock = Any()
    private val initMutex = Mutex()
    private val inferenceFrames = AtomicLong(0L)
    private val lastInferenceMs = AtomicLong(0L)
    private val droppedChunks = AtomicLong(0L)
    private val detectionCount = AtomicLong(0L)

    private var active = false
    private var acceptingAudio = false
    private var detectionSent = false
    private var generation = 0L
    private var activeGeneration = 0L
    private var nativeGeneration = 0L
    private var detector: KwsDetector? = null
    private var stream: KwsStream? = null
    private var captureSession: PcmCaptureSession? = null
    private var worker: ExecutorService? = null
    private var audioQueue: ArrayBlockingQueue<FloatArray>? = null
    private var onDetected: (suspend (ByteArray) -> Unit)? = null
    private var recentPcm = FloatArray(0)
    private var lastDetectionAtMs: Long? = null
    @Volatile private var lastError: String? = null
    @Volatile private var lastDetectedKeyword: String? = null
    @Volatile private var installedFiles: KwsModelFiles? = null
    @Volatile private var keywordCatalog: KwsKeywordCatalog? = null

    private val _readiness = MutableStateFlow<VoiceRuntimeReadiness>(VoiceRuntimeReadiness.NotConfigured)
    val readiness: StateFlow<VoiceRuntimeReadiness> = _readiness.asStateFlow()

    private val _state = MutableStateFlow(WakeEngineState.NOT_READY)
    val engineState: StateFlow<WakeEngineState> = _state.asStateFlow()

    override var onRuntimeFailure: (String) -> Unit = {}

    override val isAvailable: Boolean
        get() {
            if (capture == null) return false
            return when (_readiness.value) {
                is VoiceRuntimeReadiness.AssetMissing,
                is VoiceRuntimeReadiness.NativeLibraryUnavailable,
                is VoiceRuntimeReadiness.ModelLoadFailed,
                is VoiceRuntimeReadiness.KeywordConfigInvalid,
                -> false
                else -> {
                    if (nativeLoader.ensureLoaded().isFailure) return false
                    modelStore.checkAvailable() is KwsAvailabilityCheck.Available
                }
            }
        }

    override val availabilityMessage: String
        get() {
            if (capture == null) return "مالک مشترک میکروفون در دسترس نیست."
            val readiness = _readiness.value
            if (readiness !is VoiceRuntimeReadiness.NotConfigured) return readiness.message
            return when (val check = modelStore.checkAvailable()) {
                is KwsAvailabilityCheck.Missing ->
                    VoiceRuntimeReadiness.AssetMissing(check.asset).message
                is KwsAvailabilityCheck.Failed ->
                    VoiceRuntimeReadiness.ModelLoadFailed(modelSpec.modelName, check.cause).message
                KwsAvailabilityCheck.Available -> {
                    val load = nativeLoader.ensureLoaded()
                    if (load.isFailure) {
                        VoiceRuntimeReadiness.NativeLibraryUnavailable(
                            "sherpa-onnx-jni",
                            nativeLoader.errorMessage(),
                        ).message
                    } else {
                        "موتور sherpa-onnx KWS برای عبارت انگلیسی «${keywordCatalog?.phrases?.firstOrNull() ?: "Computer"}» آماده است."
                    }
                }
            }
        }

    fun diagnostics(): WakeEngineDiagnostics = WakeEngineDiagnostics(
        state = _state.value,
        lastError = lastError,
        lastDetectedKeyword = lastDetectedKeyword,
        detectionCount = detectionCount.get(),
        inferenceFrames = inferenceFrames.get(),
        lastInferenceMs = lastInferenceMs.get(),
        droppedChunks = droppedChunks.get(),
        lastDetectionAtMs = synchronized(lock) { lastDetectionAtMs },
    )

    /**
     * Loads the native library, installs/verifies model assets, validates the
     * keyword catalog and constructs a real KeywordSpotter + stream once.
     */
    suspend fun ensureReady(): VoiceRuntimeReadiness {
        _readiness.value.takeIf { it.isReady }?.let { return it }
        return initMutex.withLock {
            _readiness.value.takeIf { it.isReady }?.let { return@withLock it }
            val result = withContext(Dispatchers.Default) { probeReadiness() }
            _readiness.value = result
            if (result.isReady) {
                if (!isActiveSession()) updateState(WakeEngineState.READY)
            } else {
                lastError = result.message
                updateState(WakeEngineState.NOT_READY)
            }
            result
        }
    }

    private fun probeReadiness(): VoiceRuntimeReadiness {
        val native = nativeLoader.ensureLoaded()
        if (native.isFailure) {
            return VoiceRuntimeReadiness.NativeLibraryUnavailable(
                "sherpa-onnx-jni",
                nativeLoader.errorMessage(),
            )
        }
        val files = when (val installed = modelStore.ensureInstalled()) {
            is KwsInstallResult.MissingAsset -> return VoiceRuntimeReadiness.AssetMissing(installed.asset)
            is KwsInstallResult.Failed -> return VoiceRuntimeReadiness.ModelLoadFailed(
                modelSpec.modelName,
                installed.cause,
            )
            is KwsInstallResult.Installed -> installed.files
        }
        val catalog = loadCatalog(files).getOrElse { failure ->
            return VoiceRuntimeReadiness.KeywordConfigInvalid(
                failure.message ?: failure.javaClass.simpleName,
            )
        }
        val keywordsFile = files.activeKeywordsFile()
        val probeKeyword = catalog.defaultEntry()
        try {
            writeKeywordsFile(keywordsFile, probeKeyword.tokenizedLine)
        } catch (failure: Throwable) {
            return VoiceRuntimeReadiness.InitializationFailed(
                failure.message ?: failure.javaClass.simpleName,
            )
        }
        val created = try {
            detectorFactory.create(files, keywordsFile, modelSpec)
        } catch (failure: Throwable) {
            return VoiceRuntimeReadiness.ModelLoadFailed(
                modelSpec.modelName,
                failure.message ?: failure.javaClass.simpleName,
            )
        }
        return try {
            val probeStream = created.createStream("")
            try {
                if (!probeStream.isValid) {
                    return VoiceRuntimeReadiness.KeywordConfigInvalid(
                        "ساخت stream با کلمهٔ کلیدی نامعتبر رد شد.",
                    )
                }
            } finally {
                runCatching { probeStream.release() }
            }
            installedFiles = files
            keywordCatalog = catalog
            logger.info(
                "KWS initialized model=${modelSpec.modelName} keywords=${catalog.phrases} " +
                    "pcm=${modelSpec.sampleRate}Hz mono float32 threads=${modelSpec.numThreads}",
            )
            VoiceRuntimeReadiness.Ready
        } catch (failure: Throwable) {
            VoiceRuntimeReadiness.KeywordConfigInvalid(
                failure.message ?: failure.javaClass.simpleName,
            )
        } finally {
            runCatching { created.release() }
        }
    }

    private fun loadCatalog(files: KwsModelFiles): Result<KwsKeywordCatalog> = runCatching {
        val catalogText = files.catalog.readText(Charsets.UTF_8)
        val tokensText = files.tokens.readText(Charsets.UTF_8)
        KwsKeywordCatalog.parse(catalogText, tokensText).getOrThrow()
    }

    private fun writeKeywordsFile(target: File, tokenizedLine: String) {
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        part.writeText(tokenizedLine.trim() + "\n", Charsets.UTF_8)
        if (target.exists() && !target.delete()) {
            part.delete()
            error("could not replace ${target.absolutePath}")
        }
        if (!part.renameTo(target)) {
            part.delete()
            error("could not write ${target.absolutePath}")
        }
    }

    override suspend fun start(
        wakeName: String,
        onDetected: suspend (ByteArray) -> Unit,
    ): Result<Unit> {
        if (modelSpec.sampleRate != REQUIRED_SAMPLE_RATE || modelSpec.featureDim <= 0 ||
            modelSpec.frameDurationMs <= 0 || modelSpec.queueCapacity <= 0
        ) {
            return Result.failure(IllegalStateException("KWS requires 16 kHz mono PCM."))
        }
        val sessionGeneration: Long
        synchronized(lock) {
            if (active) return Result.failure(IllegalStateException("موتور KWS از قبل فعال است."))
            generation += 1
            sessionGeneration = generation
            active = true
            activeGeneration = sessionGeneration
            acceptingAudio = false
            detectionSent = false
            this.onDetected = onDetected
            recentPcm = FloatArray(0)
            audioQueue = ArrayBlockingQueue(modelSpec.queueCapacity)
            lastError = null
        }
        updateState(WakeEngineState.STARTING)

        val ready = try {
            ensureReady()
        } catch (cancelled: CancellationException) {
            cleanup(sessionGeneration, notifyFailure = null)
            throw cancelled
        } catch (failure: Throwable) {
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(
                IllegalStateException(
                    "بررسی آمادگی موتور KWS ناموفق بود: ${failure.message ?: failure.javaClass.simpleName}",
                ),
            )
        }
        if (!ready.isReady) {
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(IllegalStateException(ready.message))
        }
        if (!isSessionActive(sessionGeneration)) {
            return Result.failure(IllegalStateException("راه‌اندازی KWS لغو شد."))
        }
        val files = installedFiles
        val catalog = keywordCatalog
        if (files == null || catalog == null) {
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(IllegalStateException("مدل KWS آماده نیست."))
        }
        val keyword = catalog.resolve(wakeName)
        if (keyword == null) {
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(
                IllegalArgumentException(
                    "عبارت بیدارباش «$wakeName» در این بیلد پشتیبانی نمی‌شود. " +
                        "عبارت‌های انگلیسی پشتیبانی‌شده: ${catalog.phrases.joinToString("، ")}",
                ),
            )
        }
        val keywordsFile = files.activeKeywordsFile()
        val created: KwsDetector
        try {
            withContext(Dispatchers.Default) { writeKeywordsFile(keywordsFile, keyword.tokenizedLine) }
            if (!isSessionActive(sessionGeneration)) {
                return Result.failure(IllegalStateException("راه‌اندازی KWS لغو شد."))
            }
            created = withContext(Dispatchers.Default) {
                detectorFactory.create(files, keywordsFile, modelSpec)
            }
        } catch (cancelled: CancellationException) {
            cleanup(sessionGeneration, notifyFailure = null)
            throw cancelled
        } catch (failure: Throwable) {
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(
                IllegalStateException(
                    "راه‌اندازی موتور KWS انجام نشد: ${failure.message ?: failure.javaClass.simpleName}",
                ),
            )
        }
        if (!isSessionActive(sessionGeneration)) {
            runCatching { created.release() }
            return Result.failure(IllegalStateException("راه‌اندازی KWS لغو شد."))
        }
        val createdStream = try {
            created.createStream("")
        } catch (failure: Throwable) {
            runCatching { created.release() }
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(
                IllegalStateException(
                    "پیکربندی کلمهٔ بیدارباش نامعتبر است: ${failure.message ?: failure.javaClass.simpleName}",
                ),
            )
        }
        if (!createdStream.isValid) {
            runCatching { createdStream.release() }
            runCatching { created.release() }
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(
                IllegalStateException("پیکربندی کلمهٔ بیدارباش نامعتبر است: stream ساخته نشد."),
            )
        }

        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "hamsafar-kws").apply { isDaemon = true }
        }
        val canAssign = synchronized(lock) { active && activeGeneration == sessionGeneration }
        if (!canAssign) {
            executor.shutdownNow()
            runCatching { createdStream.release() }
            runCatching { created.release() }
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(IllegalStateException("راه‌اندازی KWS لغو شد."))
        }
        synchronized(nativeLock) {
            runCatching { stream?.release() }
            runCatching { detector?.release() }
            stream = null
            detector = null
            detector = created
            stream = createdStream
            nativeGeneration = sessionGeneration
        }
        val queue = synchronized(lock) {
            if (!active || activeGeneration != sessionGeneration) {
                null
            } else {
                worker = executor
                audioQueue
            }
        }
        if (queue == null) {
            executor.shutdownNow()
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(IllegalStateException("راه‌اندازی KWS لغو شد."))
        }
        executor.submit {
            workerLoop(sessionGeneration, created, createdStream, queue)
        }

        val owner = capture ?: run {
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(IllegalStateException("مالک مشترک میکروفون در دسترس نیست."))
        }
        val captureReady = CompletableDeferred<Unit>()
        val session = try {
            owner.startCaptureSession(
                PcmCaptureCallbacks(
                    onListening = { captureReady.complete(Unit) },
                    onPcm = { samples -> enqueuePcm(sessionGeneration, samples) },
                    onError = { message ->
                        captureReady.completeExceptionally(IllegalStateException(message))
                        failRuntime(sessionGeneration, message)
                    },
                ),
            )
        } catch (failure: Throwable) {
            captureReady.completeExceptionally(failure)
            null
        }
        if (session == null) {
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(
                IllegalStateException("میکروفون در اختیار برنامهٔ دیگری است یا در دسترس نیست."),
            )
        }
        val accepted = synchronized(lock) {
            if (active && activeGeneration == sessionGeneration) {
                captureSession = session
                true
            } else {
                false
            }
        }
        if (!accepted) {
            session.cancel()
            cleanup(sessionGeneration, notifyFailure = null)
            return Result.failure(IllegalStateException("راه‌اندازی KWS لغو شد."))
        }
        return try {
            val listening = withTimeoutOrNull(CAPTURE_READY_TIMEOUT_MS) { captureReady.await() }
            if (listening == null) {
                cleanup(sessionGeneration, notifyFailure = null)
                Result.failure(IllegalStateException("میکروفون در زمان مقرر برای KWS آماده نشد."))
            } else {
                val stillActive = synchronized(lock) {
                    if (active && activeGeneration == sessionGeneration) {
                        acceptingAudio = true
                        true
                    } else {
                        false
                    }
                }
                if (!stillActive) {
                    cleanup(sessionGeneration, notifyFailure = null)
                    Result.failure(IllegalStateException("راه‌اندازی KWS لغو شد."))
                } else {
                    updateState(WakeEngineState.ARMED)
                    logger.info(
                        "KWS armed phrase=${keyword.phrase} keyword=$keyword " +
                            "pcm=${modelSpec.sampleRate}Hz mono float32 frame=${modelSpec.frameDurationMs}ms",
                    )
                    Result.success(Unit)
                }
            }
        } catch (cancelled: CancellationException) {
            cleanup(sessionGeneration, notifyFailure = null)
            throw cancelled
        } catch (failure: Throwable) {
            cleanup(sessionGeneration, notifyFailure = null)
            Result.failure(
                IllegalStateException(failure.message ?: "راه‌اندازی KWS ناموفق بود."),
            )
        }
    }

    private fun enqueuePcm(sessionGeneration: Long, samples: FloatArray) {
        if (samples.isEmpty()) return
        synchronized(lock) {
            if (sessionGeneration != activeGeneration || !active || !acceptingAudio || detectionSent) return
            appendRecentLocked(samples)
            val queue = audioQueue ?: return
            if (!queue.offer(samples)) {
                queue.poll()
                if (!queue.offer(samples)) {
                    // Capacity is at least one; this is only a defensive fallback.
                    droppedChunks.incrementAndGet()
                    return
                }
                val dropped = droppedChunks.incrementAndGet()
                if (dropped == 1L || dropped % 50L == 0L) {
                    logger.warn("KWS audio queue full; dropped $dropped chunk(s)")
                }
            }
        }
    }

    private fun appendRecentLocked(samples: FloatArray) {
        val keep = modelSpec.sampleRate * SPEAKER_VERIFY_BUFFER_SECONDS
        val next = FloatArray((recentPcm.size + samples.size).coerceAtMost(keep))
        val sourceStart = (recentPcm.size + samples.size - next.size).coerceAtLeast(0)
        if (sourceStart < recentPcm.size) recentPcm.copyInto(next, 0, sourceStart, recentPcm.size)
        val sampleStart = (sourceStart - recentPcm.size).coerceAtLeast(0)
        samples.copyInto(next, next.size - (samples.size - sampleStart), sampleStart)
        recentPcm = next
    }

    private fun workerLoop(
        sessionGeneration: Long,
        sessionDetector: KwsDetector,
        sessionStream: KwsStream,
        queue: ArrayBlockingQueue<FloatArray>,
    ) {
        val frameSize = (modelSpec.sampleRate * modelSpec.frameDurationMs / 1000).coerceAtLeast(1)
        var pending = FloatArray(0)
        try {
            while (isSessionActive(sessionGeneration)) {
                val chunk = queue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                val combined = if (pending.isEmpty()) chunk else pending + chunk
                var offset = 0
                while (combined.size - offset >= frameSize) {
                    if (!isSessionActive(sessionGeneration)) return
                    val frame = combined.copyOfRange(offset, offset + frameSize)
                    offset += frameSize
                    val detected = processFrame(
                        sessionGeneration,
                        sessionDetector,
                        sessionStream,
                        frame,
                    )
                    if (detected != null && deliverDetection(sessionGeneration, detected)) {
                        return
                    }
                }
                pending = if (offset < combined.size) {
                    combined.copyOfRange(offset, combined.size)
                } else {
                    FloatArray(0)
                }
            }
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (failure: Throwable) {
            failRuntime(
                sessionGeneration,
                "پردازش KWS ناموفق بود: ${failure.message ?: failure.javaClass.simpleName}",
            )
        } finally {
            releaseNativeForGeneration(sessionGeneration)
        }
    }

    private fun processFrame(
        sessionGeneration: Long,
        sessionDetector: KwsDetector,
        sessionStream: KwsStream,
        frame: FloatArray,
    ): String? {
        val startedAt = nowMs()
        var detected: String? = null
        synchronized(nativeLock) {
            if (!isSessionActive(sessionGeneration)) return null
            if (nativeGeneration != sessionGeneration || stream !== sessionStream) return null
            sessionStream.acceptWaveform(frame, modelSpec.sampleRate)
            while (sessionDetector.isReady(sessionStream)) {
                sessionDetector.decode(sessionStream)
                val result = sessionDetector.result(sessionStream)
                if (result.keyword.isNotBlank()) {
                    sessionDetector.reset(sessionStream)
                    detected = result.keyword
                    break
                }
            }
        }
        val elapsed = (nowMs() - startedAt).coerceAtLeast(0L)
        inferenceFrames.incrementAndGet()
        lastInferenceMs.set(elapsed)
        return detected
    }

    private fun deliverDetection(sessionGeneration: Long, keyword: String): Boolean {
        val now = nowMs()
        val audio: ByteArray
        val callback: (suspend (ByteArray) -> Unit)?
        val session: PcmCaptureSession?
        synchronized(lock) {
            if (sessionGeneration != activeGeneration || !active || detectionSent) return true
            val previous = lastDetectionAtMs
            lastDetectionAtMs = now
            if (previous != null && now - previous < cooldownMs) {
                logger.warn(
                    "KWS duplicate detection suppressed keyword=$keyword " +
                        "within ${cooldownMs}ms cooldown",
                )
                return false
            }
            detectionSent = true
            active = false
            acceptingAudio = false
            activeGeneration = 0L
            lastDetectedKeyword = keyword
            detectionCount.incrementAndGet()
            audio = WakePcmCodec.floatToBytes(recentPcm)
            callback = onDetected
            onDetected = null
            session = captureSession
            captureSession = null
            recentPcm = FloatArray(0)
            audioQueue?.clear()
        }
        session?.cancel()
        updateState(WakeEngineState.DETECTED)
        logger.info(
            "KWS detected keyword=$keyword inference_frames=${inferenceFrames.get()} " +
                "last_inference_ms=${lastInferenceMs.get()} dropped_chunks=${droppedChunks.get()}",
        )
        callback?.let { handler ->
            callbackScope.launch { handler(audio) }
        }
        return true
    }

    private fun failRuntime(sessionGeneration: Long, message: String) {
        val shouldNotify = synchronized(lock) {
            sessionGeneration == activeGeneration && active
        }
        if (!shouldNotify) return
        lastError = message
        _readiness.value = VoiceRuntimeReadiness.RuntimeError(message)
        updateState(WakeEngineState.FAILED)
        logger.error("KWS runtime failure: $message")
        cleanup(sessionGeneration, notifyFailure = message)
    }

    private fun cleanup(sessionGeneration: Long?, notifyFailure: String?): Boolean {
        val session: PcmCaptureSession?
        val executor: ExecutorService?
        val queue: ArrayBlockingQueue<FloatArray>?
        val generationToRelease: Long
        synchronized(lock) {
            if (sessionGeneration != null && activeGeneration != sessionGeneration) return false
            generationToRelease = activeGeneration
            if (sessionGeneration == null && generationToRelease == 0L &&
                worker == null && captureSession == null
            ) {
                return false
            }
            activeGeneration = 0L
            active = false
            acceptingAudio = false
            detectionSent = false
            onDetected = null
            session = captureSession
            captureSession = null
            executor = worker
            worker = null
            queue = audioQueue
            audioQueue = null
            recentPcm = FloatArray(0)
        }
        session?.cancel()
        queue?.clear()
        executor?.shutdownNow()
        if (executor != null) {
            runCatching { executor.awaitTermination(WORKER_SHUTDOWN_TIMEOUT_MS, TimeUnit.MILLISECONDS) }
        }
        if (generationToRelease != 0L) {
            releaseNativeForGeneration(generationToRelease)
        } else {
            releaseAllNative()
        }
        if (notifyFailure != null) {
            onRuntimeFailure(notifyFailure)
        }
        return true
    }

    private fun releaseNativeForGeneration(sessionGeneration: Long) {
        synchronized(nativeLock) {
            if (nativeGeneration != sessionGeneration) return
            runCatching { stream?.release() }
            runCatching { detector?.release() }
            stream = null
            detector = null
            nativeGeneration = 0L
        }
    }

    private fun releaseAllNative() {
        synchronized(nativeLock) {
            runCatching { stream?.release() }
            runCatching { detector?.release() }
            stream = null
            detector = null
            nativeGeneration = 0L
        }
    }

    private fun isSessionActive(sessionGeneration: Long): Boolean = synchronized(lock) {
        active && activeGeneration == sessionGeneration && !detectionSent
    }

    private fun isActiveSession(): Boolean = synchronized(lock) { active }

    override fun stop() {
        val wasActive = synchronized(lock) {
            active || activeGeneration != 0L || worker != null || captureSession != null
        }
        if (!wasActive) return
        cleanup(null, notifyFailure = null)
        if (_readiness.value.isReady) {
            updateState(WakeEngineState.READY)
        }
        logger.info("KWS stopped")
    }

    fun release() {
        stop()
        callbackScope.cancel()
        installedFiles = null
        keywordCatalog = null
        _readiness.value = VoiceRuntimeReadiness.NotConfigured
        updateState(WakeEngineState.NOT_READY)
    }

    private fun updateState(state: WakeEngineState) {
        _state.value = state
    }

    companion object {
        private const val REQUIRED_SAMPLE_RATE = 16_000
        private const val CAPTURE_READY_TIMEOUT_MS = 3_000L
        private const val WORKER_SHUTDOWN_TIMEOUT_MS = 1_000L
        private const val SPEAKER_VERIFY_BUFFER_SECONDS = 3
        const val DEFAULT_COOLDOWN_MS = 1_000L

        /** Production wiring: real assets, real JNI library, shared PCM owner. */
        fun create(context: Context): SherpaOnnxWakeWordEngine {
            val appContext = context.applicationContext
            val spec = KwsModelSpec()
            return SherpaOnnxWakeWordEngine(
                modelStore = AndroidKwsModelStore(appContext, spec),
                capture = SharedTyniAsrEngine.pcmCapture(appContext),
                detectorFactory = SherpaKwsDetectorFactory(),
                nativeLoader = AndroidKwsNativeLoader(),
                logger = AndroidKwsLogger(),
                modelSpec = spec,
            )
        }
    }
}

private object WakePcmCodec {
    fun floatToBytes(samples: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach(buffer::putFloat)
        return buffer.array()
    }
}
