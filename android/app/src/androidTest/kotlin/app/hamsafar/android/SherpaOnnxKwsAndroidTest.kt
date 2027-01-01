package app.hamsafar.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.hamsafar.android.core.common.VoiceRuntimeReadiness
import app.hamsafar.android.feature.chat.PcmCaptureCallbacks
import app.hamsafar.android.feature.chat.PcmCaptureOwner
import app.hamsafar.android.feature.chat.PcmCaptureSession
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real sherpa-onnx KWS validation on Android.
 *
 * Uses the packaged int8 gigaspeech model, the real JNI library and real
 * KeywordSpotter inference. Audio is injected through the same
 * PcmCaptureOwner/PcmCaptureCallbacks contract that the single AudioRecord
 * owner uses in production, so no second microphone is opened here either.
 */
@RunWith(AndroidJUnit4::class)
class SherpaOnnxKwsAndroidTest {

    private val appContext: Context = ApplicationProvider.getApplicationContext()
    private val testAssets get() = InstrumentationRegistry.getInstrumentation().context.assets

    private class TestCaptureSession(
        private val callbacks: PcmCaptureCallbacks,
    ) : PcmCaptureSession {
        @Volatile var cancelled = false
        init {
            callbacks.onListening()
        }
        fun emit(samples: FloatArray) {
            if (!cancelled) callbacks.onPcm(samples)
        }
        override fun stop() = cancel()
        override fun cancel() { cancelled = true }
    }

    private class TestCaptureOwner : PcmCaptureOwner {
        var session: TestCaptureSession? = null
        override fun startCapture(callbacks: PcmCaptureCallbacks): Boolean =
            startCaptureSession(callbacks) != null
        override fun startCaptureSession(callbacks: PcmCaptureCallbacks): PcmCaptureSession {
            val created = TestCaptureSession(callbacks)
            session = created
            return created
        }
        override fun stopCapture() = Unit
        override fun cancelCapture() = Unit
    }

    private fun readWavAsset(name: String): FloatArray {
        val bytes = testAssets.open("kws/$name").use { input -> input.readAllBytesCompat() }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(buffer.int == 0x46464952) { "not RIFF WAV: $name" } // "RIFF"
        buffer.int // file size
        require(buffer.int == 0x45564157) { "not WAVE: $name" } // "WAVE"
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        while (buffer.remaining() >= 8) {
            val chunkId = buffer.int
            val chunkSize = buffer.int
            val chunkStart = buffer.position()
            when (chunkId) {
                0x20746d66 -> { // "fmt "
                    buffer.short // audio format
                    channels = buffer.short.toInt() and 0xffff
                    sampleRate = buffer.int
                    buffer.int // byte rate
                    buffer.short // block align
                    bitsPerSample = buffer.short.toInt() and 0xffff
                }
                0x61746164 -> { // "data"
                    require(channels == 1 && sampleRate == 16_000 && bitsPerSample == 16) {
                        "unexpected WAV format for $name: ch=$channels rate=$sampleRate bits=$bitsPerSample"
                    }
                    val samples = chunkSize / 2
                    return FloatArray(samples) { buffer.short / 32768.0f }
                }
            }
            buffer.position(chunkStart + chunkSize + (chunkSize and 1))
        }
        error("no data chunk in $name")
    }

    private fun InputStream.readAllBytesCompat(): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun realEngine(owner: PcmCaptureOwner): SherpaOnnxWakeWordEngine {
        val spec = KwsModelSpec()
        return SherpaOnnxWakeWordEngine(
            modelStore = AndroidKwsModelStore(appContext, spec),
            capture = owner,
            detectorFactory = SherpaKwsDetectorFactory(),
            nativeLoader = AndroidKwsNativeLoader(),
            logger = AndroidKwsLogger(),
            modelSpec = spec,
        )
    }

    @Test
    fun packagedModelInstallsAndRealReadinessProbeSucceeds() = runBlocking {
        val engine = realEngine(TestCaptureOwner())
        try {
            val readiness = engine.ensureReady()
            assertTrue("real KWS readiness failed: ${readiness.message}", readiness is VoiceRuntimeReadiness.Ready)
            assertTrue(engine.isAvailable)
            val files = KwsModelFiles(
                directory = File(appContext.filesDir, "kws"),
                encoder = File(appContext.filesDir, "kws/encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx"),
                decoder = File(appContext.filesDir, "kws/decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx"),
                joiner = File(appContext.filesDir, "kws/joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx"),
                tokens = File(appContext.filesDir, "kws/tokens.txt"),
                catalog = File(appContext.filesDir, "kws/keywords_catalog.txt"),
            )
            assertTrue(files.encoder.isFile && files.encoder.length() > 4_000_000L)
            assertTrue(files.decoder.isFile && files.decoder.length() > 200_000L)
            assertTrue(files.joiner.isFile && files.joiner.length() > 100_000L)
            assertTrue(files.tokens.isFile && files.tokens.length() > 4_000L)
            assertTrue(files.catalog.isFile && files.catalog.length() > 0L)
        } finally {
            engine.release()
        }
    }

    @Test
    fun realModelDetectsComputerFromBothSpeakersThroughSharedPcmContract() = runBlocking {
        for (sampleName in listOf("computer_david.wav", "computer_zira.wav")) {
            val owner = TestCaptureOwner()
            val engine = realEngine(owner)
            try {
                val detected = CompletableDeferred<ByteArray>()
                val started = engine.start("Computer") { audio -> detected.complete(audio) }
                assertTrue("start failed for $sampleName: ${started.exceptionOrNull()}", started.isSuccess)
                val session = requireNotNull(owner.session)
                val samples = readWavAsset(sampleName)
                var offset = 0
                val chunk = 1600
                while (offset < samples.size && !detected.isCompleted) {
                    val end = minOf(offset + chunk, samples.size)
                    session.emit(samples.copyOfRange(offset, end))
                    offset = end
                    delay(12)
                }
                val audio = withTimeout(5_000) { detected.await() }
                assertTrue("detection must hand audio to speaker verification", audio.isNotEmpty())
                assertTrue(session.cancelled)
                assertEquals(1L, engine.diagnostics().detectionCount)
                assertTrue("inference was not executed", engine.diagnostics().inferenceFrames > 0L)
            } finally {
                engine.release()
            }
        }
    }

    @Test
    fun realModelDoesNotTriggerOnNegativeSamples() = runBlocking {
        for (sampleName in listOf("hello_world.wav", "background_speech.wav")) {
            val owner = TestCaptureOwner()
            val engine = realEngine(owner)
            try {
                val detections = java.util.concurrent.atomic.AtomicInteger(0)
                val started = engine.start("Computer") { detections.incrementAndGet() }
                assertTrue("start failed for $sampleName: ${started.exceptionOrNull()}", started.isSuccess)
                val session = requireNotNull(owner.session)
                val samples = readWavAsset(sampleName)
                var offset = 0
                val chunk = 1600
                while (offset < samples.size) {
                    val end = minOf(offset + chunk, samples.size)
                    session.emit(samples.copyOfRange(offset, end))
                    offset = end
                    delay(12)
                }
                delay(400)
                assertEquals("false trigger on $sampleName", 0, detections.get())
                assertFalse(session.cancelled)
                assertTrue(engine.diagnostics().inferenceFrames > 0L)
            } finally {
                engine.release()
            }
        }
    }
}
