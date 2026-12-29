package app.hamsafar.android.feature.voice

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class VoiceCompanionContractsTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun serviceIntentIsExplicit() {
        val intent = android.content.Intent(context, VoiceCompanionService::class.java)
            .setAction(VoiceCompanionService.ACTION_ENABLE)
        assertNotNull(intent.component)
        assertFalse(intent.component!!.className.isBlank())
    }

    @Test fun unavailableEnginesReportBlockedCapability() = runBlocking {
        assertFalse(UnavailableWakeWordEngine().isAvailable)
        assertFalse(UnavailableSpeakerVerificationEngine().isAvailable)
    }
}
