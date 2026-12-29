package app.hamsafar.android.feature.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceFramePresentationTest {
    @Test
    fun everyAuthoritativePhaseMapsToOneFrameState() {
        val expected = mapOf(
            VoiceCompanionPhase.DISABLED to VoiceFrameStatus.IDLE,
            VoiceCompanionPhase.ELIGIBILITY_CHECK to VoiceFrameStatus.ACTIVATING,
            VoiceCompanionPhase.ARMED to VoiceFrameStatus.IDLE,
            VoiceCompanionPhase.WAKE_CANDIDATE to VoiceFrameStatus.ACTIVATING,
            VoiceCompanionPhase.SPEAKER_VERIFY to VoiceFrameStatus.ACTIVATING,
            VoiceCompanionPhase.SESSION_STARTING to VoiceFrameStatus.ACTIVATING,
            VoiceCompanionPhase.STANDBY to VoiceFrameStatus.IDLE,
            VoiceCompanionPhase.LISTENING to VoiceFrameStatus.LISTENING,
            VoiceCompanionPhase.TRANSCRIBING to VoiceFrameStatus.TRANSCRIBING,
            VoiceCompanionPhase.AGENT_PROCESSING to VoiceFrameStatus.PROCESSING,
            VoiceCompanionPhase.WAITING_PERMISSION to VoiceFrameStatus.RECOVERING,
            VoiceCompanionPhase.WAITING_CONFIRMATION to VoiceFrameStatus.WAITING_CONFIRMATION,
            VoiceCompanionPhase.EXECUTING to VoiceFrameStatus.EXECUTING,
            VoiceCompanionPhase.SPEAKING to VoiceFrameStatus.SPEAKING,
            VoiceCompanionPhase.RECOVERING to VoiceFrameStatus.RECOVERING,
            VoiceCompanionPhase.ERROR to VoiceFrameStatus.ERROR,
            VoiceCompanionPhase.ENDING to VoiceFrameStatus.IDLE,
            VoiceCompanionPhase.CLOSED to VoiceFrameStatus.IDLE,
        )
        assertEquals(VoiceCompanionPhase.entries.toSet(), expected.keys)
        expected.forEach { (phase, status) ->
            assertEquals(status, VoiceFramePresentation.from(VoiceCompanionState(phase = phase)).status)
        }
    }

    @Test
    fun audioMeterIsRealListeningInputAndOtherStatesShowSilence() {
        val listening = VoiceFramePresentation.from(VoiceCompanionState(phase = VoiceCompanionPhase.LISTENING, audioLevel = 0.72f))
        assertEquals(0.72f, listening.audioLevel, 0f)
        assertEquals(0f, VoiceFramePresentation.from(VoiceCompanionState(phase = VoiceCompanionPhase.AGENT_PROCESSING, audioLevel = 0.72f)).audioLevel, 0f)
    }

    @Test
    fun transcriptResponseAndConfirmationDetailComeFromSessionState() {
        val presentation = VoiceFramePresentation.from(
            VoiceCompanionState(
                phase = VoiceCompanionPhase.WAITING_CONFIRMATION,
                transcript = "درخواست من",
                assistantText = "پاسخ",
                confirmationPrompt = "تأیید می‌کنید؟",
            ),
        )
        assertEquals("درخواست من", presentation.transcript)
        assertEquals("پاسخ", presentation.response)
        assertEquals("تأیید می‌کنید؟", presentation.detail)
    }
}
