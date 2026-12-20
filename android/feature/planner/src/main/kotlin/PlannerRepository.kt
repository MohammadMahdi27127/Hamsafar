package app.hamsafar.android.feature.planner
import app.hamsafar.android.core.common.HamsafarClock

import app.hamsafar.android.core.network.ApiRequest
import app.hamsafar.android.core.common.AppError
import app.hamsafar.android.core.common.AppResult
import app.hamsafar.android.core.model.DeviceId
import app.hamsafar.android.core.network.HamsafarApiTransport
import app.hamsafar.android.core.model.SyncCursor

import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import app.hamsafar.android.feature.planner.PlannerJson
import app.hamsafar.android.feature.planner.PlannerWireTime

/**
 * Planner repository: local-first writes, approval flow boundaries and
 * the SYNC_CONTRACT push/pull coordinator.
 *
 * Rules enforced here (Phase 5 brief + SYNC_CONTRACT):
 * - Tasks are NEVER created locally from a proposal; approval is a
 *   server transaction (Task+Reminder atomically) whose response is
 *   then applied to the local store. The approval Idempotency-Key is
 *   derived deterministically from (proposal id, version) so retries
 *   and double-taps cannot duplicate.
 * - Local mutations write entity + outbox atomically, then best-effort
 *   [syncNow]; failure to sync never rolls back the local write.
 * - Push keeps each operation_id stable across retries. Conflicts are
 *   surfaced as [PlannerConflict]s (outbox op -> blocked_conflict);
 *   nothing is overwritten silently. Resolution is an explicit user
 *   choice: keep-server applies the stored server snapshot;
 *   keep-client enqueues a NEW operation_id with
 *   base_version = server version (the old op is cancelled).
 * - Pull applies a full page before advancing the cursor; each change
 *   is applied at most once (store dedupe).
 *
 * Deferred sync (B-12 — authentication/device registration not yet
 * available): [transport] is nullable. With no transport, local task
 * operations still work fully against the local store/outbox, but
 * nothing is sent anywhere: [syncNow] and the proposal lifecycle
 * (approve/reject/revise) return a `remote_unavailable` failure
 * instead of pretending success, outbox entries stay durable for a
 * later sync, and no identity is fabricated (the injected [deviceId]
 * is the caller's real registered id, used only inside outbox ops).
 * Unauthenticated backend calls are never attempted.
 */
class PlannerRepository(
    private val store: PlannerLocalStore,
    private val transport: HamsafarApiTransport?,
    private val clock: HamsafarClock,
    private val deviceId: DeviceId,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
    private val deviceIdProvider: () -> DeviceId = { deviceId },
) {
    /** Serializes durable recurrence-create identity allocation. */
    private val recurrenceCreateMutex = Mutex()

    private fun remoteUnavailable(action: String): AppError = AppError(
        code = "remote_unavailable",
        message = "Remote $action unavailable: no authenticated transport configured. " +
            "Nothing was sent; local data is preserved for later synchronization.",
    )

    // ---- reads (local-first snapshots) -----------------------------------

    suspend fun tasks(): AppResult<List<PlannerTask>> = AppResult.Success(store.tasks())
    suspend fun proposals(): AppResult<List<PlanningProposal>> = AppResult.Success(store.proposals())
    suspend fun conflicts(): AppResult<List<PlannerConflict>> = AppResult.Success(store.conflicts())

    suspend fun remindersFor(taskId: String): AppResult<List<PlannerReminder>> =
        AppResult.Success(store.remindersFor(taskId))

    // ---- local writes (entity + outbox atomically) ------------------------

    suspend fun createTask(draft: PlannerTask): AppResult<PlannerTask> {
        val operation = SyncOutboxOperation(
            operationId = idFactory(),
            deviceId = deviceIdProvider(),
            entityType = "task",
            entityId = draft.id,
            operation = "create",
            baseVersion = null,
            payload = taskWirePayload(draft),
        )
        store.putTaskWithOutbox(draft, operation)
        syncNowBestEffort()
        return AppResult.Success(draft)
    }

    suspend fun updateTask(updated: PlannerTask): AppResult<PlannerTask> {
        val existing = store.task(updated.id)
            ?: return AppResult.Failure(AppError(code = "task_not_found", message = "Task not found locally."))
        val operation = if (existing.version == 0L && !existing.isDeleted) {
            // Never synced: fold the edit into the original create op if
            // it is still pending, else enqueue a fresh create.
            val pendingCreate = store.pendingOutbox().firstOrNull {
                it.entityId == updated.id && it.operation == "create" && it.state == OutboxState.PENDING
            }
            if (pendingCreate != null) {
                store.updateOutbox(pendingCreate.operationId) { it.copy(payload = taskWirePayload(updated)) }
                null
            } else {
                SyncOutboxOperation(
                    operationId = idFactory(), deviceId = deviceIdProvider(), entityType = "task",
                    entityId = updated.id, operation = "create", baseVersion = null,
                    payload = taskWirePayload(updated),
                )
            }
        } else {
            SyncOutboxOperation(
                operationId = idFactory(), deviceId = deviceIdProvider(), entityType = "task",
                entityId = updated.id, operation = "update", baseVersion = existing.version,
                payload = taskWirePayload(updated),
            )
        }
        store.putTaskWithOutbox(updated, operation)
        syncNowBestEffort()
        return AppResult.Success(updated)
    }

    suspend fun completeTask(taskId: String): AppResult<PlannerTask> {
        val existing = store.task(taskId)
            ?: return AppResult.Failure(AppError(code = "task_not_found", message = "Task not found locally."))
        return updateTask(existing.copy(status = TaskStatus.COMPLETED, completedAtEpochMs = clock.nowEpochMs()))
    }

    /** Un-completes a task (back to pending) — the undo side of the checkbox toggle. */
    suspend fun reopenTask(taskId: String): AppResult<PlannerTask> {
        val existing = store.task(taskId)
            ?: return AppResult.Failure(AppError(code = "task_not_found", message = "Task not found locally."))
        return updateTask(existing.copy(status = TaskStatus.PENDING, completedAtEpochMs = null))
    }

    suspend fun deleteTask(taskId: String): AppResult<Unit> {
        val existing = store.task(taskId)
            ?: return AppResult.Failure(AppError(code = "task_not_found", message = "Task not found locally."))
        val tombstone = existing.copy(deletedAtEpochMs = clock.nowEpochMs())
        val operation = if (existing.version == 0L) {
            // Never synced: cancel the pending create and drop locally —
            // the server never knew this task (SYNC_CONTRACT §7).
            store.pendingOutbox().filter { it.entityId == taskId }
                .forEach { store.updateOutbox(it.operationId) { op -> op.copy(state = OutboxState.CANCELLED) } }
            null
        } else {
            SyncOutboxOperation(
                operationId = idFactory(), deviceId = deviceIdProvider(), entityType = "task",
                entityId = taskId, operation = "delete", baseVersion = existing.version,
                payload = emptyMap(),
            )
        }
        store.putTaskWithOutbox(tombstone, operation)
        syncNowBestEffort()
        return AppResult.Success(Unit)
    }

    // ---- proposal lifecycle (server-owned; never create tasks locally) ----

    suspend fun approveProposal(proposal: PlanningProposal): AppResult<PlanningProposal> {
        val activeTransport = transport
            ?: return AppResult.Failure(remoteUnavailable("proposal approval"))
        val response = activeTransport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/planner/proposals/${proposal.id}/approve",
                headers = mapOf(
                    "Idempotency-Key" to "approve:${proposal.id}:${proposal.version}",
                    "If-Match" to "\"v${proposal.version}\"",
                ),
                bodyJson = PlannerJson.write(mapOf("expected_version" to proposal.version)),
            )
        )
        val body = when (response) {
            is AppResult.Failure -> return response
            is AppResult.Success -> response.value.bodyJson
        }
        val parsed = PlannerJson.readObject(body)
            ?: return AppResult.Failure(AppError(code = "malformed_response", message = "Malformed approval response."))
        // Backend contract (OPENAPI ProposalApproveResult): the approval
        // result nests the proposal and the created entities.
        @Suppress("UNCHECKED_CAST")
        val proposalMap = parsed["proposal"] as? Map<String, Any?>
            ?: return AppResult.Failure(AppError(code = "malformed_response", message = "Malformed approval response."))
        val approved = parseProposal(proposalMap) ?: return AppResult.Failure(
            AppError(code = "malformed_response", message = "Malformed approval response."))
        store.putProposal(approved)
        // Server is authoritative for created entities: apply its
        // Task+Reminder creations (they arrive via the approval result
        // and, redundantly, via the next pull — dedupe makes it safe).
        (parsed["tasks"] as? List<*>)?.forEach { raw ->
            val map = raw as? Map<*, *> ?: return@forEach
            @Suppress("UNCHECKED_CAST") val task = parseTask(map as Map<String, Any?>)
            if (task != null) store.putTaskWithOutbox(task, null)
        }
        (parsed["reminders"] as? List<*>)?.forEach { raw ->
            val map = raw as? Map<*, *> ?: return@forEach
            @Suppress("UNCHECKED_CAST") val reminder = parseReminder(map as Map<String, Any?>)
            if (reminder != null) store.putReminder(reminder)
        }
        return AppResult.Success(approved)
    }

    suspend fun rejectProposal(proposal: PlanningProposal, reason: String?): AppResult<PlanningProposal> {
        val activeTransport = transport
            ?: return AppResult.Failure(remoteUnavailable("proposal rejection"))
        val payload = mutableMapOf<String, Any?>("expected_version" to proposal.version)
        if (reason != null) payload["reason"] = reason
        val response = activeTransport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/planner/proposals/${proposal.id}/reject",
                headers = mapOf(
                    "Idempotency-Key" to "reject:${proposal.id}:${proposal.version}",
                    "If-Match" to "\"v${proposal.version}\"",
                ),
                bodyJson = PlannerJson.write(payload),
            )
        )
        val body = when (response) {
            is AppResult.Failure -> return response
            is AppResult.Success -> response.value.bodyJson
        }
        val parsed = PlannerJson.readObject(body)
        val rejected = parsed?.let { parseProposal(it) }
            ?: return AppResult.Failure(AppError(code = "malformed_response", message = "Malformed rejection response."))
        store.putProposal(rejected)
        return AppResult.Success(rejected)
    }

    suspend fun reviseProposal(proposal: PlanningProposal, items: List<ProposalItem>): AppResult<PlanningProposal> {
        val activeTransport = transport
            ?: return AppResult.Failure(remoteUnavailable("proposal revision"))
        val wireItems = items.map { item ->
            mapOf<String, Any?>(
                "id" to item.id,
                "item_type" to item.itemType.wire,
                "payload" to itemPayloadWire(item.payload),
                "schema_version" to item.schemaVersion,
                "position" to item.position,
            )
        }
        // Backend contract (OPENAPI ProposalRevise): POST .../revise with
        // a required Idempotency-Key and {expected_version, items}; the
        // response is the revised proposal (still no Task until approval).
        val response = activeTransport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/planner/proposals/${proposal.id}/revise",
                headers = mapOf(
                    "Idempotency-Key" to "revise:${proposal.id}:${proposal.version}",
                    "If-Match" to "\"v${proposal.version}\"",
                ),
                bodyJson = PlannerJson.write(
                    mapOf("expected_version" to proposal.version, "items" to wireItems)
                ),
            )
        )
        val body = when (response) {
            is AppResult.Failure -> return response
            is AppResult.Success -> response.value.bodyJson
        }
        val parsed = PlannerJson.readObject(body)
        val revised = parsed?.let { parseProposal(it) }
            ?: return AppResult.Failure(AppError(code = "malformed_response", message = "Malformed revision response."))
        store.putProposal(revised)
        return AppResult.Success(revised)
    }

    // ---- conflict resolution (explicit user choice only) ------------------

    suspend fun resolveConflict(conflictId: String, keepClient: Boolean): AppResult<Unit> {
        val conflict = store.conflicts().firstOrNull { it.id == conflictId }
            ?: return AppResult.Failure(AppError(code = "conflict_not_found", message = "Conflict not found."))
        val activeTransport = transport
            ?: return AppResult.Failure(remoteUnavailable("conflict resolution"))
        val resolution = if (keepClient) "keep_client" else "keep_server"
        val response = activeTransport.execute(
            ApiRequest(
                method = "POST",
                path = "/api/v1/sync/conflicts/$conflictId/resolve",
                headers = mapOf(
                    "Idempotency-Key" to "resolve:$conflictId:${conflict.serverVersion}:$resolution",
                    "If-Match" to "\"v${conflict.serverVersion}\"",
                ),
                bodyJson = PlannerJson.write(
                    mapOf(
                        "resolution" to resolution,
                        "expected_server_version" to conflict.serverVersion,
                    )
                ),
            )
        )
        val body = when (response) {
            is AppResult.Failure -> return response
            is AppResult.Success -> response.value.bodyJson
        }
        val parsed = PlannerJson.readObject(body)
            ?: return AppResult.Failure(
                AppError(code = "malformed_response", message = "Malformed conflict resolution response."),
            )
        @Suppress("UNCHECKED_CAST")
        val payload = parsed["payload"] as? Map<String, Any?>
            ?: return AppResult.Failure(
                AppError(code = "malformed_response", message = "Malformed conflict resolution response."),
            )
        when (conflict.entityType) {
            "task" -> {
                val task = parseTask(payload) ?: return AppResult.Failure(
                    AppError(code = "malformed_response", message = "Malformed conflict resolution response."),
                )
                store.putTaskWithOutbox(task, null)
            }
            "task_reminder" -> {
                val reminder = parseReminder(payload) ?: return AppResult.Failure(
                    AppError(code = "malformed_response", message = "Malformed conflict resolution response."),
                )
                store.putReminder(reminder)
            }
        }
        store.pendingOutbox().filter {
            it.entityId == conflict.entityId && it.state == OutboxState.BLOCKED_CONFLICT
        }.forEach { store.updateOutbox(it.operationId) { op -> op.copy(state = OutboxState.CANCELLED) } }
        store.clearConflict(conflictId)
        syncNowBestEffort()
        return AppResult.Success(Unit)
    }

    // ---- sync coordinator (push then pull; SYNC_CONTRACT §2/§5) -----------

    suspend fun syncNow(): AppResult<Unit> {
        if (transport == null) return AppResult.Failure(remoteUnavailable("synchronization"))
        pushPending()
        return pullAll()
    }

    private suspend fun syncNowBestEffort() {
        // Local write already succeeded; sync failure leaves ops pending
        // for the next trigger (connectivity/foreground/manual retry).
        pushPending()
        pullAll()
    }

    private suspend fun pushPending() {
        val activeTransport = transport ?: return
        // Only sync-push entity types are pushed here. Direct-server
        // operations (e.g. durable recurrence-create identity rows) stay
        // local until their own endpoint completes them.
        val pending = store.pendingOutbox().filter {
            it.state == OutboxState.PENDING && it.entityType in setOf("task", "task_reminder")
        }
        if (pending.isEmpty()) return
        val wireOps = pending.map { op ->
            mapOf<String, Any?>(
                "operation_id" to op.operationId,
                "entity_type" to op.entityType,
                "entity_id" to op.entityId,
                "operation" to op.operation,
                "base_version" to op.baseVersion,
                "payload" to op.payload,
                "payload_schema_version" to op.payloadSchemaVersion,
            )
        }
        val response = activeTransport.execute(
            ApiRequest(
                method = "POST", path = "/api/v1/sync/push",
                bodyJson = PlannerJson.write(
                    mapOf(
                        "device_id" to deviceIdProvider().value,
                        "operations" to wireOps,
                    )
                ),
            )
        )
        val body = when (response) {
            is AppResult.Failure -> {
                // Whole-batch transport failure: back off, keep ids stable.
                pending.forEach { op ->
                    store.updateOutbox(op.operationId) {
                        it.copy(state = OutboxState.RETRY_WAIT, attemptCount = it.attemptCount + 1)
                    }
                }
                return
            }
            is AppResult.Success -> response.value.bodyJson
        }
        val parsed = PlannerJson.readObject(body) ?: return
        @Suppress("UNCHECKED_CAST")
        val results = parsed["results"] as? List<Map<String, Any?>> ?: return
        val byId = pending.associateBy { it.operationId }
        for (result in results) {
            val opId = result["operation_id"] as? String ?: continue
            val op = byId[opId] ?: continue
            when (result["status"] as? String) {
                "applied" -> {
                    store.updateOutbox(opId) { it.copy(state = OutboxState.COMPLETED, attemptCount = it.attemptCount + 1) }
                    val newVersion = (result["entity_version"] as? Number)?.toLong()
                    if (newVersion != null && op.entityType == "task") {
                        store.task(op.entityId)?.let { current ->
                            store.putTaskWithOutbox(current.copy(version = newVersion), null)
                        }
                    }
                }
                "conflict" -> {
                    store.updateOutbox(opId) {
                        it.copy(state = OutboxState.BLOCKED_CONFLICT, attemptCount = it.attemptCount + 1)
                    }
                    @Suppress("UNCHECKED_CAST")
                    val fields = ((result["conflicting_fields"] as? List<*>) ?: emptyList<Any>())
                        .map { it.toString() }
                    @Suppress("UNCHECKED_CAST")
                    val server = result["server_payload"] as? Map<String, Any?>
                    val conflictId = result["conflict_id"] as? String ?: opId
                    val serverVersion = (result["server_version"] as? Number)?.toLong()
                        ?: (result["entity_version"] as? Number)?.toLong()
                        ?: -1L
                    store.putConflict(
                        PlannerConflict(
                            id = conflictId,
                            entityType = op.entityType,
                            entityId = op.entityId,
                            baseVersion = op.baseVersion,
                            serverVersion = serverVersion,
                            conflictingFields = fields,
                        ),
                        server,
                    )
                }
                "rejected" -> store.updateOutbox(opId) {
                    it.copy(state = OutboxState.PERMANENTLY_FAILED, attemptCount = it.attemptCount + 1)
                }
                "failed" -> store.updateOutbox(opId) {
                    it.copy(state = OutboxState.RETRY_WAIT, attemptCount = it.attemptCount + 1)
                }
                else -> Unit // duplicate/replayed: leave state; pull reconciles
            }
        }
    }

    private suspend fun pullAll(): AppResult<Unit> {
        val activeTransport = transport
            ?: return AppResult.Failure(remoteUnavailable("synchronization"))
        while (true) {
            val storedCursor = store.pullCursor().value
            val cursor = storedCursor.takeIf { it.isNotBlank() && it != "0" }
            val response = activeTransport.execute(
                ApiRequest(
                    method = "POST",
                    path = "/api/v1/sync/pull",
                    bodyJson = PlannerJson.write(mapOf("cursor" to cursor, "limit" to 200)),
                )
            )
            val body = when (response) {
                is AppResult.Failure -> return response
                is AppResult.Success -> response.value.bodyJson
            }
            val parsed = PlannerJson.readObject(body)
                ?: return AppResult.Failure(AppError(code = "malformed_response", message = "Malformed pull response."))
            @Suppress("UNCHECKED_CAST")
            val changes = parsed["changes"] as? List<Map<String, Any?>> ?: emptyList()
            for (change in changes) {
                applyChange(change)
            }
            // Cursor advances only after the whole page is applied.
            val next = parsed["next_cursor"] as? String
            if (next != null) store.advanceCursor(SyncCursor(next))
            val hasMore = parsed["has_more"] as? Boolean ?: false
            if (!hasMore) return AppResult.Success(Unit)
            if (next == null) {
                return AppResult.Failure(
                    AppError(code = "malformed_response", message = "Pull page missing next_cursor."),
                )
            }
        }
    }

    private suspend fun applyChange(change: Map<String, Any?>) {
        val entityType = change["entity_type"] as? String ?: return
        val entityId = change["entity_id"] as? String ?: return
        val version = (change["entity_version"] as? Number)?.toLong() ?: return
        val operation = change["operation"] as? String ?: "upsert"
        @Suppress("UNCHECKED_CAST")
        val payload = change["payload"] as? Map<String, Any?>
        store.applyPulledChange(entityType, entityId, version) {
            when (entityType) {
                "task" -> {
                    if (operation == "delete" || payload == null) {
                        store.task(entityId)?.let { store.putTaskWithOutbox(it.copy(deletedAtEpochMs = clock.nowEpochMs(), version = version), null) }
                    } else {
                        parseTask(payload)?.let { store.putTaskWithOutbox(it, null) }
                    }
                }
                "task_reminder" -> {
                    if (payload != null) parseReminder(payload)?.let { store.putReminder(it) }
                }
                else -> Unit // unknown entity types are skipped, cursor still advances
            }
        }
    }

    // ---- wire mapping ------------------------------------------------------

    private fun taskWirePayload(task: PlannerTask): Map<String, Any?> = mapOf(
        "id" to task.id,
        "title" to task.title,
        "description" to task.description,
        "status" to task.status.wire,
        "priority" to task.priority,
        "start_at" to PlannerWireTime.epochMsToWire(task.startAtEpochMs),
        "due_at" to PlannerWireTime.epochMsToWire(task.dueAtEpochMs),
        "timezone" to task.timezone,
        "all_day" to task.allDay,
        "completed_at" to PlannerWireTime.epochMsToWire(task.completedAtEpochMs),
    )

    private fun itemPayloadWire(payload: ProposalItemPayload): Map<String, Any?> {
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

    private fun parseTask(map: Map<String, Any?>): PlannerTask? {
        val id = map["id"] as? String ?: return null
        return PlannerTask(
            id = id,
            title = map["title"] as? String ?: "",
            description = map["description"] as? String,
            status = (map["status"] as? String)?.let { TaskStatus.fromWire(it) } ?: TaskStatus.PENDING,
            priority = (map["priority"] as? Number)?.toInt() ?: 3,
            startAtEpochMs = PlannerWireTime.wireToEpochMs(map["start_at"] as? String),
            dueAtEpochMs = PlannerWireTime.wireToEpochMs(map["due_at"] as? String),
            timezone = map["timezone"] as? String ?: "UTC",
            allDay = map["all_day"] as? Boolean ?: false,
            version = (map["version"] as? Number)?.toLong() ?: 0L,
            completedAtEpochMs = PlannerWireTime.wireToEpochMs(map["completed_at"] as? String),
            deletedAtEpochMs = PlannerWireTime.wireToEpochMs(map["deleted_at"] as? String),
        )
    }

    private fun parseReminder(map: Map<String, Any?>): PlannerReminder? {
        val id = map["id"] as? String ?: return null
        val taskId = map["task_id"] as? String ?: return null
        return PlannerReminder(
            id = id,
            taskId = taskId,
            remindAtEpochMs = PlannerWireTime.wireToEpochMs(map["remind_at"] as? String) ?: 0L,
            timezone = map["timezone"] as? String ?: "UTC",
            status = (map["status"] as? String)?.let { ReminderStatus.fromWire(it) } ?: ReminderStatus.SCHEDULED,
            deliveryChannel = (map["delivery_channel"] as? String)?.let { DeliveryChannel.fromWire(it) }
                ?: DeliveryChannel.ANDROID_LOCAL,
            reminderType = (map["reminder_type"] as? String)?.let { ReminderType.fromWire(it) } ?: ReminderType.CUSTOM,
            version = (map["version"] as? Number)?.toLong() ?: 0L,
        )
    }

    private fun parseProposal(map: Map<String, Any?>): PlanningProposal? {
        val id = map["id"] as? String ?: return null
        @Suppress("UNCHECKED_CAST")
        val rawItems = (map["items"] as? List<Map<String, Any?>>) ?: emptyList()
        val items = rawItems.mapNotNull { parseItem(it) }
        return PlanningProposal(
            id = id,
            status = (map["status"] as? String)?.let { ProposalStatus.fromWire(it) } ?: ProposalStatus.DRAFT,
            summary = map["summary"] as? String ?: "",
            version = (map["version"] as? Number)?.toLong() ?: 0L,
            items = items,
            expiresAtEpochMs = PlannerWireTime.wireToEpochMs(map["expires_at"] as? String),
        )
    }

    private fun parseItem(map: Map<String, Any?>): ProposalItem? {
        val id = map["id"] as? String ?: return null
        val type = (map["item_type"] as? String)?.let { ProposalItemType.fromWire(it) } ?: return null
        @Suppress("UNCHECKED_CAST")
        val p = (map["payload"] as? Map<String, Any?>) ?: emptyMap()
        return ProposalItem(
            id = id,
            itemType = type,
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
            schemaVersion = map["schema_version"] as? String ?: "1.0",
            position = (map["position"] as? Number)?.toInt() ?: 0,
            validationStatus = (map["validation_status"] as? String)?.let { ValidationStatus.fromWire(it) }
                ?: ValidationStatus.INVALID,
        )
    }

    // ---- recurrence (server-backed via transport) --------------------------

    suspend fun createRecurrence(
        taskId: String,
        data: Map<String, Any?>,
        idempotencyKey: String? = null,
    ): AppResult<RecurrenceRule> {
        val transport = transport
            ?: return AppResult.Failure(remoteUnavailable("create recurrence"))
        // Durable operation identity: a logical create (same task +
        // same payload fingerprint) reuses one persisted outbox row's
        // operation_id as its Idempotency-Key across retries and
        // process restarts. A separate payload (or a new create after
        // the previous one completed) allocates a new row/key. An
        // explicit caller key always wins (caller owns its lifecycle).
        // The backend (scope planner.recurrence.create:{task_id})
        // replays same-key/same-payload and conflicts on
        // same-key/changed-payload.
        val fingerprint = PlannerJson.write(data.toSortedMap())
        val key: String
        var persistedOpId: String? = null
        if (idempotencyKey != null) {
            key = idempotencyKey
        } else {
            recurrenceCreateMutex.withLock {
                val pending = store.pendingOutbox().firstOrNull { op ->
                    op.entityType == "task_recurrence_rule" &&
                        op.entityId == taskId &&
                        op.operation == "create_recurrence" &&
                        op.state == OutboxState.PENDING &&
                        op.payload["_fingerprint"] == fingerprint
                }
                if (pending != null) {
                    key = pending.operationId
                    persistedOpId = pending.operationId
                } else {
                    val opId = idFactory()
                    store.putOutboxOnly(
                        SyncOutboxOperation(
                            operationId = opId,
                            deviceId = deviceIdProvider(),
                            entityType = "task_recurrence_rule",
                            entityId = taskId,
                            operation = "create_recurrence",
                            baseVersion = null,
                            payload = data + mapOf("_fingerprint" to fingerprint),
                        )
                    )
                    key = opId
                    persistedOpId = opId
                }
            }
        }
        val request = ApiRequest(
            method = "POST",
            path = "/api/v1/planner/tasks/$taskId/recurrence",
            headers = mapOf("Idempotency-Key" to key),
            bodyJson = PlannerJson.write(data),
        )
        val response = transport.execute(request)
        // Finalize only on a confirmed 2xx; failures keep the pending
        // row so the retry reuses exactly this key.
        if (persistedOpId != null && response is AppResult.Success &&
            response.value.statusCode in 200..299
        ) {
            store.updateOutbox(persistedOpId) { it.copy(state = OutboxState.COMPLETED) }
        }
        return when (response) {
            is AppResult.Failure -> response
            is AppResult.Success -> {
                val parsed = PlannerJson.readObject(response.value.bodyJson)
                if (response.value.statusCode !in 200..299 || parsed == null) {
                    AppResult.Failure(
                        AppError(code = "invalid_response", message = "Malformed recurrence response.")
                    )
                } else {
                    parseRecurrenceRule(parsed)?.let { AppResult.Success(it) }
                        ?: AppResult.Failure(
                            AppError(code = "invalid_response", message = "Malformed recurrence payload.")
                        )
                }
            }
        }
    }

    suspend fun getRecurrence(taskId: String): AppResult<RecurrenceRule> {
        val transport = transport
            ?: return AppResult.Failure(remoteUnavailable("get recurrence"))
        val request = ApiRequest(
            method = "GET",
            path = "/api/v1/planner/tasks/$taskId/recurrence",
        )
        val response = transport.execute(request)
        return when (response) {
            is AppResult.Failure -> response
            is AppResult.Success -> {
                val parsed = PlannerJson.readObject(response.value.bodyJson)
                if (response.value.statusCode !in 200..299 || parsed == null) {
                    AppResult.Failure(
                        AppError(code = "invalid_response", message = "Malformed recurrence response.")
                    )
                } else {
                    parseRecurrenceRule(parsed)?.let { AppResult.Success(it) }
                        ?: AppResult.Failure(
                            AppError(code = "invalid_response", message = "Malformed recurrence payload.")
                        )
                }
            }
        }
    }

    suspend fun updateRecurrence(taskId: String, ruleVersion: Long, data: Map<String, Any?>): AppResult<RecurrenceRule> {
        val transport = transport
            ?: return AppResult.Failure(remoteUnavailable("update recurrence"))
        val request = ApiRequest(
            method = "PATCH",
            path = "/api/v1/planner/tasks/$taskId/recurrence",
            bodyJson = PlannerJson.write(data + mapOf("expected_version" to ruleVersion)),
        )
        val response = transport.execute(request)
        return when (response) {
            is AppResult.Failure -> response
            is AppResult.Success -> {
                val parsed = PlannerJson.readObject(response.value.bodyJson)
                if (response.value.statusCode !in 200..299 || parsed == null) {
                    AppResult.Failure(
                        AppError(code = "invalid_response", message = "Malformed recurrence response.")
                    )
                } else {
                    parseRecurrenceRule(parsed)?.let { AppResult.Success(it) }
                        ?: AppResult.Failure(
                            AppError(code = "invalid_response", message = "Malformed recurrence payload.")
                        )
                }
            }
        }
    }

    suspend fun deleteRecurrence(taskId: String, ruleVersion: Long): AppResult<Unit> {
        val transport = transport
            ?: return AppResult.Failure(remoteUnavailable("delete recurrence"))
        val request = ApiRequest(
            method = "DELETE",
            path = "/api/v1/planner/tasks/$taskId/recurrence?expected_version=$ruleVersion",
        )
        val response = transport.execute(request)
        return when (response) {
            is AppResult.Failure -> response
            is AppResult.Success -> {
                if (response.value.statusCode in 200..299) {
                    AppResult.Success(Unit)
                } else {
                    AppResult.Failure(
                        AppError(code = "invalid_response", message = "Malformed delete response.")
                    )
                }
            }
        }
    }

    suspend fun getOccurrences(taskId: String, fromEpochMs: Long, toEpochMs: Long): AppResult<Map<String, Any?>> {
        val transport = transport
            ?: return AppResult.Failure(remoteUnavailable("get occurrences"))
        val fromWire = PlannerWireTime.epochMsToWire(fromEpochMs)
        val toWire = PlannerWireTime.epochMsToWire(toEpochMs)
        if (fromWire == null || toWire == null) {
            return AppResult.Failure(
                AppError(code = "invalid_request", message = "Invalid occurrence window.")
            )
        }
        val path = "/api/v1/planner/tasks/$taskId/recurrence/occurrences?from=$fromWire&to=$toWire"
        val request = ApiRequest(method = "GET", path = path)
        val response = transport.execute(request)
        return when (response) {
            is AppResult.Failure -> response
            is AppResult.Success -> {
                val parsed = PlannerJson.readObject(response.value.bodyJson)
                if (response.value.statusCode !in 200..299 || parsed == null) {
                    AppResult.Failure(
                        AppError(code = "invalid_response", message = "Malformed occurrences response.")
                    )
                } else {
                    AppResult.Success(parsed)
                }
            }
        }
    }

    private fun parseRecurrenceRule(map: Map<String, Any?>): RecurrenceRule? {
        val id = map["id"] as? String ?: return null
        val taskId = map["task_id"] as? String ?: return null
        val rrule = map["rrule"] as? String ?: return null
        val timezone = map["timezone"] as? String ?: return null
        val startsAt = PlannerWireTime.wireToEpochMs(map["starts_at"] as? String)
            ?: return null
        val endsAt = PlannerWireTime.wireToEpochMs(map["ends_at"] as? String)
        val version = (map["version"] as? Number)?.toLong() ?: 1L
        @Suppress("UNCHECKED_CAST")
        val exceptionsRaw = (map["exceptions"] as? List<Map<String, Any?>>) ?: emptyList()
        val exceptions = exceptionsRaw.mapNotNull { e ->
            val occurrenceId = e["occurrence_id"] as? String ?: return@mapNotNull null
            val startsAt = PlannerWireTime.wireToEpochMs(e["starts_at"] as? String) ?: return@mapNotNull null
            val action = e["action"] as? String ?: "cancel"
            val newStartAt = e["new_start_at"]?.let { PlannerWireTime.wireToEpochMs(it as? String) }
            val newDueAt = e["new_due_at"]?.let { PlannerWireTime.wireToEpochMs(it as? String) }
            RecurrenceException(
                occurrenceId = occurrenceId,
                startsAtEpochMs = startsAt,
                action = action,
                newStartAtEpochMs = newStartAt,
                newDueAtEpochMs = newDueAt,
            )
        }
        return RecurrenceRule(
            id = id,
            taskId = taskId,
            rrule = rrule,
            timezone = timezone,
            startsAtEpochMs = startsAt,
            endsAtEpochMs = endsAt,
            exceptions = exceptions,
            version = version,
        )
    }
}
