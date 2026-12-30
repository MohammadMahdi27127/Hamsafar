package app.hamsafar.android.feature.voice

import org.junit.Assert.*
import org.junit.Test

class VoiceCompanionContractsTest {
    @Test fun unavailableWakeWordFailsClosed() = kotlinx.coroutines.runBlocking {
        val engine = UnavailableWakeWordEngine()
        assertFalse(engine.isAvailable)
        assertTrue(engine.start("نام") { }.isFailure)
    }

    @Test fun unavailableSpeakerVerificationFailsClosed() {
        val engine = UnavailableSpeakerVerificationEngine()
        assertFalse(engine.isAvailable)
        assertEquals(SpeakerVerificationResult.ModelUnavailable, kotlinx.coroutines.runBlocking {
            engine.verify(byteArrayOf(1))
        })
    }

    @Test fun deviceWaitCannotExposeConfirmationBinding() {
        val pending = VoicePendingConfirmation(
            runId = "run-1",
            conversationId = "conversation-1",
            invocationId = "inv-1",
            confirmationId = "conf-1",
            boundInputHash = "hash-1",
            token = "token",
            summary = "device action",
            status = "awaiting_device",
        )
        assertFalse(pending.isBound)
    }

    @Test fun stateDefaultIsDisabled() {
        val state = VoiceCompanionState()
        assertEquals(VoiceCompanionPhase.DISABLED, state.phase)
        assertFalse(state.enabled)
    }
}
