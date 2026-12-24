package app.hamsafar.android.feature.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsBoundaryAndRecoveryTest {

    @Test
    fun accountBoundaryCancelsWorkAndReconcilesOnlyPreAuthToAuthenticated() {
        val login = SmsAccountBoundary.plan(
            null,
            "account:u1",
        ) ?: error("expected login transition")
        assertEquals(SmsDependencies.PREAUTH_OWNER_KEY, login.previousOwnerKey)
        assertEquals("account:u1", login.currentOwnerKey)
        assertTrue(login.cancelOwnerKeys.contains("account:u1"))
        assertTrue(login.cancelOwnerKeys.contains(SmsDependencies.PREAUTH_OWNER_KEY))
        assertTrue(login.reconcilePreAuth)
        assertEquals("account:u1", login.enqueueRecoveryFor)

        val switch = SmsAccountBoundary.plan("account:u1", "account:u2")!!
        assertFalse(switch.reconcilePreAuth)
        assertEquals(setOf("account:u1", "account:u2"), switch.cancelOwnerKeys)
        assertEquals("account:u2", switch.enqueueRecoveryFor)

        val logout = SmsAccountBoundary.plan("account:u2", null)!!
        assertFalse(logout.reconcilePreAuth)
        assertNull(logout.enqueueRecoveryFor)
        assertTrue(logout.cancelOwnerKeys.contains("account:u2"))

        assertNull(SmsAccountBoundary.plan("account:u1", "account:u1"))
        assertNull(SmsAccountBoundary.plan(null, SmsDependencies.PREAUTH_OWNER_KEY))
    }

    @Test
    fun permissionDenialIsRecoverableAndTransientFailuresRetryThenFail() {
        assertTrue(SmsDeliveryPolicy.isPermissionBlocked(false, true))
        assertTrue(SmsDeliveryPolicy.isPermissionBlocked(true, false))
        assertFalse(SmsDeliveryPolicy.isPermissionBlocked(true, true))
        assertEquals(
            SmsRoomStore.NOTIFY_RETRY_PENDING,
            SmsDeliveryPolicy.statusWhenPermissionBlocked(),
        )
        assertEquals(
            SmsRoomStore.NOTIFY_RETRY_PENDING,
            SmsDeliveryPolicy.statusAfterTransientFailure(attemptCount = 0),
        )
        assertEquals(
            SmsRoomStore.NOTIFY_RETRY_PENDING,
            SmsDeliveryPolicy.statusAfterTransientFailure(attemptCount = 1),
        )
        assertEquals(
            SmsRoomStore.NOTIFY_FAILED,
            SmsDeliveryPolicy.statusAfterTransientFailure(attemptCount = 2),
        )
    }

    @Test
    fun recoveryPlanDefersQuietHoursAndStaleClaimsButSkipsTerminalStates() {
        val now = 1_000_000L
        val stale = 600_000L

        assertEquals(
            0L,
            SmsRecoveryPlan.notificationDelayMs(
                SmsRoomStore.NOTIFY_PENDING, now, now, stale, 0L,
            ),
        )
        assertEquals(
            0L,
            SmsRecoveryPlan.notificationDelayMs(
                SmsRoomStore.NOTIFY_RETRY_PENDING, now, now, stale, 0L,
            ),
        )
        assertEquals(
            90_000L,
            SmsRecoveryPlan.notificationDelayMs(
                SmsRoomStore.NOTIFY_SUPPRESSED, now, now, stale, 90_000L,
            ),
        )
        // A fresh claim belongs to an in-flight worker: wait until stale.
        assertEquals(
            300_000L,
            SmsRecoveryPlan.notificationDelayMs(
                SmsRoomStore.NOTIFY_CLAIMED, now - 300_000L, now, stale, 0L,
            ),
        )
        // A crash-abandoned claim is immediately recoverable.
        assertEquals(
            0L,
            SmsRecoveryPlan.notificationDelayMs(
                SmsRoomStore.NOTIFY_CLAIMED, now - stale, now, stale, 0L,
            ),
        )

        for (terminal in listOf(
            SmsRoomStore.NOTIFY_DELIVERED,
            SmsRoomStore.NOTIFY_CANCELLED,
            SmsRoomStore.NOTIFY_FAILED,
        )) {
            assertNull(SmsRecoveryPlan.notificationDelayMs(terminal, now, now, stale, 0L))
        }
        assertNotNull(SmsRoomStore.NOTIFY_CLAIMED)
    }
}
