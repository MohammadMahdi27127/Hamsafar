package app.hamsafar.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.hamsafar.android.feature.chat.AsrRecognitionCallbacks
import app.hamsafar.android.feature.chat.SharedTyniAsrEngine
import app.hamsafar.android.feature.chat.SpeechEngineStatus
import app.hamsafar.android.feature.chat.SpeechRecognitionController
import app.hamsafar.android.feature.voice.VoiceProfileStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 1 runtime-readiness and microphone-ownership contract.
 *
 * These assertions run against the real process-wide Tyni runtime and the real
 * sherpa-onnx speaker engine. Tests that need a provisioned device (models
 * packaged, microphone granted) are skipped with a clear assumption instead of
 * being replaced by mocks.
 */
@RunWith(AndroidJUnit4::class)
class VoiceRuntimeReadinessAndroidTest {

    private val noopProfileStore = object : VoiceProfileStore {
        override suspend fun loadEncryptedProfile(): ByteArray? = null
        override suspend fun saveEncryptedProfile(profile: ByteArray) = Unit
        override suspend fun clear() = Unit
    }

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    @Test
    fun tyniReadinessIsNeverReadyBeforeARealProbe() {
        val readiness = SharedTyniAsrEngine.readiness()
        assertFalse(
            "readiness must not be Ready before the native runtime was probed",
            readiness.isReady,
        )
    }

    @Test
    fun tyniProbeResultIsTypedCachedAndTruthful() = runBlocking {
        val first = SharedTyniAsrEngine.verifyRuntime(context())
        val second = SharedTyniAsrEngine.verifyRuntime(context())
        assertEquals("a cached probe must be stable", first, second)
        assertEquals(first.isReady, SharedTyniAsrEngine.readiness().isReady)
        if (!first.isReady) {
            assertTrue("a failed probe must explain itself", first.message.isNotBlank())
        }
    }

    @Test
    fun sherpaReadinessRequiresRealInitialization() = runBlocking {
        val verifier = SherpaSpeakerVerificationEngine(context(), noopProfileStore)
        try {
            val readiness = verifier.ensureReady()
            if (readiness.isReady) {
                assertTrue(verifier.isAvailable)
            } else {
                assertFalse(
                    "an uninitialized runtime must never report available",
                    verifier.isAvailable,
                )
                assertTrue("a failed initialization must explain itself", readiness.message.isNotBlank())
            }
        } finally {
            verifier.release()
        }
    }

    @Test
    fun sherpaAvailabilityIsFalseAfterRelease() = runBlocking {
        val verifier = SherpaSpeakerVerificationEngine(context(), noopProfileStore)
        verifier.ensureReady()
        verifier.release()
        assertFalse(
            "releasing the extractor must drop the ready state",
            verifier.isAvailable,
        )
    }

    @Test
    fun idleWakeAndEnrollmentTeardownNeverCancelAnotherSurfacesSession() {
        val context = context()
        val engine = SharedTyniAsrEngine.get(context)
        assumeTrue(
            "shared Tyni runtime is not provisioned on this runner",
            engine.status is SpeechEngineStatus.Ready,
        )
        assumeTrue(
            "RECORD_AUDIO is not granted on this runner",
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )

        val controller = SpeechRecognitionController(context)
        controller.start()
        // A refused second start proves the controller owns the shared session.
        val acquired = !engine.start("fa-IR", AsrRecognitionCallbacks())
        assumeTrue("the shared microphone was not acquired by the controller", acquired)

        try {
            TyniWakeWordEngine(context).stop()
            TyniVoiceProfileEnrollment(
                context,
                SherpaSpeakerVerificationEngine(context, noopProfileStore),
            ).cancel()
            assertTrue(
                "an idle stop()/cancel() must never release another surface's session",
                !engine.start("fa-IR", AsrRecognitionCallbacks()),
            )
        } finally {
            controller.release()
        }
    }

    @Test
    fun enrollmentFailsClosedWhenTheRuntimeIsNotReady() = runBlocking {
        val context = context()
        val enrollment = TyniVoiceProfileEnrollment(
            context,
            SherpaSpeakerVerificationEngine(context, noopProfileStore),
        )
        val readiness = SharedTyniAsrEngine.verifyRuntime(context)
        if (readiness.isReady) return@runBlocking
        assertFalse(enrollment.isAvailable)
        val result = enrollment.enroll()
        assertTrue("enrollment must fail instead of fabricating a profile", result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.isNotBlank() == true)
    }
}
