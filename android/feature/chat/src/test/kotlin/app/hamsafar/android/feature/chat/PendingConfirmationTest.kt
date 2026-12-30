package app.hamsafar.android.feature.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingConfirmationTest {
    private fun pending(
        runId: String = "run-1",
        conversationId: String = "conversation-1",
        confirmationStatus: String? = null,
        status: String = "awaiting_confirmation",
    ) = PendingConfirmation(
        runId = runId,
        conversationId = conversationId,
        invocationId = "invocation-1",
        status = status,
        confirmationId = "confirmation-1",
        boundInputHash = "sha256:input",
        confirmationStatus = confirmationStatus,
    )

    @Test fun exactRunConversationInvocationAndPayloadAreRequired() {
        assertTrue(pending().canResolve)
        assertFalse(pending(runId = "").canResolve)
        assertFalse(pending(conversationId = "").canResolve)
        assertFalse(pending().copy(invocationId = null).canResolve)
        assertFalse(pending().copy(confirmationId = null).canResolve)
        assertFalse(pending().copy(boundInputHash = null).canResolve)
    }

    @Test fun expiredApprovedRejectedOrCancelledConfirmationCannotResolve() {
        listOf("expired", "approved", "rejected", "cancelled").forEach { status ->
            assertFalse(pending(confirmationStatus = status).canResolve)
        }
    }

    @Test fun deviceAndInputWaitsAreNotConfirmationActions() {
        assertFalse(pending(status = "awaiting_device").canResolve)
        assertFalse(pending(status = "needs_user_input").canResolve)
    }
}
