package app.hamsafar.android.feature.voice

import org.junit.Assert.*
import org.junit.Test

class SimpleVoiceCompanionTest {

    @Test
    fun testVoiceCompanionPhaseEnum() {
        assertEquals(18, VoiceCompanionPhase.values().size)
        
        assertTrue(VoiceCompanionPhase.DISABLED.name == "DISABLED")
        assertTrue(VoiceCompanionPhase.ARMED.name == "ARMED")
        assertTrue(VoiceCompanionPhase.LISTENING.name == "LISTENING")
        assertTrue(VoiceCompanionPhase.TRANSCRIBING.name == "TRANSCRIBING")
        assertTrue(VoiceCompanionPhase.AGENT_PROCESSING.name == "AGENT_PROCESSING")
        assertTrue(VoiceCompanionPhase.SPEAKING.name == "SPEAKING")
        assertTrue(VoiceCompanionPhase.WAITING_CONFIRMATION.name == "WAITING_CONFIRMATION")
        assertTrue(VoiceCompanionPhase.RECOVERING.name == "RECOVERING")
        assertTrue(VoiceCompanionPhase.ERROR.name == "ERROR")
    }

    @Test
    fun testVoiceCompanionStateDefaults() {
        val state = VoiceCompanionState()
        
        assertEquals(VoiceCompanionPhase.DISABLED, state.phase)
        assertFalse(state.enabled)
        assertEquals("", state.transcript)
        assertEquals("", state.assistantText)
        assertNull(state.error)
        assertEquals(0L, state.sessionId)
        assertNull(state.confirmationPrompt)
        assertTrue(state.presenceMessage.isNotEmpty())
    }

    @Test
    fun testVoiceCompanionStateCopy() {
        val original = VoiceCompanionState(
            phase = VoiceCompanionPhase.LISTENING,
            enabled = true,
            transcript = "سلام",
            assistantText = "درود",
            error = "خطا",
            sessionId = 123L,
            confirmationPrompt = "آیا مطمئن هستید؟",
            presenceMessage = "پیام"
        )
        
        val copy = original.copy(transcript = "سلام دنیا")
        
        assertEquals(VoiceCompanionPhase.LISTENING, copy.phase)
        assertTrue(copy.enabled)
        assertEquals("سلام دنیا", copy.transcript)
        assertEquals("درود", copy.assistantText)
        assertEquals("خطا", copy.error)
        assertEquals(123L, copy.sessionId)
        assertEquals("آیا مطمئن هستید؟", copy.confirmationPrompt)
        assertEquals("پیام", copy.presenceMessage)
    }

    @Test
    fun testUnavailableWakeWordEngine() {
        val engine = UnavailableWakeWordEngine()
        
        assertFalse(engine.isAvailable)
        assertTrue(engine.availabilityMessage.contains("آفلاین"))
        
        // Should not throw
        engine.stop()
    }

    @Test
    fun testUnavailableSpeakerVerificationEngine() {
        val engine = UnavailableSpeakerVerificationEngine()
        
        assertFalse(engine.isAvailable)
        assertTrue(engine.availabilityMessage.contains("speaker-embedding"))
    }

    @Test
    fun testSpeakerVerificationResultTypes() {
        assertNotNull(SpeakerVerificationResult.Verified)
        assertNotNull(SpeakerVerificationResult.NotVerified)
        assertNotNull(SpeakerVerificationResult.LowConfidence)
        assertNotNull(SpeakerVerificationResult.ModelUnavailable)
        assertNotNull(SpeakerVerificationResult.ProfileNotEnrolled)
    }

    @Test
    fun testVoiceConversationEventTypes() {
        // Test Delta
        val delta = VoiceConversationEvent.Delta("متن جدید")
        assertEquals("متن جدید", delta.text)
        
        // Test Completed
        assertNotNull(VoiceConversationEvent.Completed)
        
        // Test Failed
        val failed = VoiceConversationEvent.Failed("خطا")
        assertEquals("خطا", failed.message)
        
        // Test ConfirmationRequired
        val confirmation = VoiceConversationEvent.ConfirmationRequired("خلاصه")
        assertEquals("خلاصه", confirmation.summary)
    }
}
