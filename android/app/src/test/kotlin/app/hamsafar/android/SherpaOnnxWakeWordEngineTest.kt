package app.hamsafar.android

import app.hamsafar.android.core.common.VoiceRuntimeReadiness
import app.hamsafar.android.feature.chat.PcmCaptureCallbacks
import app.hamsafar.android.feature.chat.PcmCaptureOwner
import app.hamsafar.android.feature.chat.PcmCaptureSession
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SherpaOnnxWakeWordEngineTest {

    private val validTokens = "▁COMP 1\nU 2\nTER 3\n"
    private val validCatalog = "# catalog\nComputer|▁COMP U TER :1.0 #0.25\n"

    private class FakeClock(var now: Long = 0L) {
        fun advance(ms: Long) {
            now += ms
        }
    }

    private class RecordingLogger : KwsLogger {
        val messages = mutableListOf<String>()
        override fun info(message: String) { messages += "INFO $message" }
        override fun warn(message: String) { messages += "WARN $message" }
        override fun error(message: String) { messages += "ERROR $message" }
    }

    private class FakeNativeLoader(var fail: Boolean = false) : KwsNativeLoader {
        private var loaded = false
        override fun isLoaded(): Boolean = loaded
        override fun ensureLoaded(): Result<Unit> {
            if (fail) return Result.failure(IllegalStateException("lib missing"))
            loaded = true
            return Result.success(Unit)
        }
        override fun errorMessage(): String = if (fail) "UnsatisfiedLinkError: lib missing" else ""
    }

    private class FakeModelStore(
        var installResult: KwsInstallResult,
        var availability: KwsAvailabilityCheck = KwsAvailabilityCheck.Available,
    ) : KwsModelStore {
        var installCalls = 0
        override fun checkAvailable(): KwsAvailabilityCheck = availability
        override fun ensureInstalled(): KwsInstallResult {
            installCalls += 1
            return installResult
        }
    }

    private class FakeCaptureSession(
        private val callbacks: PcmCaptureCallbacks,
        autoListen: Boolean,
    ) : PcmCaptureSession {
        @Volatile var cancelled = false
        @Volatile var stopped = false
        init {
            if (autoListen) callbacks.onListening()
        }
        fun emit(samples: FloatArray) {
            if (!cancelled) callbacks.onPcm(samples)
        }
        fun fail(message: String) {
            if (!cancelled) callbacks.onError(message)
        }
        override fun stop() { stopped = true }
        override fun cancel() { cancelled = true }
    }

    private class FakeCaptureOwner(var autoListen: Boolean = true) : PcmCaptureOwner {
        var acceptNext = true
        val sessions = mutableListOf<FakeCaptureSession>()
        override fun startCapture(callbacks: PcmCaptureCallbacks): Boolean =
            startCaptureSession(callbacks) != null
        override fun startCaptureSession(callbacks: PcmCaptureCallbacks): PcmCaptureSession? {
            if (!acceptNext) return null
            val session = FakeCaptureSession(callbacks, autoListen)
            sessions += session
            return session
        }
        override fun stopCapture() = Unit
        override fun cancelCapture() = Unit
    }

    private class FakeStream(
        private val invalid: Boolean,
        val requestedKeywords: String,
    ) : KwsStream {
        @Volatile var released = false
        var releaseCount = 0
        var acceptedSamples = 0
        var acceptCalls = 0
        val sampleRates = mutableListOf<Int>()
        var resetCount = 0
        var ready = false
        var lastResult = ""
        override val isValid: Boolean get() = !invalid
        override fun acceptWaveform(samples: FloatArray, sampleRate: Int) {
            acceptCalls += 1
            acceptedSamples += samples.size
            sampleRates += sampleRate
            ready = true
        }
        override fun release() {
            released = true
            releaseCount += 1
        }
    }

    private class FakeDetector : KwsDetector {
        val streams = mutableListOf<FakeStream>()
        var released = false
        var releaseCount = 0
        var streamInvalid = false
        var streamCreationFailure: Throwable? = null
        var decodeFailure: Throwable? = null
        var keyword: String = ""
        val keywords: ArrayDeque<String> = ArrayDeque()
        var decodeGate: CountDownLatch? = null
        var decodeCount = 0
        override fun createStream(keywords: String): KwsStream {
            streamCreationFailure?.let { throw it }
            val stream = FakeStream(streamInvalid, keywords)
            streams += stream
            return stream
        }
        override fun isReady(stream: KwsStream): Boolean = (stream as FakeStream).ready
        override fun decode(stream: KwsStream) {
            decodeCount += 1
            decodeGate?.await(3, TimeUnit.SECONDS)
            decodeFailure?.let { throw it }
            val s = stream as FakeStream
            s.ready = false
            s.lastResult = if (keywords.isNotEmpty()) keywords.removeFirst() else keyword
        }
        override fun result(stream: KwsStream): KwsResult =
            KwsResult((stream as FakeStream).lastResult)
        override fun reset(stream: KwsStream) {
            val s = stream as FakeStream
            s.resetCount += 1
            s.lastResult = ""
            s.ready = false
        }
        override fun release() {
            released = true
            releaseCount += 1
        }
    }

    private class FakeDetectorFactory : KwsDetectorFactory {
        val detectors = mutableListOf<FakeDetector>()
        var createFailure: Throwable? = null
        var configure: (FakeDetector) -> Unit = {}
        override fun create(
            files: KwsModelFiles,
            keywordsFile: File,
            spec: KwsModelSpec,
        ): KwsDetector {
            createFailure?.let { throw it }
            return FakeDetector().also {
                configure(it)
                detectors += it
            }
        }
    }

    private fun installedFiles(
        catalog: String = validCatalog,
        tokens: String = validTokens,
    ): KwsModelFiles {
        val dir = Files.createTempDirectory("hamsafar-kws-test").toFile()
        dir.deleteOnExit()
        val files = KwsModelFiles(
            directory = dir,
            encoder = File(dir, "encoder.onnx").apply { writeText("enc") },
            decoder = File(dir, "decoder.onnx").apply { writeText("dec") },
            joiner = File(dir, "joiner.onnx").apply { writeText("joi") },
            tokens = File(dir, "tokens.txt").apply { writeText(tokens) },
            catalog = File(dir, "keywords_catalog.txt").apply { writeText(catalog) },
        )
        listOf(files.encoder, files.decoder, files.joiner, files.tokens, files.catalog)
            .forEach { it.deleteOnExit() }
        return files
    }

    private fun engine(
        modelStore: KwsModelStore,
        capture: PcmCaptureOwner? = FakeCaptureOwner(),
        factory: FakeDetectorFactory = FakeDetectorFactory(),
        loader: KwsNativeLoader = FakeNativeLoader(),
        spec: KwsModelSpec = KwsModelSpec(),
        cooldownMs: Long = 1_000L,
        clock: FakeClock = FakeClock(),
        logger: KwsLogger = RecordingLogger(),
    ): SherpaOnnxWakeWordEngine = SherpaOnnxWakeWordEngine(
        modelStore = modelStore,
        capture = capture,
        detectorFactory = factory,
        nativeLoader = loader,
        logger = logger,
        modelSpec = spec,
        cooldownMs = cooldownMs,
        nowMs = { clock.now },
    )

    private suspend fun awaitSession(owner: FakeCaptureOwner, index: Int = 0): FakeCaptureSession {
        withTimeout(2_000) {
            while (owner.sessions.size <= index) delay(5)
        }
        return owner.sessions[index]
    }

    private suspend fun awaitCondition(timeoutMs: Long = 2_000, condition: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!condition()) delay(5)
        }
    }

    @Test
    fun missingModelAssetIsReportedAndBlocksStart() = runBlocking {
        val store = FakeModelStore(
            KwsInstallResult.MissingAsset("kws/encoder.onnx"),
            KwsAvailabilityCheck.Missing("kws/encoder.onnx"),
        )
        val factory = FakeDetectorFactory()
        val engine = engine(store, factory = factory)
        assertFalse(engine.isAvailable)
        assertTrue(engine.availabilityMessage.contains("encoder.onnx"))
        val readiness = engine.ensureReady()
        assertTrue(readiness is VoiceRuntimeReadiness.AssetMissing)
        val result = engine.start("Computer") {}
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("encoder.onnx"))
        assertTrue(factory.detectors.isEmpty())
        engine.release()
    }

    @Test
    fun invalidKeywordCatalogIsRejectedBeforeNativeInit() = runBlocking {
        val files = installedFiles(catalog = "Computer|NOT_A_TOKEN :1.0 #0.25\n")
        val store = FakeModelStore(KwsInstallResult.Installed(files))
        val factory = FakeDetectorFactory()
        val engine = engine(store, factory = factory)
        val readiness = engine.ensureReady()
        assertTrue(readiness is VoiceRuntimeReadiness.KeywordConfigInvalid)
        assertTrue(engine.availabilityMessage.contains("NOT_A_TOKEN") || engine.availabilityMessage.isNotBlank())
        val result = engine.start("Computer") {}
        assertTrue(result.isFailure)
        assertTrue(factory.detectors.isEmpty())
        engine.release()
    }

    @Test
    fun catalogValidationRejectsMalformedLinesAndAcceptsCaseInsensitivePhrase() {
        val ok = KwsKeywordCatalog.parse(validCatalog, validTokens).getOrThrow()
        assertEquals("▁COMP U TER :1.0 #0.25", ok.resolve("computer")?.tokenizedLine)
        assertTrue(KwsKeywordCatalog.parse("Computer|▁COMP U TER #1.5\n", validTokens).isFailure)
        assertTrue(KwsKeywordCatalog.parse("Computer|▁COMP U TER #0.25\nComputer|▁COMP U TER\n", validTokens).isFailure)
        assertTrue(KwsKeywordCatalog.parse("Computer|▁NOPE\n", validTokens).isFailure)
        assertTrue(KwsKeywordCatalog.parse("no-separator\n", validTokens).isFailure)
        assertTrue(KwsKeywordCatalog.parse("# only comment\n", validTokens).isFailure)
    }

    @Test
    fun nativeLibraryFailureIsReportedAsTypedReadiness() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val engine = engine(store, loader = FakeNativeLoader(fail = true))
        val readiness = engine.ensureReady()
        assertTrue(readiness is VoiceRuntimeReadiness.NativeLibraryUnavailable)
        assertTrue(readiness.message.contains("sherpa-onnx-jni"))
        assertFalse(engine.isAvailable)
        assertTrue(engine.start("Computer") {}.isFailure)
        engine.release()
    }

    @Test
    fun modelInitializationFailureIsReportedAsModelLoadFailed() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val factory = FakeDetectorFactory().apply { createFailure = RuntimeException("corrupt onnx") }
        val engine = engine(store, factory = factory)
        val readiness = engine.ensureReady()
        assertTrue(readiness is VoiceRuntimeReadiness.ModelLoadFailed)
        assertTrue(readiness.message.contains("corrupt onnx"))
        assertTrue(engine.start("Computer") {}.isFailure)
        engine.release()
    }

    @Test
    fun invalidStreamCreationIsKeywordConfigInvalid() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val factory = FakeDetectorFactory().apply {
            configure = { detector -> detector.streamInvalid = true }
        }
        val engine = engine(store, factory = factory)
        val readiness = engine.ensureReady()
        assertTrue(readiness is VoiceRuntimeReadiness.KeywordConfigInvalid)
        assertTrue(engine.start("Computer") {}.isFailure)
        engine.release()
    }

    @Test
    fun unsupportedPhraseFailsWithClearMessageAndCleansUp() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val factory = FakeDetectorFactory()
        val capture = FakeCaptureOwner()
        val engine = engine(store, capture = capture, factory = factory)
        val result = engine.start("Hey Assistant") {}
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Computer"))
        assertTrue(capture.sessions.isEmpty())
        assertTrue(factory.detectors.all { it.released })
        engine.release()
    }

    @Test
    fun invalidPcmFormatIsRejectedBeforeModelInitialization() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val factory = FakeDetectorFactory()
        val engine = engine(store, factory = factory, spec = KwsModelSpec(sampleRate = 8_000))
        val result = engine.start("Computer") {}
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("16 kHz"))
        assertTrue(factory.detectors.isEmpty())
        assertEquals(0, store.installCalls)
        engine.release()
    }

    @Test
    fun validPcmReachesDetectorInOrderAndDetectionResetsStreamAndReleases() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val factory = FakeDetectorFactory().apply {
            configure = { detector -> detector.keywords.addAll(listOf("", "COMPUTER")) }
        }
        val capture = FakeCaptureOwner()
        val logger = RecordingLogger()
        val engine = engine(store, capture = capture, factory = factory, logger = logger)
        val detected = CompletableDeferred<ByteArray>()
        val start = engine.start("Computer") { audio -> detected.complete(audio) }
        assertTrue(start.isSuccess)
        assertEquals(WakeEngineState.ARMED, engine.engineState.value)
        val session = awaitSession(capture)
        val chunkA = FloatArray(1600) { 0.25f }
        val chunkB = FloatArray(1600) { -0.5f }
        session.emit(chunkA)
        session.emit(chunkB)
        val audio = withTimeout(3_000) { detected.await() }
        assertTrue(audio.isNotEmpty())
        assertTrue(session.cancelled)
        val detector = factory.detectors.last()
        val stream = detector.streams.single()
        assertEquals(3200, stream.acceptedSamples)
        assertTrue(stream.sampleRates.all { it == 16_000 })
        assertEquals(1, stream.resetCount)
        awaitCondition { stream.released && detector.released }
        assertEquals(1L, engine.diagnostics().detectionCount)
        assertEquals("COMPUTER", engine.diagnostics().lastDetectedKeyword)
        assertTrue(logger.messages.any { it.contains("KWS armed") })
        assertTrue(logger.messages.any { it.contains("KWS detected") })
        engine.release()
    }

    @Test
    fun duplicateWakeWithinCooldownIsSuppressedAndLaterDetectionWorks() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val factory = FakeDetectorFactory().apply {
            configure = { detector -> detector.keyword = "COMPUTER" }
        }
        val capture = FakeCaptureOwner()
        val clock = FakeClock()
        val engine = engine(store, capture = capture, factory = factory, cooldownMs = 1_000L, clock = clock)

        val first = CompletableDeferred<ByteArray>()
        assertTrue(engine.start("Computer") { first.complete(it) }.isSuccess)
        awaitSession(capture, 0).emit(FloatArray(1600) { 0.1f })
        withTimeout(3_000) { first.await() }
        engine.stop()

        val second = CompletableDeferred<ByteArray>()
        assertTrue(engine.start("Computer") { second.complete(it) }.isSuccess)
        val session2 = awaitSession(capture, 1)
        session2.emit(FloatArray(1600) { 0.2f })
        awaitCondition { factory.detectors.last().streams.single().resetCount >= 1 }
        delay(150)
        assertFalse("duplicate detection must be suppressed inside cooldown", second.isCompleted)
        assertTrue(engine.engineState.value == WakeEngineState.ARMED)

        clock.advance(1_500)
        session2.emit(FloatArray(1600) { 0.3f })
        withTimeout(3_000) { second.await() }
        assertEquals(2L, engine.diagnostics().detectionCount)
        engine.release()
    }

    @Test
    fun stopAndStartRepeatedlyReleaseNativeResourcesAndRejectConcurrentStart() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val factory = FakeDetectorFactory()
        val capture = FakeCaptureOwner()
        val engine = engine(store, capture = capture, factory = factory)
        repeat(2) { index ->
            val result = engine.start("Computer") {}
            assertTrue("start #$index failed: ${result.exceptionOrNull()}", result.isSuccess)
            assertTrue(engine.start("Computer") {}.isFailure)
            assertTrue(capture.sessions[index].cancelled.not())
            engine.stop()
            assertTrue(capture.sessions[index].cancelled)
            val detector = factory.detectors.last()
            assertTrue(detector.released)
            assertTrue(detector.streams.single().released)
        }
        assertEquals(3, factory.detectors.size)
        engine.release()
    }

    @Test
    fun staleCallbacksFromPreviousSessionCannotAffectNewSession() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val factory = FakeDetectorFactory()
        val capture = FakeCaptureOwner()
        val engine = engine(store, capture = capture, factory = factory)
        val runtimeFailures = mutableListOf<String>()
        engine.onRuntimeFailure = { runtimeFailures += it }
        assertTrue(engine.start("Computer") {}.isSuccess)
        val oldSession = awaitSession(capture, 0)
        engine.stop()
        assertTrue(engine.start("Computer") {}.isSuccess)
        val newSession = awaitSession(capture, 1)
        oldSession.emit(FloatArray(1600) { 0.4f })
        oldSession.fail("stale capture error")
        delay(100)
        val newDetector = factory.detectors.last()
        assertEquals(0, newDetector.streams.single().acceptedSamples)
        assertTrue(runtimeFailures.isEmpty())
        assertEquals(WakeEngineState.ARMED, engine.engineState.value)
        newSession.emit(FloatArray(1600) { 0.5f })
        awaitCondition { newDetector.streams.single().acceptedSamples == 1600 }
        engine.release()
    }

    @Test
    fun cancellationDuringStartCleansUpAndAllowsNextStart() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val factory = FakeDetectorFactory()
        val capture = FakeCaptureOwner(autoListen = false)
        val engine = engine(store, capture = capture, factory = factory)
        val job = launch { engine.start("Computer") {} }
        val pendingSession = awaitSession(capture, 0)
        job.cancel()
        try {
            job.join()
        } catch (_: CancellationException) {
        }
        awaitCondition { pendingSession.cancelled && factory.detectors.last().released }
        capture.autoListen = true
        assertTrue(engine.start("Computer") {}.isSuccess)
        assertEquals(2, capture.sessions.size)
        engine.release()
    }

    @Test
    fun runtimeFailureNotifiesOnceAndRecoverySucceeds() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val factory = FakeDetectorFactory().apply {
            configure = { detector -> detector.decodeFailure = RuntimeException("native decode failed") }
        }
        val capture = FakeCaptureOwner()
        val engine = engine(store, capture = capture, factory = factory)
        val failures = CompletableDeferred<String>()
        var failureCount = 0
        engine.onRuntimeFailure = { message ->
            failureCount += 1
            failures.complete(message)
        }
        assertTrue(engine.start("Computer") {}.isSuccess)
        awaitSession(capture, 0).emit(FloatArray(1600) { 0.1f })
        val message = withTimeout(3_000) { failures.await() }
        assertTrue(message.contains("native decode failed"))
        awaitCondition { engine.engineState.value == WakeEngineState.FAILED }
        assertTrue(engine.readiness.value is VoiceRuntimeReadiness.RuntimeError)
        assertEquals(1, failureCount)

        factory.configure = {}
        factory.detectors.clear()
        val recovered = engine.ensureReady()
        assertTrue(recovered.isReady)
        assertTrue(engine.start("Computer") {}.isSuccess)
        engine.release()
    }

    @Test
    fun boundedAudioQueueDropsInsteadOfGrowingUnbounded() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val gate = CountDownLatch(1)
        val factory = FakeDetectorFactory().apply {
            configure = { detector -> detector.decodeGate = gate }
        }
        val capture = FakeCaptureOwner()
        val engine = engine(
            store,
            capture = capture,
            factory = factory,
            spec = KwsModelSpec(queueCapacity = 2),
        )
        assertTrue(engine.start("Computer") {}.isSuccess)
        val session = awaitSession(capture)
        repeat(12) { session.emit(FloatArray(1600) { 0.05f }) }
        awaitCondition { engine.diagnostics().droppedChunks > 0L }
        assertTrue(engine.diagnostics().droppedChunks >= 1L)
        gate.countDown()
        engine.stop()
        engine.release()
    }

    @Test
    fun readinessProbeCachesReadyAndReleaseDropsIt() = runBlocking {
        val store = FakeModelStore(KwsInstallResult.Installed(installedFiles()))
        val engine = engine(store)
        assertTrue(engine.readiness.value is VoiceRuntimeReadiness.NotConfigured)
        assertTrue(engine.ensureReady().isReady)
        assertEquals(WakeEngineState.READY, engine.engineState.value)
        assertTrue(engine.ensureReady().isReady)
        assertEquals(1, store.installCalls)
        engine.release()
        assertTrue(engine.readiness.value is VoiceRuntimeReadiness.NotConfigured)
    }
}
