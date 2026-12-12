"""Planner domain service (Phase 5 MVP).

One capability of the Central Agent — never a second agent. Owns:
proposal lifecycle (draft/pending_approval → approved/rejected/
expired/cancelled), the atomic approval transaction (proposal CAS +
Task/Reminder materialization + sync_changes in ONE transaction),
Task/Reminder CRUD with version-checked mutations, and the generic
idempotency-record wrapper for header-keyed POSTs.

Holds respected: ARCH-CONFLICT-12 (clarification continuation is not
invented — ``needs_clarification`` items simply block approval until
the user revises) and ARCH-CONFLICT-14 (no conversation version).
"""
from __future__ import annotations

import hashlib
import json
import uuid
from collections.abc import Awaitable, Callable
from contextlib import AbstractAsyncContextManager
from datetime import datetime, timedelta, timezone

from sqlalchemy import delete, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import (
    ConflictAppError,
    NotFoundAppError,
    PreconditionFailedError,
    ValidationAppError,
)
from app.db.models.planner import (
    IdempotencyRecord,
    PlanningProposal,
    PlanningProposalItem,
    Task,
    TaskReminder,
)
from app.domains.planner import repository as repo
from app.domains.planner.payloads import PAYLOAD_SCHEMA_VERSION, validate_item_payload
from app.domains.planner.timeutil import require_timezone, to_wire

SessionFactory = Callable[[], AbstractAsyncContextManager[AsyncSession]]

TASK_TRANSITIONS = {
    "pending": {"in_progress", "completed", "cancelled"},
    "in_progress": {"completed", "cancelled", "pending"},
    "completed": {"archived"},
    "cancelled": {"archived"},
    "archived": set(),
}
REMINDER_TRANSITIONS = {
    "scheduled": {"delivered", "dismissed", "cancelled", "failed"},
    "delivered": {"dismissed", "cancelled"},
    "failed": {"scheduled"},
    "dismissed": set(),
    "cancelled": set(),
}
PROPOSAL_OPEN = ("draft", "pending_approval")
_IDEMPOTENCY_TTL = timedelta(hours=24)


def _uid(value) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))


def _now() -> datetime:
    return datetime.now(timezone.utc)


# ---------------------------------------------------------------- wire

def task_wire(task: Task) -> dict:
    return {
        "id": str(task.id), "title": task.title, "description": task.description,
        "status": task.status, "priority": task.priority,
        "start_at": to_wire(task.start_at), "due_at": to_wire(task.due_at),
        "timezone": task.timezone, "all_day": bool(task.all_day),
        "source_type": task.source_type, "version": int(task.version),
        "completed_at": to_wire(task.completed_at),
        "created_at": to_wire(task.created_at), "updated_at": to_wire(task.updated_at),
    }


def reminder_wire(reminder: TaskReminder) -> dict:
    return {
        "id": str(reminder.id), "task_id": str(reminder.task_id),
        "remind_at": to_wire(reminder.remind_at), "timezone": reminder.timezone,
        "status": reminder.status, "delivery_channel": reminder.delivery_channel,
        "reminder_type": reminder.reminder_type, "version": int(reminder.version),
        "created_at": to_wire(reminder.created_at), "updated_at": to_wire(reminder.updated_at),
    }


def item_wire(item: PlanningProposalItem) -> dict:
    return {
        "id": str(item.id), "item_type": item.item_type, "payload": item.payload,
        "schema_version": item.schema_version, "position": int(item.position),
        "validation_status": item.validation_status,
    }


def proposal_wire(proposal: PlanningProposal, items: list[PlanningProposalItem]) -> dict:
    return {
        "id": str(proposal.id), "status": proposal.status, "summary": proposal.summary,
        "version": int(proposal.version), "items": [item_wire(i) for i in items],
        "expires_at": to_wire(proposal.expires_at),
        "approved_at": to_wire(proposal.approved_at), "rejected_at": to_wire(proposal.rejected_at),
        "created_at": to_wire(proposal.created_at), "updated_at": to_wire(proposal.updated_at),
    }


# ---------------------------------------------------------------- service

class PlannerService:
    def __init__(self, session_factory: SessionFactory):
        self._factory = session_factory

    # -- internal helpers -----------------------------------------------

    async def _lazy_expire(self, session: AsyncSession, proposal: PlanningProposal) -> None:
        expires_at = proposal.expires_at
        if expires_at is not None and expires_at.tzinfo is None:
            expires_at = expires_at.replace(tzinfo=timezone.utc)  # SQLite returns naive UTC
        if (proposal.status in PROPOSAL_OPEN and expires_at is not None
                and expires_at < _now()):
            proposal.status = "expired"
            proposal.version = int(proposal.version) + 1
            await session.flush()

    async def _proposal_or_404(self, session, user_id, proposal_id) -> PlanningProposal:
        proposal = await repo.get_proposal(session, user_id, proposal_id)
        if proposal is None:
            raise NotFoundAppError("Proposal not found.")
        await self._lazy_expire(session, proposal)
        return proposal

    def _validated_items(self, items: list[dict]) -> list[dict]:
        if not items:
            raise ValidationAppError("Proposal must contain at least one item.")
        out = []
        for idx, raw in enumerate(items):
            item_type = raw.get("item_type")
            payload = raw.get("payload") or {}
            normalized, status, errors = validate_item_payload(item_type, payload)
            out.append({
                "item_type": item_type, "payload": normalized,
                "schema_version": raw.get("schema_version") or PAYLOAD_SCHEMA_VERSION,
                "position": raw.get("position", idx), "validation_status": status,
                "errors": errors,
            })
        out.sort(key=lambda i: i["position"])
        return out

    async def _insert_items(self, session, user_id, proposal_id, items: list[dict]) -> None:
        for item in items:
            session.add(PlanningProposalItem(
                id=uuid.uuid4(), user_id=_uid(user_id), proposal_id=_uid(proposal_id),
                item_type=item["item_type"], payload=item["payload"],
                schema_version=item["schema_version"], position=int(item["position"]),
                validation_status=item["validation_status"]))

    async def _proposal_result(self, session, user_id, proposal: PlanningProposal) -> dict:
        items = await repo.list_proposal_items(session, user_id, proposal.id)
        return proposal_wire(proposal, items)

    async def _approval_result(self, session, user_id, proposal) -> dict:
        tasks = await repo.tasks_for_proposal(session, user_id, proposal.id)
        by_item = {}
        for task in tasks:
            ref = task.source_reference or {}
            by_item[ref.get("item_id")] = task
        items = await repo.list_proposal_items(session, user_id, proposal.id)
        reminders = []
        if tasks:
            task_ids = [t.id for t in tasks]
            result = await session.execute(select(TaskReminder).where(
                TaskReminder.user_id == _uid(user_id), TaskReminder.task_id.in_(task_ids),
                TaskReminder.created_by == "agent").order_by(TaskReminder.created_at))
            reminders = list(result.scalars().all())
        return {
            "proposal": proposal_wire(proposal, items),
            "tasks": [task_wire(t) for t in tasks],
            "reminders": [reminder_wire(r) for r in reminders],
        }

    # -- idempotency wrapper ---------------------------------------------

    async def run_idempotent(self, user_id, *, scope: str, key: str | None,
                             request_obj: dict,
                             producer: Callable[[AsyncSession], Awaitable[tuple[int, dict]]],
                             ) -> tuple[int, dict]:
        """Execute ``producer`` once per (user, scope, key). Same key +
        same canonical request hash replays the stored response; same
        key + different payload -> 409 IDEMPOTENCY_KEY_REUSED."""
        if not key:
            async with self._factory() as session:
                status, body = await producer(session)
                await session.commit()
                return status, body
        request_hash = hashlib.sha256(
            json.dumps(request_obj, sort_keys=True, separators=(",", ":"), default=str).encode()
        ).hexdigest()
        record_id = uuid.uuid4()
        # Short claim transaction: insert the processing record and COMMIT
        # before running the producer (producers own their own session/tx,
        # so no lock is held across their work).
        async with self._factory() as session:
            existing = await session.execute(select(IdempotencyRecord).where(
                IdempotencyRecord.user_id == _uid(user_id),
                IdempotencyRecord.operation_scope == scope,
                IdempotencyRecord.idempotency_key == key))
            record = existing.scalar_one_or_none()
            if record is not None:
                if record.request_hash != request_hash:
                    raise ConflictAppError("Idempotency key reused with a different payload.",
                                           code="IDEMPOTENCY_KEY_REUSED")
                if record.status == "completed" and record.response_reference:
                    ref = record.response_reference
                    return int(ref.get("status", 200)), ref.get("body") or {}
                if record.expires_at > _now():
                    raise ConflictAppError("Request with this idempotency key is in progress.",
                                           details=[{"field": "Idempotency-Key", "type": "processing"}])
                await session.delete(record)
                await session.flush()
            session.add(IdempotencyRecord(
                id=record_id, user_id=_uid(user_id), operation_scope=scope,
                idempotency_key=key, request_hash=request_hash, status="processing",
                expires_at=_now() + _IDEMPOTENCY_TTL))
            await session.commit()
        try:
            async with self._factory() as discard:
                status, body = await producer(discard)
        except Exception:
            async with self._factory() as cleanup:
                stale = await cleanup.get(IdempotencyRecord, record_id)
                if stale is not None:
                    await cleanup.delete(stale)
                    await cleanup.commit()
            raise
        async with self._factory() as session:
            record = await session.get(IdempotencyRecord, record_id)
            if record is not None:
                record.status = "completed"
                record.response_reference = {"status": status, "body": body}
                await session.commit()
        return status, body

    # -- proposals --------------------------------------------------------

    async def create_proposal(self, user_id, *, summary: str, items: list[dict],
                              agent_run_id=None, source_message_id=None,
                              expires_at: datetime | None = None,
                              status: str = "pending_approval") -> dict:
        validated = self._validated_items(items)
        if expires_at is not None and expires_at.tzinfo is None:
            raise ValidationAppError("expires_at must carry an offset.")
        async with self._factory() as session:
            proposal = PlanningProposal(
                id=uuid.uuid4(), user_id=_uid(user_id),
                agent_run_id=_uid(agent_run_id) if agent_run_id else None,
                source_message_id=_uid(source_message_id) if source_message_id else None,
                status=status, summary=summary or "", version=1, expires_at=expires_at)
            session.add(proposal)
            await session.flush()
            await self._insert_items(session, user_id, proposal.id, validated)
            await session.flush()
            body = await self._proposal_result(session, user_id, proposal)
            await repo.append_change(session, user_id=user_id, entity_type="planning_proposal",
                                     entity_id=proposal.id, entity_version=proposal.version,
                                     operation="upsert", payload=body)
            await session.commit()
            return body

    async def get_proposal(self, user_id, proposal_id) -> dict:
        async with self._factory() as session:
            proposal = await self._proposal_or_404(session, user_id, proposal_id)
            body = await self._proposal_result(session, user_id, proposal)
            await session.commit()  # persist lazy expiry if it fired
            return body

    async def revise_proposal(self, user_id, proposal_id, *, expected_version: int,
                              items: list[dict]) -> dict:
        validated = self._validated_items(items)
        async with self._factory() as session:
            proposal = await self._proposal_or_404(session, user_id, proposal_id)
            if proposal.status not in PROPOSAL_OPEN:
                raise ConflictAppError(f"Proposal in status '{proposal.status}' cannot be revised.")
            if int(proposal.version) != int(expected_version):
                raise PreconditionFailedError("Proposal version mismatch.",
                                              details=[{"field": "expected_version", "type": "stale"}])
            await session.execute(delete(PlanningProposalItem).where(
                PlanningProposalItem.proposal_id == proposal.id,
                PlanningProposalItem.user_id == _uid(user_id)))
            await self._insert_items(session, user_id, proposal.id, validated)
            proposal.version = int(proposal.version) + 1
            await session.flush()
            body = await self._proposal_result(session, user_id, proposal)
            await repo.append_change(session, user_id=user_id, entity_type="planning_proposal",
                                     entity_id=proposal.id, entity_version=proposal.version,
                                     operation="upsert", payload=body)
            await session.commit()
            return body

    async def approve_proposal(self, user_id, proposal_id, *, expected_version: int) -> dict:
        """Atomic approval: CAS pending_approval->approved, then create
        every Task/Reminder + sync changes in the SAME transaction.
        Repeated/concurrent approval returns the already-created set."""
        async with self._factory() as session:
            proposal = await self._proposal_or_404(session, user_id, proposal_id)
            if proposal.status == "approved":
                return await self._approval_result(session, user_id, proposal)
            if proposal.status != "pending_approval":
                raise ConflictAppError(f"Proposal in status '{proposal.status}' cannot be approved.")
            items = await repo.list_proposal_items(session, user_id, proposal.id)
            blocked = [i for i in items if i.validation_status != "valid"]
            if blocked:
                raise ValidationAppError(
                    "Proposal contains items that are not valid; revise before approval.",
                    details=[{"field": f"items[{i.position}]", "type": i.validation_status}
                             for i in blocked])
            won = await repo.cas_proposal_status(
                session, user_id=user_id, proposal_id=proposal.id,
                expected_version=expected_version, from_statuses=("pending_approval",),
                to_status="approved", extra_fields={"approved_at": _now()})
            if not won:
                await session.rollback()
                async with self._factory() as retry_session:
                    fresh = await self._proposal_or_404(retry_session, user_id, proposal_id)
                    if fresh.status == "approved":
                        return await self._approval_result(retry_session, user_id, fresh)
                raise PreconditionFailedError("Proposal version mismatch.",
                                              details=[{"field": "expected_version", "type": "stale"}])
            proposal = await repo.get_proposal(session, user_id, proposal.id)
            created_tasks: dict[int, Task] = {}
            created_reminders: list[TaskReminder] = []
            for item in items:
                if item.item_type == "task":
                    task = self._task_from_payload(user_id, item, proposal)
                    session.add(task)
                    await session.flush()
                    created_tasks[int(item.position)] = task
            for item in items:
                if item.item_type == "reminder":
                    payload = item.payload
                    task = created_tasks.get(int(payload["task_item_position"]))
                    if task is None:
                        raise ValidationAppError(
                            "Reminder item references a non-task proposal item.",
                            details=[{"field": f"items[{item.position}]", "type": "bad_reference"}])
                    reminder = TaskReminder(
                        id=uuid.uuid4(), user_id=_uid(user_id), task_id=task.id,
                        remind_at=_parse(payload["remind_at"]), timezone=payload["timezone"],
                        status="scheduled", delivery_channel=payload.get("delivery_channel", "android_local"),
                        reminder_type=payload.get("reminder_type", "custom"), created_by="agent", version=1)
                    session.add(reminder)
                    await session.flush()
                    created_reminders.append(reminder)
            body = await self._approval_result(session, user_id, proposal)
            await repo.append_change(session, user_id=user_id, entity_type="planning_proposal",
                                     entity_id=proposal.id, entity_version=proposal.version,
                                     operation="upsert", payload=body["proposal"])
            for task in created_tasks.values():
                await repo.append_change(session, user_id=user_id, entity_type="task",
                                         entity_id=task.id, entity_version=task.version,
                                         operation="upsert", payload=task_wire(task))
            for reminder in created_reminders:
                await repo.append_change(session, user_id=user_id, entity_type="task_reminder",
                                         entity_id=reminder.id, entity_version=reminder.version,
                                         operation="upsert", payload=reminder_wire(reminder))
            await session.commit()
            return body

    async def reject_proposal(self, user_id, proposal_id, *, expected_version: int) -> dict:
        async with self._factory() as session:
            proposal = await self._proposal_or_404(session, user_id, proposal_id)
            if proposal.status == "rejected":
                return await self._proposal_result(session, user_id, proposal)
            if proposal.status not in PROPOSAL_OPEN:
                raise ConflictAppError(f"Proposal in status '{proposal.status}' cannot be rejected.")
            won = await repo.cas_proposal_status(
                session, user_id=user_id, proposal_id=proposal.id,
                expected_version=expected_version, from_statuses=PROPOSAL_OPEN,
                to_status="rejected", extra_fields={"rejected_at": _now()})
            if not won:
                raise PreconditionFailedError("Proposal version mismatch.",
                                              details=[{"field": "expected_version", "type": "stale"}])
            proposal = await repo.get_proposal(session, user_id, proposal.id)
            body = await self._proposal_result(session, user_id, proposal)
            await repo.append_change(session, user_id=user_id, entity_type="planning_proposal",
                                     entity_id=proposal.id, entity_version=proposal.version,
                                     operation="upsert", payload=body)
            await session.commit()
            return body

    def _task_from_payload(self, user_id, item: PlanningProposalItem, proposal) -> Task:
        p = item.payload
        return Task(
            id=uuid.uuid4(), user_id=_uid(user_id), title=p["title"],
            description=p.get("description"), status="pending",
            priority=int(p.get("priority", 3)),
            start_at=_parse(p["start_at"]) if p.get("start_at") else None,
            due_at=_parse(p["due_at"]) if p.get("due_at") else None,
            timezone=p["timezone"], all_day=bool(p.get("all_day", False)),
            source_type="agent_proposal",
            source_reference={
                "proposal_id": str(proposal.id), "proposal_version": int(proposal.version),
                "item_id": str(item.id), "schema_version": item.schema_version,
            },
            version=1)

    # -- tasks ------------------------------------------------------------

    async def create_task(self, user_id, data: dict, *, source_type: str = "user",
                          source_reference: dict | None = None, task_id=None) -> dict:
        async with self._factory() as session:
            task = self._task_from_create(user_id, data, source_type, source_reference, task_id)
            session.add(task)
            await session.flush()
            body = task_wire(task)
            await repo.append_change(session, user_id=user_id, entity_type="task",
                                     entity_id=task.id, entity_version=task.version,
                                     operation="upsert", payload=body)
            await session.commit()
            return body

    def _task_from_create(self, user_id, data, source_type, source_reference, task_id) -> Task:
        title = data.get("title")
        if not isinstance(title, str) or not title.strip() or len(title) > 240:
            raise ValidationAppError("title is required (1..240 chars).",
                                     details=[{"field": "title", "type": "invalid"}])
        priority = data.get("priority", 3)
        if not isinstance(priority, int) or isinstance(priority, bool) or not 1 <= priority <= 5:
            raise ValidationAppError("priority must be 1..5.",
                                     details=[{"field": "priority", "type": "invalid"}])
        start = _parse(data["start_at"]) if data.get("start_at") is not None else None
        due = _parse(data["due_at"]) if data.get("due_at") is not None else None
        if start is not None and due is not None and due < start:
            raise ValidationAppError("due_at must be >= start_at.",
                                     details=[{"field": "due_at", "type": "before_start"}])
        return Task(
            id=_uid(task_id) if task_id else uuid.uuid4(), user_id=_uid(user_id),
            title=title, description=data.get("description"), status="pending",
            priority=priority, start_at=start, due_at=due,
            timezone=require_timezone(data.get("timezone")),
            all_day=bool(data.get("all_day", False)), source_type=source_type,
            source_reference=source_reference, version=1)

    async def list_tasks(self, user_id, *, cursor: str | None = None, limit: int = 30) -> dict:
        limit = max(1, min(int(limit or 30), 100))
        async with self._factory() as session:
            stmt = select(Task).where(Task.user_id == _uid(user_id), Task.deleted_at.is_(None))
            if cursor:
                after_created, after_id = _decode_cursor(cursor)
                stmt = stmt.where(
                    (Task.created_at > after_created)
                    | ((Task.created_at == after_created) & (Task.id > after_id)))
            stmt = stmt.order_by(Task.created_at, Task.id).limit(limit + 1)
            rows = list((await session.execute(stmt)).scalars().all())
            page = rows[:limit]
            next_cursor = _encode_cursor(page[-1]) if len(rows) > limit and page else None
            return {"items": [task_wire(t) for t in page], "next_cursor": next_cursor}

    async def get_task(self, user_id, task_id) -> dict:
        async with self._factory() as session:
            task = await repo.get_task(session, user_id, task_id)
            if task is None:
                raise NotFoundAppError("Task not found.")
            return task_wire(task)

    async def patch_task(self, user_id, task_id, data: dict) -> dict:
        expected = data.get("expected_version")
        async with self._factory() as session:
            task = await repo.get_task(session, user_id, task_id)
            if task is None:
                raise NotFoundAppError("Task not found.")
            fields = self._patched_task_fields(task, data)
            return await self._mutate_task(session, user_id, task, expected, fields)

    async def _mutate_task(self, session, user_id, task: Task, expected, fields: dict) -> dict:
        new_status = fields.get("status", task.status)
        if "status" in fields and new_status != task.status \
                and new_status not in TASK_TRANSITIONS.get(task.status, set()):
            raise ConflictAppError(f"Task transition {task.status} -> {new_status} is not allowed.")
        if new_status == "completed" and task.status != "completed":
            fields["completed_at"] = _now()
        if new_status == "pending" and task.status == "completed":
            fields["completed_at"] = None
        if expected is None:
            task.version = int(task.version) + 1
            for k, v in fields.items():
                setattr(task, k, v)
            await session.flush()
        else:
            won = await repo.cas_entity_version(session, Task, user_id=user_id, entity_id=task.id,
                                                expected_version=int(expected), fields=fields)
            if not won:
                # Idempotent completion: already completed -> replay, no dup mutation.
                fresh = await repo.get_task(session, user_id, task.id)
                if fresh is not None and fresh.status == "completed" and fields.get("status") == "completed":
                    return task_wire(fresh)
                raise PreconditionFailedError("Task version mismatch.",
                                              details=[{"field": "expected_version", "type": "stale"}])
            await session.refresh(task)
        body = task_wire(task)
        await repo.append_change(session, user_id=user_id, entity_type="task", entity_id=task.id,
                                 entity_version=task.version, operation="upsert", payload=body)
        await session.commit()
        return body

    def _patched_task_fields(self, task: Task, data: dict) -> dict:
        fields: dict = {}
        if "title" in data:
            title = data["title"]
            if not isinstance(title, str) or not title.strip() or len(title) > 240:
                raise ValidationAppError("title must be 1..240 chars.",
                                         details=[{"field": "title", "type": "invalid"}])
            fields["title"] = title
        if "description" in data:
            fields["description"] = data["description"]
        if "status" in data:
            if data["status"] not in TASK_TRANSITIONS:
                raise ValidationAppError("Unknown task status.",
                                         details=[{"field": "status", "type": "invalid"}])
            fields["status"] = data["status"]
        if "priority" in data:
            p = data["priority"]
            if not isinstance(p, int) or isinstance(p, bool) or not 1 <= p <= 5:
                raise ValidationAppError("priority must be 1..5.",
                                         details=[{"field": "priority", "type": "invalid"}])
            fields["priority"] = p
        if "start_at" in data:
            fields["start_at"] = _parse(data["start_at"]) if data["start_at"] is not None else None
        if "due_at" in data:
            fields["due_at"] = _parse(data["due_at"]) if data["due_at"] is not None else None
        if "timezone" in data:
            fields["timezone"] = require_timezone(data["timezone"])
        start = fields.get("start_at", task.start_at)
        due = fields.get("due_at", task.due_at)
        if start is not None and due is not None and due < start:
            raise ValidationAppError("due_at must be >= start_at.",
                                     details=[{"field": "due_at", "type": "before_start"}])
        return fields

    async def complete_task(self, user_id, task_id, *, expected_version=None) -> dict:
        async with self._factory() as session:
            task = await repo.get_task(session, user_id, task_id)
            if task is None:
                raise NotFoundAppError("Task not found.")
            if task.status == "completed":
                return task_wire(task)  # idempotent completion
            return await self._mutate_task(session, user_id, task, expected_version,
                                           {"status": "completed"})

    async def reschedule_task(self, user_id, task_id, data: dict) -> dict:
        if not any(k in data for k in ("start_at", "due_at", "timezone")):
            raise ValidationAppError("Reschedule requires at least one of start_at/due_at/timezone.")
        async with self._factory() as session:
            task = await repo.get_task(session, user_id, task_id)
            if task is None:
                raise NotFoundAppError("Task not found.")
            fields = self._patched_task_fields(task, data)
            return await self._mutate_task(session, user_id, task, data.get("expected_version"), fields)

    async def delete_task(self, user_id, task_id, *, expected_version: int) -> None:
        async with self._factory() as session:
            task = await repo.get_task(session, user_id, task_id, include_deleted=True)
            if task is None:
                raise NotFoundAppError("Task not found.")
            if task.deleted_at is not None:
                return None  # idempotent tombstone replay
            won = await repo.cas_entity_version(
                session, Task, user_id=user_id, entity_id=task.id,
                expected_version=int(expected_version), fields={"deleted_at": _now()})
            if not won:
                raise PreconditionFailedError("Task version mismatch.",
                                              details=[{"field": "expected_version", "type": "stale"}])
            await session.refresh(task)
            reminders = list((await session.execute(select(TaskReminder).where(
                TaskReminder.user_id == _uid(user_id), TaskReminder.task_id == task.id,
                TaskReminder.status == "scheduled"))).scalars().all())
            for reminder in reminders:
                reminder.status = "cancelled"
                reminder.version = int(reminder.version) + 1
                await session.flush()
                await repo.append_change(session, user_id=user_id, entity_type="task_reminder",
                                         entity_id=reminder.id, entity_version=reminder.version,
                                         operation="upsert", payload=reminder_wire(reminder))
            await repo.append_change(session, user_id=user_id, entity_type="task",
                                     entity_id=task.id, entity_version=task.version,
                                     operation="delete", payload=None)
            await session.commit()
            return None

    # -- reminders ----------------------------------------------------------

    async def create_reminder(self, user_id, data: dict, *, reminder_id=None,
                              created_by: str = "user") -> dict:
        async with self._factory() as session:
            task = await repo.get_task(session, user_id, data.get("task_id"))
            if task is None:
                raise NotFoundAppError("Task not found.")
            if task.status in ("cancelled", "archived"):
                raise ConflictAppError("Cannot add a reminder to a cancelled/archived task.")
            channel = data.get("delivery_channel", "android_local")
            if channel not in ("android_local", "push", "in_app"):
                raise ValidationAppError("Invalid delivery_channel.",
                                         details=[{"field": "delivery_channel", "type": "invalid"}])
            rtype = data.get("reminder_type", "custom")
            if rtype not in ("before_due", "at_start", "custom"):
                raise ValidationAppError("Invalid reminder_type.",
                                         details=[{"field": "reminder_type", "type": "invalid"}])
            if data.get("remind_at") is None:
                raise ValidationAppError("remind_at is required.",
                                         details=[{"field": "remind_at", "type": "missing"}])
            reminder = TaskReminder(
                id=_uid(reminder_id) if reminder_id else uuid.uuid4(), user_id=_uid(user_id),
                task_id=task.id, remind_at=_parse(data["remind_at"]),
                timezone=require_timezone(data.get("timezone")), status="scheduled",
                delivery_channel=channel, reminder_type=rtype, created_by=created_by, version=1)
            session.add(reminder)
            await session.flush()
            body = reminder_wire(reminder)
            await repo.append_change(session, user_id=user_id, entity_type="task_reminder",
                                     entity_id=reminder.id, entity_version=reminder.version,
                                     operation="upsert", payload=body)
            await session.commit()
            return body

    async def patch_reminder(self, user_id, reminder_id, data: dict) -> dict:
        async with self._factory() as session:
            reminder = await repo.get_reminder(session, user_id, reminder_id)
            if reminder is None:
                raise NotFoundAppError("Reminder not found.")
            fields: dict = {}
            if "status" in data:
                target = data["status"]
                if target not in REMINDER_TRANSITIONS:
                    raise ValidationAppError("Unknown reminder status.",
                                             details=[{"field": "status", "type": "invalid"}])
                if target != reminder.status and target not in REMINDER_TRANSITIONS.get(reminder.status, set()):
                    raise ConflictAppError(
                        f"Reminder transition {reminder.status} -> {target} is not allowed.")
                fields["status"] = target
                if target == "dismissed":
                    fields["dismissed_at"] = _now()
                if target == "delivered":
                    fields["delivered_at"] = _now()
            if "remind_at" in data:
                fields["remind_at"] = _parse(data["remind_at"])
            if "timezone" in data:
                fields["timezone"] = require_timezone(data["timezone"])
            expected = data.get("expected_version")
            if expected is None:
                reminder.version = int(reminder.version) + 1
                for k, v in fields.items():
                    setattr(reminder, k, v)
                await session.flush()
            else:
                won = await repo.cas_entity_version(session, TaskReminder, user_id=user_id,
                                                    entity_id=reminder.id,
                                                    expected_version=int(expected), fields=fields)
                if not won:
                    raise PreconditionFailedError("Reminder version mismatch.",
                                                  details=[{"field": "expected_version", "type": "stale"}])
                await session.refresh(reminder)
            body = reminder_wire(reminder)
            await repo.append_change(session, user_id=user_id, entity_type="task_reminder",
                                     entity_id=reminder.id, entity_version=reminder.version,
                                     operation="upsert", payload=body)
            await session.commit()
            return body

    async def delete_reminder(self, user_id, reminder_id, *, expected_version=None) -> None:
        async with self._factory() as session:
            reminder = await repo.get_reminder(session, user_id, reminder_id)
            if reminder is None:
                raise NotFoundAppError("Reminder not found.")
            if reminder.status == "cancelled":
                return None
            if reminder.status not in ("scheduled", "delivered", "failed"):
                raise ConflictAppError(f"Reminder in status '{reminder.status}' cannot be deleted.")
            fields = {"status": "cancelled"}
            if expected_version is None:
                reminder.version = int(reminder.version) + 1
                reminder.status = "cancelled"
                await session.flush()
            else:
                won = await repo.cas_entity_version(session, TaskReminder, user_id=user_id,
                                                    entity_id=reminder.id,
                                                    expected_version=int(expected_version), fields=fields)
                if not won:
                    raise PreconditionFailedError("Reminder version mismatch.",
                                                  details=[{"field": "expected_version", "type": "stale"}])
                await session.refresh(reminder)
            await repo.append_change(session, user_id=user_id, entity_type="task_reminder",
                                     entity_id=reminder.id, entity_version=reminder.version,
                                     operation="delete", payload=None)
            await session.commit()
            return None

    # -- agenda / suggestions -------------------------------------------------

    async def agenda(self, user_id, from_dt: datetime, to_dt: datetime) -> dict:
        from_dt = _parse_dt(from_dt)
        to_dt = _parse_dt(to_dt)
        if to_dt < from_dt:
            raise ValidationAppError("Window end precedes start.",
                                     details=[{"field": "to", "type": "before_from"}])
        async with self._factory() as session:
            from sqlalchemy import or_
            task_rows = list((await session.execute(
                select(Task).where(
                    Task.user_id == _uid(user_id), Task.deleted_at.is_(None),
                    or_(Task.start_at.is_(None), Task.start_at <= to_dt),
                    or_(Task.due_at.is_(None), Task.due_at >= from_dt),
                ).order_by(Task.start_at, Task.id))).scalars().all())
            task_rows = [t for t in task_rows
                         if not (t.start_at is None and t.due_at is None)]
            reminder_rows = list((await session.execute(
                select(TaskReminder).where(
                    TaskReminder.user_id == _uid(user_id),
                    TaskReminder.remind_at >= from_dt, TaskReminder.remind_at <= to_dt,
                    TaskReminder.status.in_(("scheduled", "delivered")),
                ).order_by(TaskReminder.remind_at))).scalars().all())
            return {"tasks": [task_wire(t) for t in task_rows],
                    "reminders": [reminder_wire(r) for r in reminder_rows]}

    async def suggestions(self, user_id) -> dict:
        """PROVISIONAL read model (OPENAPI x-status): pending proposals
        awaiting decision. No invented scoring/ranking."""
        async with self._factory() as session:
            rows = list((await session.execute(
                select(PlanningProposal).where(
                    PlanningProposal.user_id == _uid(user_id),
                    PlanningProposal.status == "pending_approval",
                ).order_by(PlanningProposal.created_at))).scalars().all())
            items: list[dict] = []
            for proposal in rows:
                await self._lazy_expire(session, proposal)
                if proposal.status != "pending_approval":
                    continue
                body = await self._proposal_result(session, user_id, proposal)
                items.append({"kind": "proposal_pending_approval", "proposal": body})
            await session.commit()
            return {"items": items}


# ---------------------------------------------------------------- misc

def _parse(value) -> datetime:
    if isinstance(value, datetime):
        return _parse_dt(value)
    from app.domains.planner.payloads import _parse_ts
    return _parse_ts(value)


def _parse_dt(value: datetime) -> datetime:
    from app.domains.planner.timeutil import as_utc
    return as_utc(value)


def _encode_cursor(task: Task) -> str:
    import base64
    raw = f"{task.created_at.isoformat()}|{task.id}"
    return base64.urlsafe_b64encode(raw.encode()).decode()


def _decode_cursor(cursor: str) -> tuple[datetime, uuid.UUID]:
    import base64
    try:
        created_text, id_text = base64.urlsafe_b64decode(cursor.encode()).decode().split("|", 1)
        return _parse_dt(datetime.fromisoformat(created_text)), uuid.UUID(id_text)
    except Exception:
        raise ValidationAppError("Invalid cursor.", details=[{"field": "cursor", "type": "malformed"}])
