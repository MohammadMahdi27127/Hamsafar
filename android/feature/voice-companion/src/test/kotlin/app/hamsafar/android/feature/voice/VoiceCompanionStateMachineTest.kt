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
    @Test fun everyApprovedLifecycleEdgeIsAcceptedAndEveryOtherEdgeIsRejected() {
        val expected = mapOf(
            VoiceCompanionPhase.DISABLED to setOf(VoiceCompanionPhase.ELIGIBILITY_CHECK, VoiceCompanionPhase.CLOSED),
            VoiceCompanionPhase.ELIGIBILITY_CHECK to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ERROR, VoiceCompanionPhase.DISABLED),
            VoiceCompanionPhase.ARMED to setOf(VoiceCompanionPhase.WAKE_CANDIDATE, VoiceCompanionPhase.SESSION_STARTING, VoiceCompanionPhase.WAITING_PERMISSION, VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.DISABLED),
            VoiceCompanionPhase.WAKE_CANDIDATE to setOf(VoiceCompanionPhase.SPEAKER_VERIFY, VoiceCompanionPhase.ARMED, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.SPEAKER_VERIFY to setOf(VoiceCompanionPhase.SESSION_STARTING, VoiceCompanionPhase.ARMED, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.SESSION_STARTING to setOf(VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.LISTENING, VoiceCompanionPhase.ERROR, VoiceCompanionPhase.ENDING),
            VoiceCompanionPhase.STANDBY to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.LISTENING, VoiceCompanionPhase.WAITING_PERMISSION, VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.LISTENING to setOf(VoiceCompanionPhase.TRANSCRIBING, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.TRANSCRIBING to setOf(VoiceCompanionPhase.AGENT_PROCESSING, VoiceCompanionPhase.WAITING_PERMISSION, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.AGENT_PROCESSING to setOf(VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.EXECUTING, VoiceCompanionPhase.SPEAKING, VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.WAITING_PERMISSION to setOf(VoiceCompanionPhase.AGENT_PROCESSING, VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.EXECUTING, VoiceCompanionPhase.SPEAKING, VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.WAITING_CONFIRMATION to setOf(VoiceCompanionPhase.EXECUTING, VoiceCompanionPhase.AGENT_PROCESSING, VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.EXECUTING to setOf(VoiceCompanionPhase.SPEAKING, VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.SPEAKING to setOf(VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.ERROR),
            VoiceCompanionPhase.RECOVERING to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.STANDBY, VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.EXECUTING, VoiceCompanionPhase.SPEAKING, VoiceCompanionPhase.ERROR, VoiceCompanionPhase.ENDING),
            VoiceCompanionPhase.ERROR to setOf(VoiceCompanionPhase.ELIGIBILITY_CHECK, VoiceCompanionPhase.RECOVERING, VoiceCompanionPhase.SESSION_STARTING, VoiceCompanionPhase.WAITING_PERMISSION, VoiceCompanionPhase.WAITING_CONFIRMATION, VoiceCompanionPhase.ENDING, VoiceCompanionPhase.DISABLED),
            VoiceCompanionPhase.ENDING to setOf(VoiceCompanionPhase.ARMED, VoiceCompanionPhase.DISABLED, VoiceCompanionPhase.CLOSED),
            VoiceCompanionPhase.CLOSED to emptySet(),
        )

        for (from in VoiceCompanionPhase.entries) {
            for (to in VoiceCompanionPhase.entries) {
                val machine = VoiceCompanionStateMachine(VoiceCompanionState(phase = from))
                assertEquals("$from -> $to", to in expected.getValue(from), machine.transition(to))
                if (to in expected.getValue(from)) assertEquals(to, machine.state.value.phase)
                else assertEquals(from, machine.state.value.phase)
            }
        }
    }

    @Test fun generationRejectsStaleCallbacksAndCancelIsIdempotent() {
        val machine = VoiceCompanionStateMachine(VoiceCompanionState(enabled = true, phase = VoiceCompanionPhase.ARMED))
        val first = requireNotNull(machine.beginSession())
        assertTrue(machine.accepts(first))
        machine.cancel()
        assertFalse(machine.accepts(first))
        assertTrue(machine.cancel())
        assertEquals(VoiceCompanionPhase.ARMED, machine.state.value.phase)
    }
    @Test fun terminationIsIdempotentAndClosesFutureTransitions() {
        val machine = VoiceCompanionStateMachine()
        assertTrue(machine.terminate()); assertTrue(machine.terminate())
        assertEquals(VoiceCompanionPhase.CLOSED, machine.state.value.phase)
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
