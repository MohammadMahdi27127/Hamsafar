package app.hamsafar.android.feature.sms

/**
 * Pure account-scope transition plan for SMS isolation. Keeps the policy
 * testable while the composition root performs WorkManager/DB side effects.
 */
data class SmsAccountTransition(
    val previousOwnerKey: String,
    val currentOwnerKey: String,
    val cancelOwnerKeys: Set<String>,
    val reconcilePreAuth: Boolean,
    val enqueueRecoveryFor: String?,
)

object SmsAccountBoundary {
    fun plan(previousOwnerKey: String?, currentOwnerKey: String?): SmsAccountTransition? {
        val previous = previousOwnerKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: SmsDependencies.PREAUTH_OWNER_KEY
        val current = currentOwnerKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: SmsDependencies.PREAUTH_OWNER_KEY
        if (previous == current) return null
        val currentAuthenticated = current != SmsDependencies.PREAUTH_OWNER_KEY
        return SmsAccountTransition(
            previousOwnerKey = previous,
            currentOwnerKey = current,
            cancelOwnerKeys = setOf(previous, current),
            reconcilePreAuth = previous == SmsDependencies.PREAUTH_OWNER_KEY && currentAuthenticated,
            enqueueRecoveryFor = current.takeIf { currentAuthenticated },
        )
    }
}

/** Pure delivery permission/retry policy shared by the worker and tests. */
object SmsDeliveryPolicy {
    const val DEFAULT_MAX_ATTEMPTS = 3

    fun isPermissionBlocked(hasNotificationPermission: Boolean, notificationsEnabled: Boolean): Boolean =
        !hasNotificationPermission || !notificationsEnabled

    /**
     * Permission denial is recoverable: the row stays retryable so granting
     * permission later can deliver it, and must never be exhausted to FAILED.
     */
    fun statusWhenPermissionBlocked(): String = SmsRoomStore.NOTIFY_RETRY_PENDING

    fun statusAfterTransientFailure(
        attemptCount: Int,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    ): String = if (attemptCount + 1 < maxAttempts) {
        SmsRoomStore.NOTIFY_RETRY_PENDING
    } else {
        SmsRoomStore.NOTIFY_FAILED
    }
}

/** Pure scheduling policy for recovering durable notification deliveries. */
object SmsRecoveryPlan {
    /**
     * Returns the delay before a delivery worker run, or null for terminal
     * rows that must never be reposted automatically.
     */
    fun notificationDelayMs(
        status: String,
        updatedAtEpochMs: Long,
        nowEpochMs: Long,
        staleClaimMs: Long,
        quietHoursRemainingMs: Long,
    ): Long? = when (status) {
        SmsRoomStore.NOTIFY_PENDING,
        SmsRoomStore.NOTIFY_RETRY_PENDING -> 0L
        SmsRoomStore.NOTIFY_SUPPRESSED -> quietHoursRemainingMs.coerceAtLeast(0L)
        SmsRoomStore.NOTIFY_CLAIMED ->
            (updatedAtEpochMs + staleClaimMs - nowEpochMs).coerceAtLeast(0L)
        SmsRoomStore.NOTIFY_DELIVERED,
        SmsRoomStore.NOTIFY_CANCELLED,
        SmsRoomStore.NOTIFY_FAILED -> null
        else -> null
    }
}
