package app.hamsafar.android.feature.planner

import app.hamsafar.android.core.model.SyncCursor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local-first planner store boundary.
 *
 * The production implementation is Room (core:database README) with a
 * real transaction spanning entity writes + outbox appends. The
 * in-memory implementation below is the functional scaffold used by
 * the repository layer and by unit tests; it enforces the same
 * invariants in-process.
 *
 * All operations are `suspend`: production Room DAO calls are blocking,
 * so implementations must dispatch them off the caller's thread (the
 * Room implementation uses Dispatchers.IO — the same boundary strategy
 * as the Scanner store). Callers (repository/controller) therefore
 * never touch Room on the Main thread; `allowMainThreadQueries` is
 * never used.
 *
 * Invariants (SYNC_CONTRACT):
 * - a local mutation and its outbox operation land atomically;
 * - pull pages are applied BEFORE the cursor advances;
 * - an (entity_type, entity_id, entity_version) change is applied at
 *   most once (dedupe set survives restart via Room in production);
 * - conflicts are stored, never silently overwritten.
 */
interface PlannerLocalStore {
    suspend fun task(id: String): PlannerTask?
    suspend fun tasks(): List<PlannerTask>
    suspend fun remindersFor(taskId: String): List<PlannerReminder>
    suspend fun proposal(id: String): PlanningProposal?
    suspend fun proposals(): List<PlanningProposal>
    suspend fun conflicts(): List<PlannerConflict>
    suspend fun pendingOutbox(): List<SyncOutboxOperation>
    suspend fun pullCursor(): SyncCursor

    /** Entity + outbox append in one atomic step (offline-first write path). */
    suspend fun putTaskWithOutbox(task: PlannerTask, operation: SyncOutboxOperation?)

    /**
     * Persist an outbox-only operation (durable operation identity for
     * direct server mutations such as recurrence creation). The row must
     * survive process restart so a retry reuses the same operation_id /
     * Idempotency-Key. Such rows are NOT pushed by the sync coordinator
     * (their entity types are not sync-push types).
     */
    suspend fun putOutboxOnly(operation: SyncOutboxOperation)

    suspend fun putReminder(reminder: PlannerReminder)
    suspend fun putProposal(proposal: PlanningProposal)
    suspend fun putConflict(conflict: PlannerConflict, serverPayload: Map<String, Any?>?)

    /** Mark an outbox operation with its new state (attempts etc.). */
    suspend fun updateOutbox(operationId: String, transform: (SyncOutboxOperation) -> SyncOutboxOperation)

    /**
     * Apply a pulled change if unseen; returns true when applied.
     * The change is marked applied before [apply] runs and unmarked if
     * [apply] throws, so a failed application stays retryable while a
     * successful one is applied at most once. [apply] runs WITHOUT the
     * store lock held (it re-enters the store); the repository pull
     * loop is sequential, so no concurrent duplicate application can
     * race the mark.
     */
    suspend fun applyPulledChange(
        entityType: String,
        entityId: String,
        entityVersion: Long,
        apply: suspend () -> Unit,
    ): Boolean

    suspend fun advanceCursor(cursor: SyncCursor)
    suspend fun clearConflict(id: String)
    suspend fun serverPayloadForConflict(id: String): Map<String, Any?>?
}

class InMemoryPlannerLocalStore : PlannerLocalStore {
    private val mutex = Mutex()
    private val tasks = linkedMapOf<String, PlannerTask>()
    private val reminders = linkedMapOf<String, PlannerReminder>()
    private val proposals = linkedMapOf<String, PlanningProposal>()
    private val outbox = linkedMapOf<String, SyncOutboxOperation>()
    private val conflicts = linkedMapOf<String, PlannerConflict>()
    private val conflictPayloads = mutableMapOf<String, Map<String, Any?>?>()
    private val appliedChanges = mutableSetOf<String>()
    private var cursor = SyncCursor("0")

    override suspend fun task(id: String): PlannerTask? = mutex.withLock { tasks[id] }
    override suspend fun tasks(): List<PlannerTask> =
        mutex.withLock { tasks.values.filter { !it.isDeleted } }
    override suspend fun remindersFor(taskId: String): List<PlannerReminder> =
        mutex.withLock { reminders.values.filter { it.taskId == taskId } }
    override suspend fun proposal(id: String): PlanningProposal? =
        mutex.withLock { proposals[id] }
    override suspend fun proposals(): List<PlanningProposal> =
        mutex.withLock { proposals.values.toList() }
    override suspend fun conflicts(): List<PlannerConflict> =
        mutex.withLock { conflicts.values.toList() }
    override suspend fun pendingOutbox(): List<SyncOutboxOperation> =
        mutex.withLock {
            outbox.values.filter { it.state != OutboxState.COMPLETED && it.state != OutboxState.CANCELLED }
        }
    override suspend fun pullCursor(): SyncCursor = mutex.withLock { cursor }

    override suspend fun putTaskWithOutbox(task: PlannerTask, operation: SyncOutboxOperation?) {
        mutex.withLock {
            tasks[task.id] = task
            if (operation != null) {
                check(!outbox.containsKey(operation.operationId)) {
                    "operation_id must be stable and unique per logical operation"
                }
                outbox[operation.operationId] = operation
            }
        }
    }

    override suspend fun putOutboxOnly(operation: SyncOutboxOperation) {
        mutex.withLock {
            check(!outbox.containsKey(operation.operationId)) {
                "operation_id must be stable and unique per logical operation"
            }
            outbox[operation.operationId] = operation
        }
    }

    override suspend fun putReminder(reminder: PlannerReminder) {
        mutex.withLock { reminders[reminder.id] = reminder }
    }

    override suspend fun putProposal(proposal: PlanningProposal) {
        mutex.withLock { proposals[proposal.id] = proposal }
    }

    override suspend fun putConflict(conflict: PlannerConflict, serverPayload: Map<String, Any?>?) {
        mutex.withLock {
            conflicts[conflict.id] = conflict
            conflictPayloads[conflict.id] = serverPayload
        }
    }

    override suspend fun updateOutbox(
        operationId: String,
        transform: (SyncOutboxOperation) -> SyncOutboxOperation,
    ) {
        mutex.withLock {
            val current = outbox[operationId] ?: return@withLock
            outbox[operationId] = transform(current)
        }
    }

    override suspend fun applyPulledChange(
        entityType: String,
        entityId: String,
        entityVersion: Long,
        apply: suspend () -> Unit,
    ): Boolean {
        val key = "$entityType:$entityId:$entityVersion"
        mutex.withLock {
            if (key in appliedChanges) return false
            appliedChanges.add(key)
        }
        try {
            apply()
        } catch (e: Exception) {
            mutex.withLock { appliedChanges.remove(key) }
            throw e
        }
        return true
    }

    override suspend fun advanceCursor(cursor: SyncCursor) {
        mutex.withLock { this.cursor = cursor }
    }

    override suspend fun clearConflict(id: String) {
        mutex.withLock {
            conflicts.remove(id)
            conflictPayloads.remove(id)
        }
    }

    override suspend fun serverPayloadForConflict(id: String): Map<String, Any?>? =
        mutex.withLock { conflictPayloads[id] }
}
