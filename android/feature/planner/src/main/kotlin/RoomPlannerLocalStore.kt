package app.hamsafar.android.feature.planner
import app.hamsafar.android.core.common.HamsafarClock

import app.hamsafar.android.core.database.AppliedChangeEntity
import app.hamsafar.android.core.model.DeviceId
import app.hamsafar.android.core.database.HamsafarDatabase
import app.hamsafar.android.core.database.LocalSyncConflictEntity
import app.hamsafar.android.core.database.OutboxOperationEntity
import app.hamsafar.android.core.database.PlannerReminderEntity
import app.hamsafar.android.core.database.PlannerTaskEntity
import app.hamsafar.android.core.database.PlanningProposalEntity
import app.hamsafar.android.core.database.ProposalItemEntity
import app.hamsafar.android.core.model.SyncCursor
import app.hamsafar.android.core.database.SyncCursorEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Room-backed [PlannerLocalStore] (Phase 5 audit completion).
 *
 * Persistence lives in :core:database (`HamsafarDatabase`); this
 * adapter maps entities <-> feature models and enforces the store
 * invariants inside real Room transactions:
 * - entity write + outbox append commit or roll back together
 *   (`runInTransaction`, ON CONFLICT ABORT on operation_id reuse);
 * - pull page application and dedupe use the applied_changes log;
 * - the cursor row is written only after the page applies
 *   (repository advances it post-apply, same contract as the
 *   in-memory store).
 *
 * Every operation is `suspend` and dispatches its blocking DAO work to
 * Dispatchers.IO inside this store (the same boundary strategy as the
 * Scanner Room store): callers may invoke it from any thread/coroutine
 * context — including the Main thread — without Room's main-thread
 * assertion firing. `allowMainThreadQueries` is never used, and
 * multi-step operations (entity+outbox, dedupe+apply) stay inside a
 * single IO block / transaction so their atomicity is unchanged.
 * `applyPulledChange` marks the change applied, runs the caller's
 * apply step, and removes the applied-row again if apply throws, so a
 * failed pull application remains retryable (mirrors the in-memory
 * store contract).
 *
 * Compile-blocking dependency (B-08): androidx.room runtime/compiler
 * versions in the Version Catalog — see PlannerRoom.kt header.
 */
class RoomPlannerLocalStore(
    private val database: HamsafarDatabase,
    private val clock: HamsafarClock,
) : PlannerLocalStore {

    private val tasks get() = database.plannerTasks()
    private val proposals get() = database.planningProposals()
    private val sync get() = database.syncOutbox()

    /** Run blocking DAO work off the caller's thread (Room requirement). */
    private suspend fun <T> io(block: suspend () -> T): T =
        withContext(Dispatchers.IO) { block() }

    override suspend fun task(id: String): PlannerTask? = io { tasks.getById(id)?.toModel() }

    override suspend fun tasks(): List<PlannerTask> = io { tasks.listVisible().map { it.toModel() } }

    override suspend fun remindersFor(taskId: String): List<PlannerReminder> =
        io { tasks.remindersFor(taskId).map { it.toModel() } }

    override suspend fun proposal(id: String): PlanningProposal? = io {
        val entity = proposals.getById(id) ?: return@io null
        entity.toModel(proposals.itemsFor(id).map { it.toModel() })
    }

    override suspend fun proposals(): List<PlanningProposal> = io {
        proposals.listAll().map { entity ->
            entity.toModel(proposals.itemsFor(entity.id).map { it.toModel() })
        }
    }

    override suspend fun conflicts(): List<PlannerConflict> =
        io { sync.conflicts().map { it.toModel() } }

    override suspend fun pendingOutbox(): List<SyncOutboxOperation> =
        io { sync.pending().map { it.toModel() } }

    override suspend fun pullCursor(): SyncCursor = io { SyncCursor(sync.cursor() ?: "0") }

    override suspend fun putTaskWithOutbox(task: PlannerTask, operation: SyncOutboxOperation?) {
        io {
            database.runInTransaction {
                tasks.upsert(task.toEntity())
                if (operation != null) {
                    sync.insert(operation.toEntity(clock.nowEpochMs()))
                }
            }
        }
    }

    override suspend fun putOutboxOnly(operation: SyncOutboxOperation) {
        io { sync.insert(operation.toEntity(clock.nowEpochMs())) }
    }

    override suspend fun putReminder(reminder: PlannerReminder) {
        io { tasks.upsertReminder(reminder.toEntity()) }
    }

    override suspend fun putProposal(proposal: PlanningProposal) {
        io {
            proposals.upsertWithItems(
                proposal.toEntity(),
                proposal.items.map { it.toEntity(proposal.id) },
            )
        }
    }

    override suspend fun putConflict(conflict: PlannerConflict, serverPayload: Map<String, Any?>?) {
        io { sync.upsertConflict(conflict.toEntity(serverPayload)) }
    }

    override suspend fun updateOutbox(operationId: String, transform: (SyncOutboxOperation) -> SyncOutboxOperation) {
        io {
            val current = sync.pending().firstOrNull { it.operationId == operationId }?.toModel()
                ?: return@io
            val updated = transform(current)
            database.runInTransaction {
                if (updated.payload != current.payload) {
                    sync.updatePayload(operationId, PlannerJson.write(updated.payload))
                }
                sync.updateState(operationId, updated.state.wire, updated.attemptCount)
            }
        }
    }

    override suspend fun applyPulledChange(
        entityType: String,
        entityId: String,
        entityVersion: Long,
        apply: suspend () -> Unit,
    ): Boolean = io {
        val inserted = sync.insertApplied(AppliedChangeEntity(entityType, entityId, entityVersion))
        if (inserted == -1L) return@io false
        try {
            apply()
        } catch (e: Exception) {
            sync.deleteApplied(entityType, entityId, entityVersion)
            throw e
        }
        true
    }

    override suspend fun advanceCursor(cursor: SyncCursor) {
        io { sync.setCursor(SyncCursorEntity(cursor = cursor.value)) }
    }

    override suspend fun clearConflict(id: String) {
        io { sync.deleteConflict(id) }
    }

    override suspend fun serverPayloadForConflict(id: String): Map<String, Any?>? =
        io { sync.conflictPayload(id)?.let { PlannerJson.readObject(it) } }

    // ---- entity <-> model mapping -----------------------------------------

    private fun PlannerTaskEntity.toModel(): PlannerTask = PlannerTask(
        id = id, title = title, description = description,
        status = TaskStatus.fromWire(status) ?: TaskStatus.PENDING,
        priority = priority, startAtEpochMs = startAtEpochMs, dueAtEpochMs = dueAtEpochMs,
        timezone = timezone, allDay = allDay, version = version,
        completedAtEpochMs = completedAtEpochMs, deletedAtEpochMs = deletedAtEpochMs,
    )

    private fun PlannerTask.toEntity(): PlannerTaskEntity = PlannerTaskEntity(
        id = id, title = title, description = description, status = status.wire,
        priority = priority, startAtEpochMs = startAtEpochMs, dueAtEpochMs = dueAtEpochMs,
        timezone = timezone, allDay = allDay, version = version,
        completedAtEpochMs = completedAtEpochMs, deletedAtEpochMs = deletedAtEpochMs,
    )

    private fun PlannerReminderEntity.toModel(): PlannerReminder = PlannerReminder(
        id = id, taskId = taskId, remindAtEpochMs = remindAtEpochMs, timezone = timezone,
        status = ReminderStatus.fromWire(status) ?: ReminderStatus.SCHEDULED,
        deliveryChannel = DeliveryChannel.fromWire(deliveryChannel) ?: DeliveryChannel.ANDROID_LOCAL,
        reminderType = ReminderType.fromWire(reminderType) ?: ReminderType.CUSTOM,
        version = version,
    )

    private fun PlannerReminder.toEntity(): PlannerReminderEntity = PlannerReminderEntity(
        id = id, taskId = taskId, remindAtEpochMs = remindAtEpochMs, timezone = timezone,
        status = status.wire, deliveryChannel = deliveryChannel.wire,
        reminderType = reminderType.wire, version = version,
    )

    private fun PlanningProposalEntity.toModel(items: List<ProposalItem>): PlanningProposal =
        PlanningProposal(
            id = id,
            status = ProposalStatus.fromWire(status) ?: ProposalStatus.DRAFT,
            summary = summary, version = version, items = items,
            expiresAtEpochMs = expiresAtEpochMs,
        )

    private fun PlanningProposal.toEntity(): PlanningProposalEntity = PlanningProposalEntity(
        id = id, status = status.wire, summary = summary, version = version,
        expiresAtEpochMs = expiresAtEpochMs,
    )

    private fun ProposalItemEntity.toModel(): ProposalItem {
        val p = PlannerJson.readObject(payloadJson) ?: emptyMap()
        return ProposalItem(
            id = id,
            itemType = ProposalItemType.fromWire(itemType) ?: ProposalItemType.TASK,
            payload = ProposalItemPayload(
                title = p["title"] as? String,
                description = p["description"] as? String,
                priority = (p["priority"] as? Number)?.toInt(),
                startAtEpochMs = PlannerWireTime.wireToEpochMs(p["start_at"] as? String),
                dueAtEpochMs = PlannerWireTime.wireToEpochMs(p["due_at"] as? String),
                allDay = p["all_day"] as? Boolean,
                taskItemPosition = (p["task_item_position"] as? Number)?.toInt(),
                remindAtEpochMs = PlannerWireTime.wireToEpochMs(p["remind_at"] as? String),
                deliveryChannel = p["delivery_channel"] as? String,
                reminderType = p["reminder_type"] as? String,
                timezone = p["timezone"] as? String,
            ),
            schemaVersion = schemaVersion, position = position,
            validationStatus = ValidationStatus.fromWire(validationStatus) ?: ValidationStatus.INVALID,
        )
    }

    private fun ProposalItem.toEntity(proposalId: String): ProposalItemEntity =
        ProposalItemEntity(
            id = id, proposalId = proposalId, itemType = itemType.wire,
            payloadJson = PlannerJson.write(payloadToWireMap(payload)),
            schemaVersion = schemaVersion, position = position,
            validationStatus = validationStatus.wire,
        )

    private fun payloadToWireMap(payload: ProposalItemPayload): Map<String, Any?> {
        val out = mutableMapOf<String, Any?>()
        payload.title?.let { out["title"] = it }
        payload.description?.let { out["description"] = it }
        payload.priority?.let { out["priority"] = it }
        payload.startAtEpochMs?.let { out["start_at"] = PlannerWireTime.epochMsToWire(it) }
        payload.dueAtEpochMs?.let { out["due_at"] = PlannerWireTime.epochMsToWire(it) }
        payload.allDay?.let { out["all_day"] = it }
        payload.taskItemPosition?.let { out["task_item_position"] = it }
        payload.remindAtEpochMs?.let { out["remind_at"] = PlannerWireTime.epochMsToWire(it) }
        payload.deliveryChannel?.let { out["delivery_channel"] = it }
        payload.reminderType?.let { out["reminder_type"] = it }
        payload.timezone?.let { out["timezone"] = it }
        return out
    }

    private fun OutboxOperationEntity.toModel(): SyncOutboxOperation = SyncOutboxOperation(
        operationId = operationId, deviceId = DeviceId(deviceId),
        entityType = entityType, entityId = entityId, operation = operation,
        baseVersion = baseVersion,
        payload = PlannerJson.readObject(payloadJson) ?: emptyMap(),
        payloadSchemaVersion = payloadSchemaVersion,
        state = OutboxState.entries.firstOrNull { it.wire == state } ?: OutboxState.PENDING,
        attemptCount = attemptCount,
    )

    private fun SyncOutboxOperation.toEntity(createdAtEpochMs: Long): OutboxOperationEntity =
        OutboxOperationEntity(
            operationId = operationId, deviceId = deviceId.value,
            entityType = entityType, entityId = entityId, operation = operation,
            baseVersion = baseVersion, payloadJson = PlannerJson.write(payload),
            payloadSchemaVersion = payloadSchemaVersion, state = state.wire,
            attemptCount = attemptCount, createdAtEpochMs = createdAtEpochMs,
        )

    private fun LocalSyncConflictEntity.toModel(): PlannerConflict {
        val fieldsRaw = PlannerJson.readObject("{\"f\":$conflictingFieldsJson}")
        @Suppress("UNCHECKED_CAST")
        val fields = (fieldsRaw?.get("f") as? List<*>)?.map { it.toString() } ?: emptyList()
        return PlannerConflict(
            id = id, entityType = entityType, entityId = entityId,
            baseVersion = baseVersion, serverVersion = serverVersion,
            conflictingFields = fields,
        )
    }

    private fun PlannerConflict.toEntity(serverPayload: Map<String, Any?>?): LocalSyncConflictEntity =
        LocalSyncConflictEntity(
            id = id, entityType = entityType, entityId = entityId,
            baseVersion = baseVersion, serverVersion = serverVersion,
            conflictingFieldsJson = PlannerJson.write(conflictingFields),
            serverPayloadJson = serverPayload?.let { PlannerJson.write(it) },
        )
}
