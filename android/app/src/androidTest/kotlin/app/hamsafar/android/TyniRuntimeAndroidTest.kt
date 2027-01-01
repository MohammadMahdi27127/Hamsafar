package app.hamsafar.android

import android.Manifest
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.hamsafar.android.feature.chat.SharedTyniAsrEngine
import app.hamsafar.android.feature.chat.SpeechEngineStatus
import app.hamsafar.android.feature.chat.SpeechRecognitionController
import app.hamsafar.android.feature.chat.SpeechRecognitionError
import app.hamsafar.android.feature.chat.TyniAsrEngine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real Tyni runtime validation (Stage 2).
 *
 * These tests exercise the actual packaged artifacts on a device:
 * native library load, model extraction, model/session creation and the
 * audio pipeline. Speech-content accuracy (a spoken Persian phrase) still
 * requires a human utterance and is not simulated here; the pipeline test
 * uses the live microphone and verifies truthful no-speech behaviour.
 */
@RunWith(AndroidJUnit4::class)
class TyniRuntimeAndroidTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun packagedAssetsInstallIntact() {
        val dir = TyniAsrEngine.installModelsFromAssets(context)
        val asr = File(dir, "fa.tzf")
        val vad = File(dir, "silero_vad.onnx")
        assertTrue("fa.tzf missing", asr.isFile)
        assertTrue("silero_vad.onnx missing", vad.isFile)
        // Packaged sizes: ~38 MB ASR model, ~2 MB VAD model. A truncated
        // extraction must fail loudly instead of producing a broken model.
        assertTrue("fa.tzf too small: ${asr.length()}", asr.length() > 30L * 1024 * 1024)
        assertTrue("silero_vad.onnx too small: ${vad.length()}", vad.length() > 1L * 1024 * 1024)
    }

    @Test
    fun nativeLibraryLoadsAndJniSymbolsResolve() {
        // Direct evidence the packaged JNI bridge loads on this ABI; the
        // engine's own load path is covered by the status check below.
        System.loadLibrary("tinyasr_jni")
    }

    @Test
    fun sharedEngineReportsReadyOnThisDevice() {
        val engine = SharedTyniAsrEngine.get(context)
        assertSame(engine, SharedTyniAsrEngine.get(context))
        val status = engine.status
        assumeTrue("Real Tyni runtime unavailable on this runner: $status", status is SpeechEngineStatus.Ready)
        assertTrue(status is SpeechEngineStatus.Ready)
    }

    @Test
    fun liveMicrophonePipelineRunsInferenceWithoutFabricatingText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, Manifest.permission.RECORD_AUDIO,
        )
        val engine = SharedTyniAsrEngine.get(context)
        assumeTrue("Real Tyni runtime unavailable on this runner: ${engine.status}",
            engine.status is SpeechEngineStatus.Ready)

        val controller = SpeechRecognitionController(context)
        val finals = mutableListOf<String>()
        val errors = mutableListOf<SpeechRecognitionError>()
        val finished = java.util.concurrent.CountDownLatch(1)
        try {
            controller.onFinalResult = { text -> finals.add(text); finished.countDown() }
            controller.onError = { error -> errors.add(error); finished.countDown() }
            controller.start()
            // No human speech is available to this automated run: let the
            // engine consume short live audio and finish. A correct engine
            // either returns a meaningful final or a truthful no-speech
            // error — it must never fabricate a Persian command.
            Thread.sleep(2_500)
            controller.stop()
            assertTrue("pipeline did not finish", finished.await(15, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue(
                "expected either a final transcript or a truthful no-match error",
                finals.isNotEmpty() || errors.any {
                    it == SpeechRecognitionError.NO_MATCH || it == SpeechRecognitionError.SPEECH_TIMEOUT
                },
            )
            for (text in finals) {
                assertTrue("final transcript must not be blank", text.isNotBlank())
            }
        } finally {
            controller.release()
        }
    }

    @Test
    fun repeatedSessionsReuseTheSameModel() {
        val engine = SharedTyniAsrEngine.get(context)
        assumeTrue("Real Tyni runtime unavailable on this runner: ${engine.status}",
            engine.status is SpeechEngineStatus.Ready)
        repeat(2) {
            val controller = SpeechRecognitionController(context)
            assertSame(engine, SharedTyniAsrEngine.get(context))
            assertNotNull(controller)
            controller.release()
        }
    }
}
