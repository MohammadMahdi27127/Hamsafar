package app.hamsafar.android.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [AgentRunLifecycle] status classification.
 */
class AgentRunLifecycleTest {

    @Test
    fun `queued maps to QUEUED and is not terminal`() {
        val phase = AgentRunLifecycle.phaseFor("queued")
        assertEquals(AgentRunPhase.QUEUED, phase)
        assertFalse(phase.isTerminal)
    }

    @Test
    fun `all running statuses map to RUNNING`() {
        val statuses = listOf(
            "loading_context",
            "calling_model",
            "parsing_model_output",
            "validating_tool_call",
            "policy_evaluation",
            "executing_backend_tool",
            "processing_tool_result",
        )
        statuses.forEach { status ->
            val phase = AgentRunLifecycle.phaseFor(status)
            assertEquals("expected RUNNING for '$status'", AgentRunPhase.RUNNING, phase)
            assertFalse(phase.isTerminal)
        }
    }

    @Test
    fun `awaiting_confirmation is WAITING_USER_ACTION and not terminal`() {
        val phase = AgentRunLifecycle.phaseFor("awaiting_confirmation")
        assertEquals(AgentRunPhase.WAITING_USER_ACTION, phase)
        assertFalse(phase.isTerminal)
        assertTrue(AgentRunLifecycle.isWaitingForUser("awaiting_confirmation"))
    }

    @Test
    fun `awaiting_device is WAITING_USER_ACTION and not terminal`() {
        val phase = AgentRunLifecycle.phaseFor("awaiting_device")
        assertEquals(AgentRunPhase.WAITING_USER_ACTION, phase)
        assertFalse(phase.isTerminal)
        assertTrue(AgentRunLifecycle.isWaitingForUser("awaiting_device"))
    }

    @Test
    fun `needs_user_input is WAITING_USER_ACTION and not terminal`() {
        val phase = AgentRunLifecycle.phaseFor("needs_user_input")
        assertEquals(AgentRunPhase.WAITING_USER_ACTION, phase)
        assertFalse(phase.isTerminal)
        assertTrue(AgentRunLifecycle.isWaitingForUser("needs_user_input"))
    }

    @Test
    fun `completed is terminal COMPLETED`() {
        val phase = AgentRunLifecycle.phaseFor("completed")
        assertEquals(AgentRunPhase.COMPLETED, phase)
        assertTrue(phase.isTerminal)
        assertFalse(AgentRunLifecycle.isWaitingForUser("completed"))
    }

    @Test
    fun `cancelled is terminal CANCELLED`() {
        val phase = AgentRunLifecycle.phaseFor("cancelled")
        assertEquals(AgentRunPhase.CANCELLED, phase)
        assertTrue(phase.isTerminal)
    }

    @Test
    fun `failed and timed_out are terminal RETRYABLE`() {
        for (status in listOf("failed", "timed_out")) {
            assertEquals("expected RETRYABLE for '$status'", AgentRunPhase.RETRYABLE, AgentRunLifecycle.phaseFor(status))
            assertTrue(AgentRunLifecycle.isRetryable(status))
        }
    }

    @Test
    fun `rejected and blocked are non-retryable FAILED`() {
        for (status in listOf("rejected", "blocked")) {
            assertEquals("expected FAILED for '$status'", AgentRunPhase.FAILED, AgentRunLifecycle.phaseFor(status))
            assertFalse(AgentRunLifecycle.isRetryable(status))
        }
    }

    @Test
    fun `unknown status fails closed as FAILED`() {
        val phase = AgentRunLifecycle.phaseFor("some_unknown_status")
        assertEquals(AgentRunPhase.FAILED, phase)
        assertTrue(phase.isTerminal)
    }

    @Test
    fun `null and blank status fail closed as FAILED`() {
        assertEquals(AgentRunPhase.FAILED, AgentRunLifecycle.phaseFor(null))
        assertEquals(AgentRunPhase.FAILED, AgentRunLifecycle.phaseFor(""))
        assertEquals(AgentRunPhase.FAILED, AgentRunLifecycle.phaseFor("  "))
    }

    @Test
    fun `isTerminal is consistent with phase isTerminal`() {
        val statuses = listOf("queued", "running", "completed", "failed", "cancelled", "timed_out", "rejected")
        statuses.forEach { status ->
            val expected = AgentRunLifecycle.phaseFor(status).isTerminal
            assertEquals(
                "isTerminal mismatch for '$status'",
                expected,
                AgentRunLifecycle.isTerminal(status),
            )
        }
    }
}
