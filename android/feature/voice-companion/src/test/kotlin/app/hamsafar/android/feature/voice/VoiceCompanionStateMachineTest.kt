package app.hamsafar.android.feature.voice

import org.junit.Assert.*
import org.junit.Test

class VoiceCompanionStateMachineTest {
    @Test fun legalLifecycleAndIllegalTransition() {
        val machine = VoiceCompanionStateMachine()
        assertFalse(machine.transition(VoiceCompanionPhase.LISTENING))
        assertTrue(machine.transition(VoiceCompanionPhase.ELIGIBILITY_CHECK))
        assertTrue(machine.transition(VoiceCompanionPhase.ARMED))
        assertTrue(machine.transition(VoiceCompanionPhase.SESSION_STARTING))
        assertTrue(machine.transition(VoiceCompanionPhase.LISTENING))
        assertTrue(machine.transition(VoiceCompanionPhase.TRANSCRIBING))
        assertTrue(machine.transition(VoiceCompanionPhase.AGENT_PROCESSING))
        assertTrue(machine.transition(VoiceCompanionPhase.SPEAKING))
        assertTrue(machine.transition(VoiceCompanionPhase.STANDBY))
    }
    @Test fun generationRejectsStaleCallbacksAndCancelIsIdempotent() {
        val machine = VoiceCompanionStateMachine(VoiceCompanionState(enabled = true, phase = VoiceCompanionPhase.ARMED))
        val first = machine.beginSession()
        assertTrue(machine.accepts(first))
        machine.cancel()
        assertFalse(machine.accepts(first))
        assertTrue(machine.cancel())
        assertEquals(VoiceCompanionPhase.ARMED, machine.state.phase)
    }
    @Test fun terminationIsIdempotentAndClosesFutureTransitions() {
        val machine = VoiceCompanionStateMachine()
        assertTrue(machine.terminate()); assertTrue(machine.terminate())
        assertEquals(VoiceCompanionPhase.CLOSED, machine.state.phase)
        assertFalse(machine.transition(VoiceCompanionPhase.DISABLED))
    }
    @Test fun recoveryAndConfirmationPathsAreExplicit() {
        val machine = VoiceCompanionStateMachine(VoiceCompanionState(phase = VoiceCompanionPhase.ERROR))
        assertTrue(machine.transition(VoiceCompanionPhase.RECOVERING)); assertTrue(machine.transition(VoiceCompanionPhase.STANDBY))
        assertTrue(machine.transition(VoiceCompanionPhase.LISTENING)); assertTrue(machine.transition(VoiceCompanionPhase.TRANSCRIBING))
        assertTrue(machine.transition(VoiceCompanionPhase.AGENT_PROCESSING)); assertTrue(machine.transition(VoiceCompanionPhase.WAITING_CONFIRMATION))
        assertTrue(machine.transition(VoiceCompanionPhase.EXECUTING))
    }
}
