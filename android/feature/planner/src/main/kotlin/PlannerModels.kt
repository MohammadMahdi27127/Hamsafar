package app.hamsafar.android.feature.planner

import app.hamsafar.android.core.model.DeviceId

/**
 * Planner domain models (Phase 5, canonical enums — STATE_MACHINES/C-01).
 * Mirrors the backend wire shapes token-for-token: Task/Reminder
 * statuses, Proposal statuses and item validation statuses are the
 * exact contract strings. Timestamps are epoch-ms internally; wire
 * conversion to/from RFC 3339 UTC happens in PlannerJson. The IANA
 * [timezone] field is carried alongside every instant — never
 * collapsed into a device-local default.
 */

enum class TaskStatus(val wire: String) {
    PENDING("pending"), IN_PROGRESS("in_progress"), COMPLETED("completed"),
    CANCELLED("cancelled"), ARCHIVED("archived");

    companion object {
        fun fromWire(wire: String): TaskStatus? = entries.firstOrNull { it.wire == wire }
    }
}

enum class ReminderStatus(val wire: String) {
    SCHEDULED("scheduled"), DELIVERED("delivered"), DISMISSED("dismissed"),
    CANCELLED("cancelled"), FAILED("failed");

    companion object {
        fun fromWire(wire: String): ReminderStatus? = entries.firstOrNull { it.wire == wire }
    }
}

enum class ProposalStatus(val wire: String) {
    DRAFT("draft"), PENDING_APPROVAL("pending_approval"), APPROVED("approved"),
    REJECTED("rejected"), EXPIRED("expired"), CANCELLED("cancelled");

    companion object {
        fun fromWire(wire: String): ProposalStatus? = entries.firstOrNull { it.wire == wire }
    }
}

enum class ProposalItemType(val wire: String) {
    TASK("task"), REMINDER("reminder");

    companion object {
        fun fromWire(wire: String): ProposalItemType? = entries.firstOrNull { it.wire == wire }
    }
}

enum class ValidationStatus(val wire: String) {
    VALID("valid"), INVALID("invalid"), NEEDS_CLARIFICATION("needs_clarification");

    companion object {
        fun fromWire(wire: String): ValidationStatus? = entries.firstOrNull { it.wire == wire }
    }
}

enum class DeliveryChannel(val wire: String) {
    ANDROID_LOCAL("android_local"), PUSH("push"), IN_APP("in_app");

    companion object {
        fun fromWire(wire: String): DeliveryChannel? = entries.firstOrNull { it.wire == wire }
    }
}

enum class ReminderType(val wire: String) {
    BEFORE_DUE("before_due"), AT_START("at_start"), CUSTOM("custom");

    companion object {
        fun fromWire(wire: String): ReminderType? = entries.firstOrNull { it.wire == wire }
    }
}

/** Local planner task. [version] is the server revision (0 = never synced). */
data class PlannerTask(
    val id: String,
    val title: String,
    val description: String? = null,
    val status: TaskStatus = TaskStatus.PENDING,
    val priority: Int = 3,
    val startAtEpochMs: Long? = null,
    val dueAtEpochMs: Long? = null,
    val timezone: String,
    val allDay: Boolean = false,
    val version: Long = 0L,
    val completedAtEpochMs: Long? = null,
    val deletedAtEpochMs: Long? = null,
) {
    val isDeleted: Boolean get() = deletedAtEpochMs != null
}

data class PlannerReminder(
    val id: String,
    val taskId: String,
    val remindAtEpochMs: Long,
    val timezone: String,
    val status: ReminderStatus = ReminderStatus.SCHEDULED,
    val deliveryChannel: DeliveryChannel = DeliveryChannel.ANDROID_LOCAL,
    val reminderType: ReminderType = ReminderType.CUSTOM,
    val version: Long = 0L,
)

/**
 * Proposal item payload v1 (mirrors the backend payloads contract):
 * task items carry TaskCreate-shaped fields; reminder items carry a
 * [taskItemPosition] reference plus ReminderCreate-shaped fields.
 */
data class ProposalItemPayload(
    // task fields
    val title: String? = null,
    val description: String? = null,
    val priority: Int? = null,
    val startAtEpochMs: Long? = null,
    val dueAtEpochMs: Long? = null,
    val allDay: Boolean? = null,
    // reminder fields
    val taskItemPosition: Int? = null,
    val remindAtEpochMs: Long? = null,
    val deliveryChannel: String? = null,
    val reminderType: String? = null,
    // shared
    val timezone: String? = null,
)

data class ProposalItem(
    val id: String,
    val itemType: ProposalItemType,
    val payload: ProposalItemPayload,
    val schemaVersion: String,
    val position: Int,
    val validationStatus: ValidationStatus,
)

data class PlanningProposal(
    val id: String,
    val status: ProposalStatus,
    val summary: String,
    val version: Long,
    val items: List<ProposalItem>,
    val expiresAtEpochMs: Long? = null,
)

/** A server-reported sync conflict awaiting a user decision (never auto-overwritten). */
data class RecurrenceException(
    val occurrenceId: String,
    val startsAtEpochMs: Long,
    val action: String,
    val newStartAtEpochMs: Long? = null,
    val newDueAtEpochMs: Long? = null,
)

data class RecurrenceRule(
    val id: String,
    val taskId: String,
    val rrule: String,
    val timezone: String,
    val startsAtEpochMs: Long,
    val endsAtEpochMs: Long? = null,
    val exceptions: List<RecurrenceException> = emptyList(),
    val version: Long = 1L,
)

data class RecurrenceOccurrence(
    val occurrenceId: String,
    val taskId: String,
    val startsAtEpochMs: Long,
    val endsAtEpochMs: Long,
    val timezone: String,
    val status: String,
    val allDay: Boolean = false,
)

data class PlannerConflict(
    val id: String,
    val entityType: String,
    val entityId: String,
    val baseVersion: Long?,
    val serverVersion: Long,
    val conflictingFields: List<String>,
)

/** Android outbox operation states (D.7.2) — mirrors STATE_MACHINES §6. */
enum class OutboxState(val wire: String) {
    PENDING("pending"), IN_FLIGHT("in_flight"), RETRY_WAIT("retry_wait"),
    BLOCKED_AUTH("blocked_auth"), BLOCKED_CONFLICT("blocked_conflict"),
    COMPLETED("completed"), PERMANENTLY_FAILED("permanently_failed"), CANCELLED("cancelled");
}

/**
 * One outbox operation. [operationId] is fixed at creation and NEVER
 * regenerated on retry (SYNC_CONTRACT §2). [baseVersion] is the server
 * version the client edited; null only for create of a new UUID.
 */
data class SyncOutboxOperation(
    val operationId: String,
    val deviceId: DeviceId,
    val entityType: String,
    val entityId: String,
    val operation: String, // create | update | delete
    val baseVersion: Long?,
    val payload: Map<String, Any?>,
    val payloadSchemaVersion: String = "1.0",
    val state: OutboxState = OutboxState.PENDING,
    val attemptCount: Int = 0,
)
