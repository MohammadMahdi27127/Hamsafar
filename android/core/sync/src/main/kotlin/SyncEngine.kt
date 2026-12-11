// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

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
