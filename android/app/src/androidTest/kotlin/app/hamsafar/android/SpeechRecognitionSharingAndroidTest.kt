package app.hamsafar.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.hamsafar.android.feature.chat.SharedTyniAsrEngine
import app.hamsafar.android.feature.chat.SpeechRecognitionController
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Stage 2: one shared Tyni ASR runtime for chat voice, composer dictation and
 * Voice Companion. These assertions cover the public sharing contract; real
 * model inference itself can only be validated on a physical device.
 */
@RunWith(AndroidJUnit4::class)
class SpeechRecognitionSharingAndroidTest {

    @Test
    fun everySurfaceResolvesToTheSameTyniRuntime() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertSame(SharedTyniAsrEngine.get(context), SharedTyniAsrEngine.get(context))
    }

    @Test
    fun releasingOneSurfaceNeverDestroysTheSharedRuntime() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engineBefore = SharedTyniAsrEngine.get(context)
        SpeechRecognitionController(context).release()
        assertSame(engineBefore, SharedTyniAsrEngine.get(context))
    }

    @Test
    fun repeatedSurfaceCreationDoesNotReloadTheModel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shared = SharedTyniAsrEngine.get(context)
        repeat(3) {
            SpeechRecognitionController(context).release()
        }
        assertSame(shared, SharedTyniAsrEngine.get(context))
    }

    @Test
    fun microphonePermissionDenialIsReported() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        assumeFalse("RECORD_AUDIO is already granted on this runner", granted)

        val controller = SpeechRecognitionController(context)
        var errorMessage: String? = null
        controller.onError = { errorMessage = it.message }
        try {
            controller.start()
            assertTrue(errorMessage != null)
        } finally {
            controller.release()
        }
    }
}
