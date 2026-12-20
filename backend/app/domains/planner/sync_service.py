"""Sync service (Phase 5, SYNC_CONTRACT C-06).

- Push: per-operation transactions (batch is NOT all-or-nothing);
  replay of a recorded operation_id returns its recorded outcome;
  same operation_id with a different payload -> rejected
  IDEMPOTENCY_KEY_REUSED. No Last-Write-Wins: stale base_version
  goes through disjoint-field auto-merge or the conflict path.
- Pull: opaque cursor encoding the last committed change_seq;
  expired/invalid -> 409 CURSOR_EXPIRED. Retention window is TBD
  (C-12) — no seq is ever pruned in this phase, so expiry only
  triggers on malformed/foreign cursors.
- Conflicts: resolution is a new versioned mutation, never a
  history edit. Resolving a non-open conflict -> 409.

Planner MVP entity types: task, task_reminder (proposals are
server-created and reach devices via pull only).
"""
from __future__ import annotations

import base64
import uuid
from collections.abc import Callable
from contextlib import AbstractAsyncContextManager
from datetime import datetime, timezone

from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import (
    ConflictAppError,
    ForbiddenError,
    NotFoundAppError,
    PreconditionFailedError,
    ValidationAppError,
)
from app.db.models.agent import Device
from app.db.models.planner import SyncChange, SyncConflict, SyncOperation, Task, TaskReminder
from app.domains.planner import repository as repo
from app.domains.planner.payloads import DELIVERY_CHANNELS, REMINDER_TYPES, _parse_ts
from app.domains.planner.service import REMINDER_TRANSITIONS, TASK_TRANSITIONS, reminder_wire, task_wire
from app.domains.planner.timeutil import require_timezone

SessionFactory = Callable[[], AbstractAsyncContextManager[AsyncSession]]
_CURSOR_PREFIX = "hamsafar-sync-v1:"
ENTITY_TYPES = ("task", "task_reminder")
TASK_FIELDS = ("title", "description", "status", "priority", "start_at", "due_at", "timezone", "all_day")
REMINDER_FIELDS = ("remind_at", "timezone", "status", "delivery_channel", "reminder_type")
_SNAPSHOT_EXCLUDE = {"id", "version", "created_at", "updated_at", "source_type", "source_reference", "completed_at"}


def _uid(value) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))


def _now() -> datetime:
    return datetime.now(timezone.utc)


def encode_cursor(seq: int) -> str:
    return base64.urlsafe_b64encode(f"{_CURSOR_PREFIX}{int(seq)}".encode()).decode()


def decode_cursor(cursor: str) -> int:
    try:
        text = base64.urlsafe_b64decode(str(cursor).encode()).decode()
        if not text.startswith(_CURSOR_PREFIX):
            raise ValueError("foreign cursor")
        seq = int(text[len(_CURSOR_PREFIX):])
        if seq < 0:
            raise ValueError("negative cursor")
        return seq
    except Exception:
        raise ConflictAppError("Sync cursor is expired or invalid; re-bootstrap.",
                               code="CURSOR_EXPIRED")


class SyncService:
    def __init__(self, session_factory: SessionFactory):
        self._factory = session_factory

    # -- bootstrap / pull ---------------------------------------------------

    async def bootstrap(self, user_id, *, last_cursor: str | None = None,
                        device_id=None) -> dict:
        async with self._factory() as session:
            if device_id is not None:
                try:
                    device_uuid = _uid(device_id)
                except Exception:
                    raise ValidationAppError(
                        "device_id must be a UUID.",
                        details=[{"field": "device_id", "type": "invalid"}])
                device = (await session.execute(select(Device).where(
                    Device.id == device_uuid, Device.user_id == _uid(user_id)))).scalar_one_or_none()
                if device is None:
                    raise ForbiddenError("Device does not belong to the authenticated user.")
            head = await self._head_seq(session, user_id)
            snapshot_required = False
            cursor_seq = head
            if last_cursor is not None:
                try:
                    seq = decode_cursor(last_cursor)
                    if seq > head:
                        snapshot_required = True
                    else:
                        cursor_seq = seq
                except ConflictAppError:
                    snapshot_required = True
            return {"cursor": encode_cursor(cursor_seq), "snapshot_required": snapshot_required}

    async def pull(self, user_id, *, cursor: str | None = None, limit: int = 30) -> dict:
        limit = max(1, min(int(limit or 30), 100))
        seq = decode_cursor(cursor) if cursor else 0
        async with self._factory() as session:
            head = await self._head_seq(session, user_id)
            if seq > head:
                raise ConflictAppError("Sync cursor is ahead of the server stream; re-bootstrap.",
                                       code="CURSOR_EXPIRED")
            rows = list((await session.execute(
                select(SyncChange).where(
                    SyncChange.user_id == _uid(user_id), SyncChange.change_seq > seq)
                .order_by(SyncChange.change_seq).limit(limit + 1))).scalars().all())
            page = rows[:limit]
            next_seq = int(page[-1].change_seq) if page else seq
            return {
                "changes": [{
                    "change_seq": int(c.change_seq), "entity_type": c.entity_type,
                    "entity_id": str(c.entity_id), "entity_version": int(c.entity_version),
                    "operation": c.operation, "payload": c.payload,
                } for c in page],
                "next_cursor": encode_cursor(next_seq),
                "has_more": len(rows) > limit,
            }

    async def _head_seq(self, session: AsyncSession, user_id) -> int:
        from sqlalchemy import func
        result = await session.execute(select(func.max(SyncChange.change_seq)).where(
            SyncChange.user_id == _uid(user_id)))
        return int(result.scalar_one_or_none() or 0)

    # -- push -----------------------------------------------------------------

    async def push(self, user_id, *, device_id, operations: list[dict]) -> dict:
        async with self._factory() as session:
            device = (await session.execute(select(Device).where(
                Device.id == _uid(device_id), Device.user_id == _uid(user_id)))).scalar_one_or_none()
        device_ok = device is not None
        results = []
        for op in operations if isinstance(operations, list) else []:
            if not isinstance(op, dict):
                results.append({
                    "operation_id": None, "status": "rejected", "entity_version": None,
                    "conflict_id": None, "error_code": "VALIDATION_ERROR",
                })
                continue
            if not device_ok:
                results.append(self._result(op, "rejected", error_code="FORBIDDEN"))
                continue
            results.append(await self._push_one(user_id, device_id, op))
        return {"results": results}

    @staticmethod
    def _result(op: dict, status: str, *, entity_version=None, conflict_id=None,
                error_code=None, extra: dict | None = None) -> dict:
        result = {
            "operation_id": op.get("operation_id"), "status": status,
            "entity_version": entity_version,
            "conflict_id": str(conflict_id) if conflict_id else None,
            "error_code": error_code,
        }
        if extra:
            result.update(extra)
        return result

    @staticmethod
    def _conflict_extra(conflict: SyncConflict | None) -> dict | None:
        if conflict is None:
            return None
        return {
            "conflicting_fields": list(conflict.conflicting_fields or []),
            "server_version": int(conflict.server_version),
            "server_payload": conflict.server_snapshot,
        }

    async def _push_one(self, user_id, device_id, op: dict) -> dict:
        try:
            operation_id = _uid(op.get("operation_id"))
            entity_id = _uid(op.get("entity_id"))
        except Exception:
            return self._result(op, "rejected", error_code="VALIDATION_ERROR")
        async with self._factory() as session:
            existing = (await session.execute(select(SyncOperation).where(
                SyncOperation.user_id == _uid(user_id), SyncOperation.device_id == _uid(device_id),
                SyncOperation.operation_id == operation_id))).scalar_one_or_none()
            if existing is not None:
                if existing.payload != (op.get("payload") or {}) or \
                        existing.payload_schema_version != (op.get("payload_schema_version") or "1.0"):
                    return self._result(op, "rejected", error_code="IDEMPOTENCY_KEY_REUSED")
                return await self._recorded_outcome(session, user_id, existing, op)
            record = SyncOperation(
                id=uuid.uuid4(), user_id=_uid(user_id), device_id=_uid(device_id),
                operation_id=operation_id, entity_type=op.get("entity_type") or "",
                entity_id=entity_id, operation=op.get("operation") or "",
                base_version=op.get("base_version"),
                payload=op.get("payload") or {},
                payload_schema_version=op.get("payload_schema_version") or "1.0",
                status="received")
            session.add(record)
            try:
                await session.flush()
                outcome = await self._apply(session, user_id, device_id, op, record)
                record.status = outcome["status"]
                record.processed_at = _now()
                await session.commit()
                return outcome["result"]
            except IntegrityError:
                # Another concurrent request recorded the same operation_id.
                # Roll back our partial work and return the winner's outcome.
                await session.rollback()
                async with self._factory() as replay:
                    winner = (await replay.execute(select(SyncOperation).where(
                        SyncOperation.user_id == _uid(user_id),
                        SyncOperation.device_id == _uid(device_id),
                        SyncOperation.operation_id == operation_id))).scalar_one_or_none()
                    if winner is None:
                        raise
                    if winner.payload != (op.get("payload") or {}) or \
                            winner.payload_schema_version != (op.get("payload_schema_version") or "1.0"):
                        return self._result(op, "rejected", error_code="IDEMPOTENCY_KEY_REUSED")
                    return await self._recorded_outcome(replay, user_id, winner, op)

    async def _recorded_outcome(self, session, user_id, record: SyncOperation, op: dict) -> dict:
        entity_version = None
        conflict = None
        model = Task if record.entity_type == "task" else TaskReminder if record.entity_type == "task_reminder" else None
        if model is not None:
            row = (await session.execute(select(model).where(
                model.id == record.entity_id, model.user_id == _uid(user_id)))).scalar_one_or_none()
            if row is not None:
                entity_version = int(row.version)
        if record.status == "conflict":
            conflict = (await session.execute(select(SyncConflict).where(
                SyncConflict.user_id == _uid(user_id), SyncConflict.entity_type == record.entity_type,
                SyncConflict.entity_id == record.entity_id, SyncConflict.status == "open")
                .order_by(SyncConflict.created_at.desc()).limit(1))).scalars().first()
            if conflict is not None:
                entity_version = int(conflict.server_version)
        status = record.status if record.status in ("applied", "conflict", "rejected") else "rejected"
        return self._result(op, status, entity_version=entity_version,
                            conflict_id=conflict.id if conflict else None,
                            error_code=None if status != "rejected" else "RECORDED_REJECTED",
                            extra=self._conflict_extra(conflict) if status == "conflict" else None)

    async def _apply(self, session, user_id, device_id, op: dict, record: SyncOperation) -> dict:
        entity_type = op.get("entity_type")
        operation = op.get("operation")
        payload = op.get("payload") or {}
        if entity_type not in ENTITY_TYPES or operation not in ("create", "update", "delete") \
                or not isinstance(payload, dict) \
                or (op.get("payload_schema_version") or "1.0") != "1.0":
            return {"status": "rejected", "result": self._result(op, "rejected", error_code="VALIDATION_ERROR")}
        entity_id = _uid(op["entity_id"])
        model = Task if entity_type == "task" else TaskReminder
        row = (await session.execute(select(model).where(model.id == entity_id))).scalar_one_or_none()
        if row is not None and row.user_id != _uid(user_id):
            return {"status": "rejected", "result": self._result(op, "rejected", error_code="FORBIDDEN")}
        if operation == "create":
            if row is not None:
                return {"status": "rejected",
                        "result": self._result(op, "rejected", error_code="ENTITY_EXISTS")}
            return await self._create(session, user_id, op, entity_type, entity_id, payload)
        if row is None or (entity_type == "task" and row.deleted_at is not None):
            return {"status": "rejected", "result": self._result(op, "rejected", error_code="NOT_FOUND")}
        base_version = op.get("base_version")
        if base_version is not None and (not isinstance(base_version, int) or isinstance(base_version, bool)):
            return {"status": "rejected", "result": self._result(op, "rejected", error_code="VALIDATION_ERROR")}
        if operation == "delete":
            if base_version is None:
                return {"status": "rejected",
                        "result": self._result(op, "rejected", error_code="BASE_VERSION_REQUIRED")}
            return await self._delete(session, user_id, device_id, op, entity_type, row, base_version)
        return await self._update(session, user_id, device_id, op, entity_type, row, base_version, payload)

    async def _create(self, session, user_id, op, entity_type, entity_id, payload) -> dict:
        try:
            if entity_type == "task":
                description = payload.get("description")
                if description is not None and not isinstance(description, str):
                    raise ValidationAppError("description must be a string or null.")
                all_day = payload.get("all_day", False)
                if not isinstance(all_day, bool):
                    raise ValidationAppError("all_day must be a boolean.")
                row = Task(
                    id=entity_id, user_id=_uid(user_id), title=self._req_str(payload, "title"),
                    description=description, status="pending",
                    priority=self._priority(payload.get("priority", 3)),
                    start_at=_parse_ts(payload["start_at"]) if payload.get("start_at") else None,
                    due_at=_parse_ts(payload["due_at"]) if payload.get("due_at") else None,
                    timezone=require_timezone(payload.get("timezone")),
                    all_day=all_day, source_type="user", version=1)
                if row.start_at and row.due_at and row.due_at < row.start_at:
                    raise ValidationAppError("due_at must be >= start_at.")
                session.add(row)
                await session.flush()
                wire = task_wire(row)
            else:
                task = await repo.get_task(session, user_id, payload.get("task_id"))
                if task is None:
                    raise ValidationAppError("task_id does not reference an owned task.")
                if task.status in ("cancelled", "archived"):
                    raise ValidationAppError("Cannot add a reminder to a cancelled/archived task.")
                channel = payload.get("delivery_channel", "android_local")
                if channel not in DELIVERY_CHANNELS:
                    raise ValidationAppError("Invalid delivery_channel.")
                rtype = payload.get("reminder_type", "custom")
                if rtype not in REMINDER_TYPES:
                    raise ValidationAppError("Invalid reminder_type.")
                row = TaskReminder(
                    id=entity_id, user_id=_uid(user_id), task_id=task.id,
                    remind_at=_parse_ts(payload["remind_at"]),
                    timezone=require_timezone(payload.get("timezone")), status="scheduled",
                    delivery_channel=channel, reminder_type=rtype, created_by="user", version=1)
                session.add(row)
                await session.flush()
                wire = reminder_wire(row)
        except (ValidationAppError, KeyError, TypeError, ValueError):
            return {"status": "rejected", "result": self._result(op, "rejected", error_code="VALIDATION_ERROR")}
        await repo.append_change(session, user_id=user_id, entity_type=entity_type, entity_id=entity_id,
                                 entity_version=1, operation="upsert", payload=wire)
        return {"status": "applied", "result": self._result(op, "applied", entity_version=1)}

    async def _update(self, session, user_id, device_id, op, entity_type, row, base_version, payload) -> dict:
        if base_version is None:
            return {"status": "rejected",
                    "result": self._result(op, "rejected", error_code="BASE_VERSION_REQUIRED")}
        allowed = TASK_FIELDS if entity_type == "task" else REMINDER_FIELDS
        incoming = {k: payload[k] for k in allowed if k in payload}
        current_version = int(row.version)
        if int(base_version) != current_version:
            changed_since = await self._fields_changed_since(session, user_id, entity_type, row.id, int(base_version))
            wire_now = task_wire(row) if entity_type == "task" else reminder_wire(row)
            conflicting = sorted(k for k in incoming
                                 if k in changed_since and str(incoming[k]) != str(wire_now.get(k)))
            if conflicting:
                conflict = SyncConflict(
                    id=uuid.uuid4(), user_id=_uid(user_id), device_id=_uid(device_id),
                    entity_type=entity_type, entity_id=row.id, base_version=int(base_version),
                    server_version=current_version, client_version=int(base_version),
                    conflicting_fields=conflicting, server_snapshot=wire_now,
                    client_snapshot=dict(payload), status="open")
                session.add(conflict)
                await session.flush()
                return {"status": "conflict",
                        "result": self._result(
                            op, "conflict", entity_version=current_version,
                            conflict_id=conflict.id,
                            extra=self._conflict_extra(conflict))}
            # disjoint auto-merge: fall through and apply incoming fields.
        return await self._apply_fields(session, user_id, op, entity_type, row, incoming)

    async def _fields_changed_since(self, session, user_id, entity_type, entity_id, base_version) -> set[str]:
        """Fields whose server value changed between the snapshot at
        ``base_version`` and now, diffed across the change-log payloads
        (percent-free: only snapshot-carrying upserts participate)."""
        rows = list((await session.execute(
            select(SyncChange).where(
                SyncChange.user_id == _uid(user_id), SyncChange.entity_type == entity_type,
                SyncChange.entity_id == _uid(entity_id),
                SyncChange.entity_version >= base_version, SyncChange.operation == "upsert")
            .order_by(SyncChange.change_seq))).scalars().all())
        base_payload = next((c.payload for c in rows if int(c.entity_version) == base_version), None)
        if base_payload is None:
            # No snapshot at the client's base: be conservative — treat
            # every field present in the latest snapshot as changed, so
            # any genuinely divergent stale edit conflicts.
            if not rows:
                return set()
            return {k for k in (rows[-1].payload or {}) if k not in _SNAPSHOT_EXCLUDE}
        changed: set[str] = set()
        previous = base_payload
        for change in rows:
            if int(change.entity_version) <= base_version:
                continue
            payload = change.payload or {}
            for key, value in payload.items():
                if key in _SNAPSHOT_EXCLUDE:
                    continue
                if previous.get(key) != value:
                    changed.add(key)
            previous = payload
        return changed

    async def _apply_fields(self, session, user_id, op, entity_type, row, incoming) -> dict:
        try:
            fields = self._coerce_fields(entity_type, row, incoming)
        except (ValidationAppError, ValueError):
            return {"status": "rejected", "result": self._result(op, "rejected", error_code="VALIDATION_ERROR")}
        for key, value in fields.items():
            setattr(row, key, value)
        row.version = int(row.version) + 1
        if entity_type == "task" and fields.get("status") == "completed" and row.completed_at is None:
            row.completed_at = _now()
        await session.flush()
        wire = task_wire(row) if entity_type == "task" else reminder_wire(row)
        await repo.append_change(session, user_id=user_id, entity_type=entity_type, entity_id=row.id,
                                 entity_version=row.version, operation="upsert", payload=wire)
        return {"status": "applied",
                "result": self._result(op, "applied", entity_version=int(row.version))}

    def _coerce_fields(self, entity_type, row, incoming: dict) -> dict:
        fields: dict = {}
        if entity_type == "task":
            transitions = TASK_TRANSITIONS
        else:
            transitions = REMINDER_TRANSITIONS
        if "status" in incoming:
            target = incoming["status"]
            if target not in transitions:
                raise ValidationAppError("Unknown status.")
            if target != row.status and target not in transitions.get(row.status, set()):
                raise ValidationAppError("Illegal transition.")
            fields["status"] = target
        if entity_type == "task":
            if "title" in incoming:
                fields["title"] = self._req_str(incoming, "title")
            if "priority" in incoming:
                fields["priority"] = self._priority(incoming["priority"])
            if "timezone" in incoming:
                fields["timezone"] = require_timezone(incoming["timezone"])
            if "description" in incoming:
                if incoming["description"] is not None and not isinstance(incoming["description"], str):
                    raise ValidationAppError("description must be a string or null.")
                fields["description"] = incoming["description"]
            if "all_day" in incoming:
                if not isinstance(incoming["all_day"], bool):
                    raise ValidationAppError("all_day must be a boolean.")
                fields["all_day"] = incoming["all_day"]
            if "start_at" in incoming:
                fields["start_at"] = _parse_ts(incoming["start_at"]) if incoming["start_at"] else None
            if "due_at" in incoming:
                fields["due_at"] = _parse_ts(incoming["due_at"]) if incoming["due_at"] else None
            start = fields.get("start_at", row.start_at)
            due = fields.get("due_at", row.due_at)
            if start is not None and due is not None and due < start:
                raise ValidationAppError("due_at must be >= start_at.")
        else:
            if "remind_at" in incoming:
                fields["remind_at"] = _parse_ts(incoming["remind_at"])
            if "timezone" in incoming:
                fields["timezone"] = require_timezone(incoming["timezone"])
            if "delivery_channel" in incoming:
                if incoming["delivery_channel"] not in DELIVERY_CHANNELS:
                    raise ValidationAppError("Invalid delivery_channel.")
                fields["delivery_channel"] = incoming["delivery_channel"]
            if "reminder_type" in incoming:
                if incoming["reminder_type"] not in REMINDER_TYPES:
                    raise ValidationAppError("Invalid reminder_type.")
                fields["reminder_type"] = incoming["reminder_type"]
        return fields

    async def _delete(self, session, user_id, device_id, op, entity_type, row, base_version) -> dict:
        if base_version is not None and int(base_version) != int(row.version):
            changed = await self._fields_changed_since(session, user_id, entity_type, row.id, int(base_version))
            if changed:
                wire_now = task_wire(row) if entity_type == "task" else reminder_wire(row)
                conflict = SyncConflict(
                    id=uuid.uuid4(), user_id=_uid(user_id), device_id=_uid(device_id),
                    entity_type=entity_type, entity_id=row.id, base_version=int(base_version),
                    server_version=int(row.version), client_version=int(base_version),
                    conflicting_fields=sorted(changed), server_snapshot=wire_now,
                    client_snapshot={}, status="open")
                session.add(conflict)
                await session.flush()
                return {"status": "conflict",
                        "result": self._result(
                            op, "conflict", entity_version=int(row.version),
                            conflict_id=conflict.id,
                            extra=self._conflict_extra(conflict))}
        row.version = int(row.version) + 1
        if entity_type == "task":
            row.deleted_at = _now()
            await session.flush()
            reminders = list((await session.execute(select(TaskReminder).where(
                TaskReminder.user_id == _uid(user_id), TaskReminder.task_id == row.id,
                TaskReminder.status == "scheduled"))).scalars().all())
            for reminder in reminders:
                reminder.status = "cancelled"
                reminder.version = int(reminder.version) + 1
                await session.flush()
                await repo.append_change(
                    session, user_id=user_id, entity_type="task_reminder",
                    entity_id=reminder.id, entity_version=reminder.version,
                    operation="upsert", payload=reminder_wire(reminder))
            await repo.append_change(session, user_id=user_id, entity_type=entity_type,
                                     entity_id=row.id, entity_version=row.version,
                                     operation="delete", payload=None)
        else:
            row.status = "cancelled"
            await session.flush()
            await repo.append_change(session, user_id=user_id, entity_type=entity_type,
                                     entity_id=row.id, entity_version=row.version,
                                     operation="delete", payload=None)
        return {"status": "applied",
                "result": self._result(op, "applied", entity_version=int(row.version))}

    # -- conflict resolution ----------------------------------------------------

    async def run_idempotent(self, user_id, *, scope: str, key: str | None,
                             request_obj: dict, producer):
        """Use the shared idempotency store for conflict resolution."""
        from app.domains.planner.service import PlannerService
        return await PlannerService(self._factory).run_idempotent(
            user_id, scope=scope, key=key, request_obj=request_obj, producer=producer)

    async def resolve_conflict(self, user_id, conflict_id, *, resolution: str,
                               merged_payload: dict | None, expected_server_version: int) -> dict:
        if not isinstance(expected_server_version, int) or isinstance(expected_server_version, bool) \
                or expected_server_version < 1:
            raise ValidationAppError(
                "expected_server_version is required and must be a positive integer.",
                details=[{"field": "expected_server_version", "type": "invalid"}])
        if resolution not in ("keep_server", "keep_client", "manual_merge"):
            raise ValidationAppError("Invalid resolution.")
        if resolution == "manual_merge" and not isinstance(merged_payload, dict):
            raise ValidationAppError("manual_merge requires merged_payload.")
        async with self._factory() as session:
            conflict = (await session.execute(select(SyncConflict).where(
                SyncConflict.id == _uid(conflict_id), SyncConflict.user_id == _uid(user_id)))).scalar_one_or_none()
            if conflict is None:
                raise NotFoundAppError("Conflict not found.")
            if conflict.status != "open":
                raise ConflictAppError("Conflict is no longer open.")
            model = Task if conflict.entity_type == "task" else TaskReminder
            row = (await session.execute(select(model).where(
                model.id == conflict.entity_id, model.user_id == _uid(user_id)))).scalar_one_or_none()
            if row is None:
                raise NotFoundAppError("Conflicting entity not found.")
            if int(row.version) != int(expected_server_version):
                raise PreconditionFailedError("Server version mismatch.",
                                              details=[{"field": "expected_server_version", "type": "stale"}])
            if resolution == "keep_client":
                allowed = TASK_FIELDS if conflict.entity_type == "task" else REMINDER_FIELDS
                incoming = {k: conflict.client_snapshot[k] for k in allowed
                            if k in (conflict.client_snapshot or {})}
                outcome = await self._apply_fields(
                    session, user_id,
                    {"operation_id": None}, conflict.entity_type, row, incoming)
                if outcome["status"] != "applied":
                    raise ValidationAppError("Client snapshot cannot be applied.")
            elif resolution == "manual_merge":
                allowed = TASK_FIELDS if conflict.entity_type == "task" else REMINDER_FIELDS
                incoming = {k: merged_payload[k] for k in allowed if k in merged_payload}
                outcome = await self._apply_fields(
                    session, user_id, {"operation_id": None}, conflict.entity_type, row, incoming)
                if outcome["status"] != "applied":
                    raise ValidationAppError("Merged payload cannot be applied.")
            else:  # keep_server: resolution itself is a versioned mutation (new revision, same content)
                row.version = int(row.version) + 1
                await session.flush()
                wire = task_wire(row) if conflict.entity_type == "task" else reminder_wire(row)
                await repo.append_change(session, user_id=user_id, entity_type=conflict.entity_type,
                                         entity_id=row.id, entity_version=row.version,
                                         operation="upsert", payload=wire)
            wire = task_wire(row) if conflict.entity_type == "task" else reminder_wire(row)
            conflict.status = "resolved"
            conflict.resolution = resolution
            conflict.resolved_snapshot = wire
            conflict.resolved_at = _now()
            await session.flush()
            await session.commit()
            return {"entity_type": conflict.entity_type, "entity_id": str(conflict.entity_id),
                    "entity_version": int(row.version), "payload": wire}

    # -- small validators ---------------------------------------------------------

    @staticmethod
    def _req_str(payload: dict, field: str) -> str:
        value = payload.get(field)
        if not isinstance(value, str) or not value.strip() or len(value) > 240:
            raise ValidationAppError(f"{field} required (1..240 chars).")
        return value

    @staticmethod
    def _priority(value) -> int:
        if not isinstance(value, int) or isinstance(value, bool) or not 1 <= value <= 5:
            raise ValidationAppError("priority must be 1..5.")
        return value
