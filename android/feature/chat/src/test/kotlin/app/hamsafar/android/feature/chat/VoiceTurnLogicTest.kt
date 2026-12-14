package app.hamsafar.android.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTurnLogicTest {

    @Test
    fun `listening only allowed from idle ready stopped or error`() {
        assertTrue(VoiceTurnLogic.canBeginListening(VoiceModeState.IDLE))
        assertTrue(VoiceTurnLogic.canBeginListening(VoiceModeState.READY_FOR_NEXT_TURN))
        assertTrue(VoiceTurnLogic.canBeginListening(VoiceModeState.STOPPED))
        assertTrue(VoiceTurnLogic.canBeginListening(VoiceModeState.ERROR))
        assertFalse(VoiceTurnLogic.canBeginListening(VoiceModeState.LISTENING))
        assertFalse(VoiceTurnLogic.canBeginListening(VoiceModeState.SPEAKING))
        assertFalse(VoiceTurnLogic.canBeginListening(VoiceModeState.WAITING_FOR_AI))
    }

    @Test
    fun `safe turn cycle goes listen transcribe wait speak ready`() {
        var state = VoiceModeState.LISTENING
        state = VoiceTurnLogic.afterFinalTranscript(state)
        assertEquals(VoiceModeState.TRANSCRIBING, state)
        state = VoiceTurnLogic.afterSend(state)
        assertEquals(VoiceModeState.WAITING_FOR_AI, state)
        state = VoiceTurnLogic.afterAssistant(state, ttsAvailable = true)
        assertEquals(VoiceModeState.SPEAKING, state)
        state = VoiceTurnLogic.afterSpeech(state)
        assertEquals(VoiceModeState.READY_FOR_NEXT_TURN, state)
    }

    @Test
    fun `assistant without persian tts falls back to text state`() {
        assertEquals(
            VoiceModeState.TTS_UNAVAILABLE,
            VoiceTurnLogic.afterAssistant(VoiceModeState.WAITING_FOR_AI, ttsAvailable = false),
        )
    }

    @Test
    fun `microphone and speech playback are mutually exclusive`() {
        assertTrue(VoiceTurnLogic.micActive(VoiceModeState.LISTENING))
        assertTrue(VoiceTurnLogic.micActive(VoiceModeState.TRANSCRIBING))
        assertFalse(VoiceTurnLogic.micActive(VoiceModeState.SPEAKING))
        assertTrue(VoiceTurnLogic.speaking(VoiceModeState.SPEAKING))
        assertFalse(VoiceTurnLogic.speaking(VoiceModeState.LISTENING))
    }

    @Test
    fun `assistant transition ignored when not waiting`() {
        assertEquals(
            VoiceModeState.LISTENING,
            VoiceTurnLogic.afterAssistant(VoiceModeState.LISTENING, ttsAvailable = true),
        )
    }
}
