// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

/**
 * Local-first planner store boundary.
 *
 * The production implementation is Room (core:database README) with a
 * real transaction spanning entity writes + outbox appends. The
 * in-memory implementation below is the functional scaffold used by
 * the repository layer today and by unit tests; it enforces the same
 * invariants in-process (single-threaded callers, synchronized blocks).
 *
 * Invariants (SYNC_CONTRACT):
 * - a local mutation and its outbox operation land atomically;
 * - pull pages are applied BEFORE the cursor advances;
 * - an (entity_type, entity_id, entity_version) change is applied at
 *   most once (dedupe set survives restart via Room in production);
 * - conflicts are stored, never silently overwritten.
 */
interface PlannerLocalStore {
    fun task(id: String): PlannerTask?
    fun tasks(): List<PlannerTask>
    fun remindersFor(taskId: String): List<PlannerReminder>
    fun proposal(id: String): PlanningProposal?
    fun proposals(): List<PlanningProposal>
    fun conflicts(): List<PlannerConflict>
    fun pendingOutbox(): List<SyncOutboxOperation>
    fun pullCursor(): SyncCursor

    /** Entity + outbox append in one atomic step (offline-first write path). */
    fun putTaskWithOutbox(task: PlannerTask, operation: SyncOutboxOperation?)

    fun putReminder(reminder: PlannerReminder)
    fun putProposal(proposal: PlanningProposal)
    fun putConflict(conflict: PlannerConflict, serverPayload: Map<String, Any?>?)

    /** Mark an outbox operation with its new state (attempts etc.). */
    fun updateOutbox(operationId: String, transform: (SyncOutboxOperation) -> SyncOutboxOperation)

    /** Apply a pulled change if unseen; returns true when applied. */
    fun applyPulledChange(
        entityType: String,
        entityId: String,
        entityVersion: Long,
        apply: () -> Unit,
    ): Boolean

    fun advanceCursor(cursor: SyncCursor)
    fun clearConflict(id: String)
    fun serverPayloadForConflict(id: String): Map<String, Any?>?
}

class InMemoryPlannerLocalStore : PlannerLocalStore {
    private val tasks = linkedMapOf<String, PlannerTask>()
    private val reminders = linkedMapOf<String, PlannerReminder>()
    private val proposals = linkedMapOf<String, PlanningProposal>()
    private val outbox = linkedMapOf<String, SyncOutboxOperation>()
    private val conflicts = linkedMapOf<String, PlannerConflict>()
    private val conflictPayloads = mutableMapOf<String, Map<String, Any?>?>()
    private val appliedChanges = mutableSetOf<String>()
    private var cursor = SyncCursor("0")

    @Synchronized override fun task(id: String): PlannerTask? = tasks[id]
    @Synchronized override fun tasks(): List<PlannerTask> = tasks.values.filter { !it.isDeleted }
    @Synchronized override fun remindersFor(taskId: String): List<PlannerReminder> =
        reminders.values.filter { it.taskId == taskId }
    @Synchronized override fun proposal(id: String): PlanningProposal? = proposals[id]
    @Synchronized override fun proposals(): List<PlanningProposal> = proposals.values.toList()
    @Synchronized override fun conflicts(): List<PlannerConflict> = conflicts.values.toList()
    @Synchronized override fun pendingOutbox(): List<SyncOutboxOperation> =
        outbox.values.filter { it.state != OutboxState.COMPLETED && it.state != OutboxState.CANCELLED }
    @Synchronized override fun pullCursor(): SyncCursor = cursor

    @Synchronized
    override fun putTaskWithOutbox(task: PlannerTask, operation: SyncOutboxOperation?) {
        tasks[task.id] = task
        if (operation != null) {
            check(!outbox.containsKey(operation.operationId)) {
                "operation_id must be stable and unique per logical operation"
            }
            outbox[operation.operationId] = operation
        }
    }

    @Synchronized override fun putReminder(reminder: PlannerReminder) {
        reminders[reminder.id] = reminder
    }

    @Synchronized override fun putProposal(proposal: PlanningProposal) {
        proposals[proposal.id] = proposal
    }

    @Synchronized
    override fun putConflict(conflict: PlannerConflict, serverPayload: Map<String, Any?>?) {
        conflicts[conflict.id] = conflict
        conflictPayloads[conflict.id] = serverPayload
    }

    @Synchronized
    override fun updateOutbox(operationId: String, transform: (SyncOutboxOperation) -> SyncOutboxOperation) {
        val current = outbox[operationId] ?: return
        outbox[operationId] = transform(current)
    }

    @Synchronized
    override fun applyPulledChange(
        entityType: String,
        entityId: String,
        entityVersion: Long,
        apply: () -> Unit,
    ): Boolean {
        val key = "$entityType:$entityId:$entityVersion"
        if (key in appliedChanges) return false
        apply()
        appliedChanges.add(key)
        return true
    }

    @Synchronized override fun advanceCursor(cursor: SyncCursor) {
        this.cursor = cursor
    }

    @Synchronized
    override fun clearConflict(id: String) {
        conflicts.remove(id)
        conflictPayloads.remove(id)
    }

    @Synchronized override fun serverPayloadForConflict(id: String): Map<String, Any?>? =
        conflictPayloads[id]
}
