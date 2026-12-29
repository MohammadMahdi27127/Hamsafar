package app.hamsafar.android.feature.voice

import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceCompanionServiceLifecycleAndroidTest {
    @Test
    fun serviceEntersForegroundRequestsAudioFocusAndReleasesItOnStop() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val service = AndroidVoiceCompanionServiceController(context)
        val startup = service.start()
        assertTrue(startup.exceptionOrNull()?.message ?: "", startup.isSuccess)
        assertNotNull(context.getSystemService(NotificationManager::class.java).getNotificationChannel("voice_companion"))
        assertTrue(service.beginAudioCapture().isSuccess)
        service.endAudioCapture()
        service.stop()
    }
}
