package app.hamsafar.android.core.sync

import app.hamsafar.android.core.common.AppResult

/**
 * Dedicated synchronization boundary (Appendix D): Outbox/Inbox, cursor
 * advancement only after local commit, idempotency, conflict surface to UI.
 * No sync behavior is implemented in Foundation; the engine implementation
 * lands with its contract phase (C-07). Backend remains source of truth.
 */
interface SyncEngine {
    suspend fun syncNow(): AppResult<Unit>
    fun pendingOperationCount(): Int
}
