package app.hamsafar.android.feature.voice

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SimpleIntegrationTest {

    @Test
    fun testContractsAccessible() {
        // Verify all contract types are accessible in Android context
        assertNotNull(VoiceCompanionPhase.values())
        assertNotNull(VoiceCompanionState::class.java)
        assertNotNull(WakeWordEngine::class.java)
        assertNotNull(SpeakerVerificationEngine::class.java)
        assertNotNull(VoiceProfileStore::class.java)
        assertNotNull(VoiceConversationGateway::class.java)
    }

    @Test
    fun testUnavailableEnginesReportCorrectly() {
        val wakeEngine = UnavailableWakeWordEngine()
        val speakerEngine = UnavailableSpeakerVerificationEngine()
        
        assertFalse(wakeEngine.isAvailable)
        assertTrue(wakeEngine.availabilityMessage.contains("آفلاین"))
        
        assertFalse(speakerEngine.isAvailable)
        assertTrue(speakerEngine.availabilityMessage.contains("speaker-embedding"))
    }

    @Test
    fun testVoiceCompanionPhaseComplete() {
        val phases = VoiceCompanionPhase.values()
        assertEquals(9, phases.size)
        
        // Check all expected phases exist
        val phaseNames = phases.map { it.name }
        assertTrue(phaseNames.contains("DISABLED"))
        assertTrue(phaseNames.contains("READY"))
        assertTrue(phaseNames.contains("LISTENING"))
        assertTrue(phaseNames.contains("TRANSCRIBING"))
        assertTrue(phaseNames.contains("PROCESSING"))
        assertTrue(phaseNames.contains("SPEAKING"))
        assertTrue(phaseNames.contains("CONFIRMATION_REQUIRED"))
        assertTrue(phaseNames.contains("RECOVERY"))
        assertTrue(phaseNames.contains("ERROR"))
    }

    @Test
    fun testVoiceCompanionStateStructure() {
        val state = VoiceCompanionState(
            phase = VoiceCompanionPhase.LISTENING,
            enabled = true,
            transcript = "متن تست",
            assistantText = "پاسخ تست",
            error = "خطای تست",
            sessionId = 999L,
            confirmationPrompt = "تأیید تست",
            presenceMessage = "حضور تست"
        )
        
        assertEquals(VoiceCompanionPhase.LISTENING, state.phase)
        assertTrue(state.enabled)
        assertEquals("متن تست", state.transcript)
        assertEquals("پاسخ تست", state.assistantText)
        assertEquals("خطای تست", state.error)
        assertEquals(999L, state.sessionId)
        assertEquals("تأیید تست", state.confirmationPrompt)
        assertEquals("حضور تست", state.presenceMessage)
    }
}