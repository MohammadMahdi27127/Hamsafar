package app.hamsafar.android.core.network

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tests for [InMemoryAgentRunStore] and [AgentRunRef] contract, covering
 * save/load/clear semantics and idempotency across process-death-simulation
 * patterns.
 */
class AgentRunStoreTest {

    private fun store() = InMemoryAgentRunStore()

    @Test
    fun `save and load roundtrips all fields`() = runBlocking {
        val s = store()
        val ref = AgentRunRef(
            runId = "run-1",
            conversationId = "conv-1",
            clientMessageId = "msg-1",
            userMessageId = "umsg-1",
            lastKnownStatus = "queued",
            pendingInvocationId = "inv-1",
        )
        s.save(ref)
        assertEquals(ref, s.load("conv-1"))
    }

    @Test
    fun `load returns null when nothing saved`() = runBlocking {
        assertNull(store().load("unknown-conv"))
    }

    @Test
    fun `save replaces existing ref for same conversation`() = runBlocking {
        val s = store()
        val ref1 = AgentRunRef("run-1", "conv-1", "msg-1")
        val ref2 = AgentRunRef("run-2", "conv-1", "msg-2")
        s.save(ref1)
        s.save(ref2)
        assertEquals(ref2, s.load("conv-1"))
    }

    @Test
    fun `clear removes ref when run id matches`() = runBlocking {
        val s = store()
        s.save(AgentRunRef("run-1", "conv-1", "msg-1"))
        s.clear("conv-1", "run-1")
        assertNull(s.load("conv-1"))
    }

    @Test
    fun `clear does nothing when run id does not match`() = runBlocking {
        val s = store()
        val ref = AgentRunRef("run-1", "conv-1", "msg-1")
        s.save(ref)
        // Stale run id — should not clear the current ref.
        s.clear("conv-1", "run-stale")
        assertEquals(ref, s.load("conv-1"))
    }

    @Test
    fun `listConversationIds returns all saved conversations`() = runBlocking {
        val s = store()
        s.save(AgentRunRef("run-1", "conv-a", "msg-1"))
        s.save(AgentRunRef("run-2", "conv-b", "msg-2"))
        val ids = s.listConversationIds()
        assertEquals(setOf("conv-a", "conv-b"), ids.toSet())
    }

    @Test
    fun `listConversationIds returns empty list when nothing saved`() = runBlocking {
        assertEquals(emptyList<String>(), store().listConversationIds())
    }

    @Test
    fun `clear does not affect other conversations`() = runBlocking {
        val s = store()
        s.save(AgentRunRef("run-1", "conv-1", "msg-1"))
        s.save(AgentRunRef("run-2", "conv-2", "msg-2"))
        s.clear("conv-1", "run-1")
        assertNull(s.load("conv-1"))
        assertEquals("run-2", s.load("conv-2")?.runId)
    }
}
