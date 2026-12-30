"""SQLAlchemy repository for the Agent Runtime (Phase 4).

All persistence goes through here so services depend on plain dict records
and compare-and-set (CAS) updates, never on live ORM sessions. Every
method opens its own short transaction via the injected session factory
(``DatabaseRuntime.session_factory`` in production wiring; a SQLite
aiosqlite factory in tests). Ownership is enforced in every read/write:
records are always scoped by ``user_id`` — another user's record reads as
missing (-> 404 at the API layer).

Event/message sequence numbers are assigned as max+1 inside the
transaction; the unique constraints are the backstop, with a small retry
loop on IntegrityError so concurrent appenders cannot corrupt ordering.
No conversation ``version`` handling exists here (ARCH-CONFLICT-14 hold).
"""
from __future__ import annotations

import asyncio
import hashlib
import json
import uuid
from collections.abc import Callable
from datetime import datetime, timedelta, timezone

from sqlalchemy import and_, exists, func, or_, select, update
from sqlalchemy.exc import IntegrityError, OperationalError
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import ConflictAppError, NotFoundAppError
from app.db.models.agent import (
    AgentRun,
    AgentRunEvent,
    Device,
    Conversation,
    ConversationMessage,
    PendingConfirmation,
    ToolExecutionAttempt,
    ToolGrant,
    ToolInvocation,
    User,
    _now,
    _uuid,
)
from app.db.models.outbox import OutboxEvent
from app.db.models.planner import IdempotencyRecord

SessionFactory = Callable[[], AsyncSession]

RUN_IDEMPOTENCY_SCOPE = "agent.runs.create"
_IDEMPOTENCY_TTL = timedelta(hours=24)


def _uid(value) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))


def _dict(row) -> dict:
    out = {}
    for col in row.__table__.columns:
        value = getattr(row, col.name)
        out[col.name] = str(value) if isinstance(value, uuid.UUID) else value
    return out


class SqlAlchemyAgentRepository:
    def __init__(self, session_factory: SessionFactory):
        self._factory = session_factory

    # -- identity/conversation helpers ------------------------------------
    async def ensure_user(self, user_id: str, *, timezone_name: str = "UTC") -> dict:
        uid = _uid(user_id)
        async with self._factory() as session:
            row = await session.get(User, uid)
            if row is None:
                row = User(id=uid, timezone=timezone_name, status="active")
                session.add(row)
                await session.commit()
            return _dict(row)

    async def ensure_conversation(self, user_id: str, conversation_id: str | None = None,
                                  *, device_id: str | None = None,
                                  title: str | None = None) -> dict:
        uid = _uid(user_id)
        async with self._factory() as session:
            if conversation_id:
                row = await session.get(Conversation, _uid(conversation_id))
                if row is not None and str(row.user_id) == str(uid):
                    return _dict(row)
                if row is not None:
                    raise NotFoundAppError("Conversation not found.")
            row = Conversation(
                id=_uid(conversation_id) if conversation_id else _uuid(),
                user_id=uid,
                device_id=_uid(device_id) if device_id else None,
                title=title,
            )
            session.add(row)
            await session.commit()
            await session.refresh(row)
            return _dict(row)

    async def get_conversation(self, *, user_id: str, conversation_id: str) -> dict | None:
        try:
            cid = _uid(conversation_id)
        except (ValueError, AttributeError):
            return None
        async with self._factory() as session:
            row = await session.get(Conversation, cid)
            if row is None or str(row.user_id) != str(_uid(user_id)):
                return None
            return _dict(row)

    async def list_conversations(self, *, user_id: str, limit: int = 30,
                                 offset: int = 0) -> tuple[list[dict], bool]:
        async with self._factory() as session:
            rows = (await session.execute(
                select(Conversation).where(
                    Conversation.user_id == _uid(user_id),
                    Conversation.status != "deleted",
                ).order_by(Conversation.created_at.desc(), Conversation.id.desc())
                .offset(max(0, offset)).limit(limit + 1)
            )).scalars().all()
            items = [_dict(r) for r in rows[:limit]]
            return items, len(rows) > limit

    async def append_message(self, *, user_id: str, conversation_id: str, role: str,
                             content: str | None, structured_content: dict | None = None) -> dict:
        uid, cid = _uid(user_id), _uid(conversation_id)
        for _ in range(5):
            try:
                async with self._factory() as session:
                    seq = (await session.execute(
                        select(func.max(ConversationMessage.sequence_no)).where(
                            ConversationMessage.conversation_id == cid)
                    )).scalar_one_or_none() or 0
                    row = ConversationMessage(
                        user_id=uid, conversation_id=cid, sequence_no=int(seq) + 1,
                        role=role, content=content, content_type="structured" if structured_content else "text",
                        structured_content=structured_content,
                    )
                    session.add(row)
                    conv = await session.get(Conversation, cid)
                    if conv is not None:
                        conv.last_message_at = _now()
                    await session.commit()
                    await session.refresh(row)
                    return _dict(row)
            except IntegrityError:
                continue
        raise RuntimeError("append_message: sequence contention")

    async def get_message(self, *, user_id: str, message_id: str) -> dict | None:
        async with self._factory() as session:
            row = await session.get(ConversationMessage, _uid(message_id))
            if row is None or str(row.user_id) != str(_uid(user_id)) or row.deleted_at is not None:
                return None
            return _dict(row)

    async def list_messages(self, *, user_id: str, conversation_id: str, limit: int = 100,
                            before_sequence: int | None = None) -> list[dict]:
        async with self._factory() as session:
            query = select(ConversationMessage).where(
                ConversationMessage.user_id == _uid(user_id),
                ConversationMessage.conversation_id == _uid(conversation_id),
                ConversationMessage.deleted_at.is_(None),
            )
            if before_sequence is not None:
                query = query.where(ConversationMessage.sequence_no < before_sequence)
            rows = (await session.execute(
                query.order_by(ConversationMessage.sequence_no.desc()).limit(limit)
            )).scalars().all()
            return [_dict(r) for r in reversed(rows)]

    # -- runs --------------------------------------------------------------
    async def create_run(self, *, user_id: str, conversation_id: str,
                         trigger_message_id: str | None = None, device_id: str | None = None,
                         prompt_version: str | None = None,
                         provider_name: str | None = None, model_name: str | None = None) -> dict:
        async with self._factory() as session:
            row = AgentRun(
                user_id=_uid(user_id), conversation_id=_uid(conversation_id),
                trigger_message_id=_uid(trigger_message_id) if trigger_message_id else None,
                device_id=_uid(device_id) if device_id else None,
                status="queued", prompt_version=prompt_version,
                provider_name=provider_name, model_name=model_name,
            )
            session.add(row)
            await session.commit()
            await session.refresh(row)
            return _dict(row)

    @staticmethod
    def _run_request_hash(*, user_text: str, conversation_id: str | None,
                          device_id: str | None, prompt_version: str | None) -> str:
        payload = {
            "conversation_id": str(_uid(conversation_id)) if conversation_id else None,
            "device_id": str(_uid(device_id)) if device_id else None,
            "message_text": user_text,
            "prompt_version": prompt_version,
        }
        canonical = json.dumps(payload, sort_keys=True, separators=(",", ":"))
        return hashlib.sha256(canonical.encode("utf-8")).hexdigest()

    @staticmethod
    def _replay_record(record: dict, request_hash: str) -> tuple[dict, bool]:
        if record["request_hash"] != request_hash:
            raise ConflictAppError(
                "Idempotency key was reused with a different request.",
                code="IDEMPOTENCY_KEY_REUSED",
            )
        reference = record.get("response_reference")
        if record.get("status") == "completed" and isinstance(reference, dict):
            return dict(reference), False
        if record.get("expires_at") and record["expires_at"] > _now():
            raise ConflictAppError(
                "Request with this idempotency key is in progress.",
                details=[{"field": "Idempotency-Key", "type": "processing"}],
            )
        raise RuntimeError("Expired or incomplete idempotency record cannot be replayed.")

    @staticmethod
    def _accepted_reference(*, run: dict, user_message_id: str) -> dict:
        run_id = str(run["id"])
        accepted_at = run.get("created_at")
        return {
            "id": run_id,
            "run_id": run_id,
            "user_id": str(run["user_id"]),
            "conversation_id": str(run["conversation_id"]),
            "device_id": str(run["device_id"]) if run.get("device_id") else None,
            "status": "queued",
            "prompt_version": run.get("prompt_version"),
            "provider_name": run.get("provider_name"),
            "model_name": run.get("model_name"),
            "trigger_message_id": str(user_message_id),
            "user_message_id": str(user_message_id),
            "created_at": accepted_at.isoformat() if isinstance(accepted_at, datetime) else accepted_at,
            "events_url": f"/api/v1/agent/runs/{run_id}/events",
        }

    async def _load_idempotency_record(self, *, user_id: str, operation_scope: str,
                                       idempotency_key: str) -> dict | None:
        async with self._factory() as session:
            row = (await session.execute(
                select(IdempotencyRecord).where(
                    IdempotencyRecord.user_id == _uid(user_id),
                    IdempotencyRecord.operation_scope == operation_scope,
                    IdempotencyRecord.idempotency_key == idempotency_key,
                )
            )).scalars().first()
            return _dict(row) if row is not None else None

    async def accept_run(self, *, user_id: str, user_text: str,
                         idempotency_key: str,
                         operation_scope: str = RUN_IDEMPOTENCY_SCOPE,
                         conversation_id: str | None = None,
                         device_id: str | None = None,
                         prompt_version: str | None = None,
                         provider_name: str | None = None,
                         model_name: str | None = None) -> tuple[dict, bool]:
        """Atomically accept a user message/run with durable idempotency.

        The idempotency record, conversation/message/run rows, initial
        run.accepted event, and canonical outbox event share one transaction.
        A unique-key race rolls back the loser and replays or rejects from the
        committed winner. Returns ``(accepted_or_run, created)``.
        """
        uid = _uid(user_id)
        request_hash = self._run_request_hash(
            user_text=user_text, conversation_id=conversation_id,
            device_id=device_id, prompt_version=prompt_version,
        )
        last_error: Exception | None = None
        for attempt in range(8):
            try:
                async with self._factory() as session:
                    try:
                        existing = (await session.execute(
                            select(IdempotencyRecord).where(
                                IdempotencyRecord.user_id == uid,
                                IdempotencyRecord.operation_scope == operation_scope,
                                IdempotencyRecord.idempotency_key == idempotency_key,
                            )
                        )).scalars().first()
                        if existing is not None:
                            record = _dict(existing)
                            if record["request_hash"] != request_hash:
                                raise ConflictAppError(
                                    "Idempotency key was reused with a different request.",
                                    code="IDEMPOTENCY_KEY_REUSED",
                                )
                            reference = record.get("response_reference")
                            if record.get("status") == "completed" and isinstance(reference, dict):
                                return dict(reference), False
                            if record["expires_at"] > _now():
                                raise ConflictAppError(
                                    "Request with this idempotency key is in progress.",
                                    details=[{"field": "Idempotency-Key", "type": "processing"}],
                                )
                            await session.delete(existing)
                            await session.flush()

                        now = _now()
                        idem_record = IdempotencyRecord(
                            user_id=uid, operation_scope=operation_scope,
                            idempotency_key=idempotency_key, request_hash=request_hash,
                            status="processing", expires_at=now + _IDEMPOTENCY_TTL,
                        )
                        session.add(idem_record)
                        await session.flush()

                        cid = _uid(conversation_id) if conversation_id else _uuid()
                        conversation = await session.get(Conversation, cid)
                        if conversation is not None and str(conversation.user_id) != str(uid):
                            raise NotFoundAppError("Conversation not found.")
                        if conversation is None:
                            conversation = Conversation(
                                id=cid, user_id=uid,
                                device_id=_uid(device_id) if device_id else None,
                            )
                            session.add(conversation)
                            await session.flush()

                        seq = (await session.execute(
                            select(func.max(ConversationMessage.sequence_no)).where(
                                ConversationMessage.conversation_id == conversation.id)
                        )).scalar_one_or_none() or 0
                        message = ConversationMessage(
                            user_id=uid, conversation_id=conversation.id,
                            sequence_no=int(seq) + 1, role="user", content=user_text,
                            content_type="structured",
                            structured_content={"client_message_id": idempotency_key},
                        )
                        session.add(message)
                        conversation.last_message_at = now
                        await session.flush()

                        run = AgentRun(
                            user_id=uid, conversation_id=conversation.id,
                            trigger_message_id=message.id,
                            device_id=_uid(device_id) if device_id else None,
                            status="queued", prompt_version=prompt_version,
                            provider_name=provider_name, model_name=model_name,
                        )
                        session.add(run)
                        await session.flush()

                        session.add(AgentRunEvent(
                            user_id=uid, run_id=run.id, sequence_no=1,
                            event_type="run.accepted", payload={"status": "queued"},
                        ))
                        session.add(OutboxEvent(
                            user_id=uid, aggregate_type="agent_run", aggregate_id=run.id,
                            event_type="run.accepted",
                            payload={
                                "run_id": str(run.id),
                                "conversation_id": str(conversation.id),
                                "user_message_id": str(message.id),
                                "status": "queued",
                                "event_type": "run.accepted",
                            },
                            status="pending", attempts=0,
                        ))
                        run_dict = _dict(run)
                        accepted = self._accepted_reference(
                            run=run_dict, user_message_id=str(message.id))
                        await session.flush()
                        idem_record.status = "completed"
                        idem_record.response_reference = accepted
                        await session.commit()
                        return accepted, True
                    except Exception:
                        await session.rollback()
                        raise
            except IntegrityError as exc:
                last_error = exc
                record = await self._load_idempotency_record(
                    user_id=user_id, operation_scope=operation_scope,
                    idempotency_key=idempotency_key,
                )
                if record is not None:
                    return self._replay_record(record, request_hash)
                await asyncio.sleep(0.01 * (attempt + 1))
            except OperationalError as exc:
                last_error = exc
                if "locked" not in str(exc).lower() or attempt == 7:
                    raise
                await asyncio.sleep(0.01 * (attempt + 1))
        if last_error is not None:
            raise last_error
        raise RuntimeError("accept_run: idempotency contention")

    async def get_run(self, run_id: str, *, user_id: str | None = None) -> dict | None:
        async with self._factory() as session:
            row = await session.get(AgentRun, _uid(run_id))
            if row is None or (user_id is not None and str(row.user_id) != str(_uid(user_id))):
                return None
            return _dict(row)

    async def get_run_by_trigger(self, *, user_id: str, trigger_message_id: str) -> dict | None:
        async with self._factory() as session:
            row = (await session.execute(
                select(AgentRun).where(
                    AgentRun.user_id == _uid(user_id),
                    AgentRun.trigger_message_id == _uid(trigger_message_id),
                )
            )).scalars().first()
            return _dict(row) if row else None

    async def get_run_by_client_key(self, *, user_id: str, client_message_id: str) -> dict | None:
        """User-scoped idempotency lookup for run creation.

        The client key lives in the trigger message's structured_content
        (no run column exists in the canonical schema); scan the user's
        recent user messages newest-first and resolve via trigger link.
        """
        async with self._factory() as session:
            rows = (await session.execute(
                select(ConversationMessage).where(
                    ConversationMessage.user_id == _uid(user_id),
                    ConversationMessage.role == "user",
                ).order_by(ConversationMessage.created_at.desc(),
                           ConversationMessage.id.desc()).limit(100)
            )).scalars().all()
            trigger_id: str | None = None
            for row in rows:
                structured = row.structured_content or {}
                if structured.get("client_message_id") == client_message_id:
                    trigger_id = str(row.id)
                    break
            if trigger_id is None:
                return None
            run_row = (await session.execute(
                select(AgentRun).where(
                    AgentRun.user_id == _uid(user_id),
                    AgentRun.trigger_message_id == _uid(trigger_id),
                )
            )).scalars().first()
            return _dict(run_row) if run_row else None

    async def cas_run_status(self, run_id: str, *, expected: set[str], new_status: str,
                             fields: dict | None = None) -> bool:
        """Atomic status transition; returns True iff exactly one row moved."""
        values = {"status": new_status, "updated_at": _now()}
        if fields:
            values.update(fields)
        async with self._factory() as session:
            result = await session.execute(
                update(AgentRun).where(AgentRun.id == _uid(run_id), AgentRun.status.in_(sorted(expected)))
                .values(**values)
            )
            await session.commit()
            return result.rowcount == 1

    # -- durable events ------------------------------------------------------
    async def append_event(self, *, user_id: str, run_id: str, event_type: str, payload: dict) -> dict:
        uid, rid = _uid(user_id), _uid(run_id)
        for _ in range(10):
            try:
                async with self._factory() as session:
                    seq = (await session.execute(
                        select(func.max(AgentRunEvent.sequence_no)).where(AgentRunEvent.run_id == rid)
                    )).scalar_one_or_none() or 0
                    row = AgentRunEvent(user_id=uid, run_id=rid, sequence_no=int(seq) + 1,
                                        event_type=event_type, payload=payload)
                    session.add(row)
                    await session.commit()
                    await session.refresh(row)
                    return _dict(row)
            except IntegrityError:
                continue
        raise RuntimeError("append_event: sequence contention")

    async def list_events(self, *, user_id: str, run_id: str, after_sequence: int = 0, limit: int = 200) -> list[dict]:
        async with self._factory() as session:
            rows = (await session.execute(
                select(AgentRunEvent).where(
                    AgentRunEvent.user_id == _uid(user_id),
                    AgentRunEvent.run_id == _uid(run_id),
                    AgentRunEvent.sequence_no > after_sequence,
                ).order_by(AgentRunEvent.sequence_no).limit(limit)
            )).scalars().all()
            return [_dict(r) for r in rows]

    async def get_event(self, event_id: str) -> dict | None:
        try:
            eid = _uid(event_id)
        except Exception:
            return None
        async with self._factory() as session:
            row = await session.get(AgentRunEvent, eid)
            return _dict(row) if row else None

    # -- invocations & attempts ---------------------------------------------
    async def create_invocation(self, *, user_id: str, run_id: str, tool_name: str, tool_version: str,
                                execution_target: str, risk_level: str, input_schema_version: str,
                                input_hash: str, input_payload: dict | None,
                                idempotency_key: str | None = None) -> dict:
        async with self._factory() as session:
            row = ToolInvocation(
                user_id=_uid(user_id), run_id=_uid(run_id), tool_name=tool_name,
                tool_version=tool_version, execution_target=execution_target,
                risk_level=risk_level, input_schema_version=input_schema_version,
                input_hash=input_hash, input_payload=input_payload,
                idempotency_key=idempotency_key, status="queued",
            )
            session.add(row)
            await session.commit()
            await session.refresh(row)
            return _dict(row)

    async def get_device(self, *, user_id: str, device_id: str) -> dict | None:
        """Return an ownership-scoped device snapshot for delivery checks."""
        try:
            did = _uid(device_id)
            uid = _uid(user_id)
        except (ValueError, AttributeError):
            return None
        async with self._factory() as session:
            row = (await session.execute(
                select(Device).where(Device.id == did, Device.user_id == uid)
            )).scalars().first()
            return _dict(row) if row else None

    async def claim_device_invocations(
        self, *, user_id: str, device_id: str, limit: int = 20,
        lease_seconds: int = 30,
    ) -> list[dict]:
        """Atomically claim currently deliverable Android invocations.

        The claim is a lease, not an execution status. A crashed receiver can
        therefore be redelivered after the lease expires, while a successful
        acknowledgement removes the action from subsequent polls.
        """
        uid, did = _uid(user_id), _uid(device_id)
        now = _now()
        lease_until = now + timedelta(seconds=max(1, lease_seconds))
        claimed: list[dict] = []
        async with self._factory() as session:
            device = (await session.execute(
                select(Device).where(Device.id == did, Device.user_id == uid)
            )).scalars().first()
            if device is None or device.status != "active" or device.platform != "android":
                return []
            rows = (await session.execute(
                select(ToolInvocation).join(
                    AgentRun, and_(AgentRun.id == ToolInvocation.run_id, AgentRun.user_id == uid)
                ).where(
                    ToolInvocation.user_id == uid,
                    ToolInvocation.execution_target == "android",
                    ToolInvocation.status == "dispatched",
                    AgentRun.device_id == did,
                    AgentRun.status == "awaiting_device",
                    ToolInvocation.device_action_expires_at.is_not(None),
                    ToolInvocation.device_action_expires_at > now,
                    ToolInvocation.delivery_acknowledged_at.is_(None),
                    or_(ToolInvocation.delivery_claim_id.is_(None),
                        ToolInvocation.delivery_claim_expires_at <= now),
                ).order_by(ToolInvocation.created_at).limit(max(1, min(limit, 100)))
            )).scalars().all()
            for row in rows:
                claim_id = uuid.uuid4().hex
                result = await session.execute(
                    update(ToolInvocation).where(
                        ToolInvocation.id == row.id,
                        ToolInvocation.status == "dispatched",
                        ToolInvocation.delivery_acknowledged_at.is_(None),
                        or_(ToolInvocation.delivery_claim_id.is_(None),
                            ToolInvocation.delivery_claim_expires_at <= now),
                    ).values(
                        delivery_claim_id=claim_id, delivery_claimed_at=now,
                        delivery_claim_expires_at=lease_until, updated_at=now,
                    )
                )
                if result.rowcount != 1:
                    continue
                await session.refresh(row)
                claimed.append(_dict(row))
            await session.commit()
        return claimed

    async def expire_device_invocations(self, *, user_id: str, device_id: str) -> list[dict]:
        """Fail expired queued device actions without executing them."""
        uid, did = _uid(user_id), _uid(device_id)
        now = _now()
        expired: list[dict] = []
        async with self._factory() as session:
            rows = (await session.execute(
                select(ToolInvocation).join(
                    AgentRun, and_(AgentRun.id == ToolInvocation.run_id, AgentRun.user_id == uid)
                ).where(
                    ToolInvocation.user_id == uid, ToolInvocation.status == "dispatched",
                    ToolInvocation.device_action_expires_at.is_not(None),
                    ToolInvocation.device_action_expires_at <= now,
                    AgentRun.device_id == did, AgentRun.status == "awaiting_device",
                )
            )).scalars().all()
            for row in rows:
                changed = await session.execute(
                    update(ToolInvocation).where(
                        ToolInvocation.id == row.id, ToolInvocation.status == "dispatched"
                    ).values(
                        status="failed", finished_at=now, error_code="DEVICE_ACTION_EXPIRED",
                        delivery_claim_expires_at=None, updated_at=now,
                    )
                )
                if changed.rowcount == 1:
                    expired.append(_dict(row))
            await session.commit()
        return expired

    async def acknowledge_device_invocation(
        self, *, user_id: str, device_id: str, invocation_id: str,
        claim_id: str,
    ) -> bool:
        """Acknowledge one claimed action, idempotently and ownership-scoped.

        A client may retry after the successful ACK response was lost. The
        exact claim and device ownership make replay safe; a different claim
        or device is rejected.
        """
        uid, did, iid = _uid(user_id), _uid(device_id), _uid(invocation_id)
        now = _now()
        async with self._factory() as session:
            ownership = exists(select(1).where(
                AgentRun.id == ToolInvocation.run_id,
                AgentRun.user_id == uid,
                AgentRun.device_id == did,
            ))
            row = (await session.execute(
                select(ToolInvocation).where(
                    ToolInvocation.id == iid,
                    ToolInvocation.user_id == uid,
                    ToolInvocation.delivery_claim_id == claim_id,
                    ownership,
                )
            )).scalars().first()
            if row is None:
                return False
            # Safe replay of the same ACK after a lost response.
            if row.delivery_acknowledged_at is not None:
                return True
            def _is_after_now(value) -> bool:
                if value is None:
                    return False
                # SQLite test databases may return timezone-naive values even
                # though production PostgreSQL uses timezone-aware columns.
                if value.tzinfo is None:
                    value = value.replace(tzinfo=now.tzinfo)
                return value > now

            valid_claim = (
                (row.status == "dispatched"
                 and _is_after_now(row.device_action_expires_at)
                 and _is_after_now(row.delivery_claim_expires_at))
                or row.status in {"succeeded", "failed"}
            )
            if not valid_claim:
                return False
            result = await session.execute(
                update(ToolInvocation).where(
                    ToolInvocation.id == iid,
                    ToolInvocation.user_id == uid,
                    ToolInvocation.delivery_claim_id == claim_id,
                    ToolInvocation.delivery_acknowledged_at.is_(None),
                ).values(delivery_acknowledged_at=now, updated_at=now)
            )
            await session.commit()
            return result.rowcount == 1

    async def get_invocation(self, invocation_id: str, *, user_id: str | None = None) -> dict | None:
        try:
            iid = _uid(invocation_id)
            uid = _uid(user_id) if user_id is not None else None
        except (ValueError, AttributeError):
            return None
        async with self._factory() as session:
            row = await session.get(ToolInvocation, iid)
            if row is None or (uid is not None and str(row.user_id) != str(uid)):
                return None
            return _dict(row)

    async def list_invocations_for_run(self, *, user_id: str, run_id: str) -> list[dict]:
        async with self._factory() as session:
            rows = (await session.execute(
                select(ToolInvocation).where(
                    ToolInvocation.user_id == _uid(user_id),
                    ToolInvocation.run_id == _uid(run_id),
                ).order_by(ToolInvocation.created_at)
            )).scalars().all()
            return [_dict(r) for r in rows]

    async def get_invocation_by_idempotency(self, *, user_id: str, idempotency_key: str) -> dict | None:
        async with self._factory() as session:
            row = (await session.execute(
                select(ToolInvocation).where(
                    ToolInvocation.user_id == _uid(user_id),
                    ToolInvocation.idempotency_key == idempotency_key,
                )
            )).scalars().first()
            return _dict(row) if row else None

    async def cas_invocation_status(self, invocation_id: str, *, expected: set[str], new_status: str,
                                    fields: dict | None = None) -> bool:
        values = {"status": new_status, "updated_at": _now()}
        if fields:
            values.update(fields)
        async with self._factory() as session:
            result = await session.execute(
                update(ToolInvocation).where(
                    ToolInvocation.id == _uid(invocation_id), ToolInvocation.status.in_(sorted(expected)))
                .values(**values)
            )
            await session.commit()
            return result.rowcount == 1

    async def create_attempt(self, *, user_id: str, invocation_id: str, attempt_no: int,
                             executor_id: str | None, outcome: str = "started",
                             metadata: dict | None = None) -> dict:
        async with self._factory() as session:
            row = ToolExecutionAttempt(
                user_id=_uid(user_id), invocation_id=_uid(invocation_id), attempt_no=attempt_no,
                executor_id=executor_id, outcome=outcome, attempt_metadata=metadata,
                finished_at=None if outcome == "started" else _now(),
            )
            session.add(row)
            await session.commit()
            await session.refresh(row)
            return _dict(row)

    async def finish_attempt(self, attempt_id: str, *, outcome: str, error_code: str | None = None,
                             safe_error: str | None = None) -> bool:
        async with self._factory() as session:
            result = await session.execute(
                update(ToolExecutionAttempt).where(ToolExecutionAttempt.id == _uid(attempt_id))
                .values(outcome=outcome, finished_at=_now(), error_code=error_code, safe_error=safe_error)
            )
            await session.commit()
            return result.rowcount == 1

    async def list_attempts(self, *, user_id: str, invocation_id: str) -> list[dict]:
        async with self._factory() as session:
            rows = (await session.execute(
                select(ToolExecutionAttempt).where(
                    ToolExecutionAttempt.user_id == _uid(user_id),
                    ToolExecutionAttempt.invocation_id == _uid(invocation_id),
                ).order_by(ToolExecutionAttempt.attempt_no)
            )).scalars().all()
            return [_dict(r) for r in rows]

    async def next_attempt_no(self, *, invocation_id: str) -> int:
        async with self._factory() as session:
            current = (await session.execute(
                select(func.max(ToolExecutionAttempt.attempt_no)).where(
                    ToolExecutionAttempt.invocation_id == _uid(invocation_id))
            )).scalar_one_or_none() or 0
            return int(current) + 1

    # -- confirmations ---------------------------------------------------------
    async def create_confirmation(self, *, user_id: str, invocation_id: str, token_hash: str,
                                  requested_action_summary: str, bound_input_hash: str,
                                  expires_at: datetime) -> dict:
        async with self._factory() as session:
            row = PendingConfirmation(
                user_id=_uid(user_id), invocation_id=_uid(invocation_id),
                confirmation_token_hash=token_hash, status="pending",
                requested_action_summary=requested_action_summary,
                bound_input_hash=bound_input_hash, expires_at=expires_at,
            )
            session.add(row)
            await session.commit()
            await session.refresh(row)
            return _dict(row)

    async def get_confirmation(self, confirmation_id: str, *, user_id: str | None = None) -> dict | None:
        try:
            cid = _uid(confirmation_id)
            uid = _uid(user_id) if user_id is not None else None
        except (ValueError, AttributeError):
            return None
        async with self._factory() as session:
            row = await session.get(PendingConfirmation, cid)
            if row is None or (uid is not None and str(row.user_id) != str(uid)):
                return None
            return _dict(row)

    async def get_confirmation_by_invocation(self, invocation_id: str, *,
                                             user_id: str | None = None) -> dict | None:
        async with self._factory() as session:
            row = (await session.execute(
                select(PendingConfirmation).where(PendingConfirmation.invocation_id == _uid(invocation_id))
            )).scalars().first()
            if row is None or (user_id is not None and str(row.user_id) != str(_uid(user_id))):
                return None
            return _dict(row)

    async def cas_confirmation_status(self, confirmation_id: str, *, expected: set[str], new_status: str,
                                      responded_at: datetime | None = None) -> bool:
        values = {"status": new_status}
        if responded_at is not None:
            values["responded_at"] = responded_at
        async with self._factory() as session:
            result = await session.execute(
                update(PendingConfirmation).where(
                    PendingConfirmation.id == _uid(confirmation_id),
                    PendingConfirmation.status.in_(sorted(expected)),
                ).values(**values)
            )
            await session.commit()
            return result.rowcount == 1

    async def expire_confirmation_if_due(self, confirmation_id: str, *, now: datetime) -> bool:
        async with self._factory() as session:
            result = await session.execute(
                update(PendingConfirmation).where(
                    PendingConfirmation.id == _uid(confirmation_id),
                    PendingConfirmation.status == "pending",
                    PendingConfirmation.expires_at <= now,
                ).values(status="expired")
            )
            await session.commit()
            return result.rowcount == 1

    async def cas_rotate_confirmation_token(
        self,
        confirmation_id: str,
        *,
        new_token_hash: str,
        now: datetime,
        user_id: str | None = None,
        invocation_id: str | None = None,
    ) -> bool:
        """Atomically replace a still-pending, unexpired confirmation's token hash.

        The ``status = pending`` and ``expires_at > now`` guards make rotation
        race-safe: an expired or already-consumed confirmation can never be
        re-armed, and concurrent rotations serialize on the single-row UPDATE
        (the last committed hash wins; earlier returned tokens fail closed).
        When ``user_id`` and/or ``invocation_id`` are provided they are
        enforced in the same UPDATE predicate as defense-in-depth.
        """
        try:
            cid = _uid(confirmation_id)
            uid = _uid(user_id) if user_id is not None else None
            iid = _uid(invocation_id) if invocation_id is not None else None
        except (ValueError, AttributeError):
            return False
        conditions = [
            PendingConfirmation.id == cid,
            PendingConfirmation.status == "pending",
            PendingConfirmation.expires_at > now,
        ]
        if uid is not None:
            conditions.append(PendingConfirmation.user_id == uid)
        if iid is not None:
            conditions.append(PendingConfirmation.invocation_id == iid)
        async with self._factory() as session:
            result = await session.execute(
                update(PendingConfirmation)
                .where(*conditions)
                .values(confirmation_token_hash=new_token_hash)
            )
            await session.commit()
            return result.rowcount == 1

    async def cas_decision_atomic(
        self,
        confirmation_id: str,
        *,
        user_id: str,
        invocation_id: str,
        expected_token_hash: str,
        expected_bound_input_hash: str,
        new_status: str,
        now: datetime,
        require_invocation_status: str | None = None,
    ) -> bool:
        """Atomically decide a pending confirmation in a single conditional UPDATE.

        All validation predicates — ownership, invocation binding, pending
        status, token hash, bound input hash, and expiry — are evaluated
        inside the same database statement as the status transition. When
        ``require_invocation_status`` is provided, the correlated EXISTS check
        also ensures the bound invocation is still in that status before the
        confirmation is consumed.

        Preconditions encoded in the WHERE clause (all must hold simultaneously):
        - ``id = confirmation_id``           — correct confirmation row
        - ``user_id = user_id``              — ownership (same guard as get_confirmation)
        - ``invocation_id = invocation_id``  — confirmation is bound to this exact invocation
        - ``status = 'pending'``             — not yet consumed, expired, rejected, or cancelled
        - ``confirmation_token_hash = expected_token_hash`` — presented token still current
        - ``bound_input_hash = expected_bound_input_hash``  — input hash matches binding
        - ``expires_at > now``               — not expired
        - optional ``EXISTS`` on ``tool_invocations.status``

        Returns True iff exactly one row was updated (decision committed).
        Returns False on any predicate mismatch — including a cross-invocation
        attempt, a rotated token, a consumed confirmation, an expired
        confirmation, or an ownership violation — without distinguishing the
        specific cause (fail-closed).
        """
        if new_status not in ("approved", "rejected"):
            raise ValueError(f"Unsupported confirmation decision status: {new_status!r}")
        try:
            cid = _uid(confirmation_id)
            uid = _uid(user_id)
            iid = _uid(invocation_id)
        except (ValueError, AttributeError):
            return False
        conditions = [
            PendingConfirmation.id == cid,
            PendingConfirmation.user_id == uid,
            PendingConfirmation.invocation_id == iid,
            PendingConfirmation.status == "pending",
            PendingConfirmation.confirmation_token_hash == expected_token_hash,
            PendingConfirmation.bound_input_hash == expected_bound_input_hash,
            PendingConfirmation.expires_at > now,
        ]
        if require_invocation_status is not None:
            conditions.append(
                exists(
                    select(1).where(
                        ToolInvocation.id == PendingConfirmation.invocation_id,
                        ToolInvocation.user_id == PendingConfirmation.user_id,
                        ToolInvocation.status == require_invocation_status,
                    )
                )
            )
        values: dict = {"status": new_status, "responded_at": now}
        async with self._factory() as session:
            result = await session.execute(
                update(PendingConfirmation).where(*conditions).values(**values)
            )
            await session.commit()
            return result.rowcount == 1

    # -- standing grants (interface only; no seeded grants) ---------------------
    async def has_standing_grant(self, *, user_id: str, device_id: str | None,
                                 tool_name: str, tool_version: str, now: datetime) -> bool:
        async with self._factory() as session:
            rows = (await session.execute(
                select(ToolGrant).where(
                    ToolGrant.user_id == _uid(user_id),
                    ToolGrant.tool_name == tool_name,
                    ToolGrant.status == "active",
                )
            )).scalars().all()
            for grant in rows:
                if grant.tool_version_scope is not None and grant.tool_version_scope != tool_version:
                    continue
                if grant.device_id is not None and (device_id is None or str(grant.device_id) != str(device_id)):
                    continue
                if grant.expires_at is not None:
                    exp = grant.expires_at
                    if exp.tzinfo is None:
                        exp = exp.replace(tzinfo=timezone.utc)
                    if exp <= now:
                        continue
                if grant.revoked_at is not None:
                    continue
                return True
            return False


class SqlAlchemyGrantChecker:
    """GrantChecker backed by tool_grants rows. The table ships empty and
    no grant policy/list is invented here (B-10 remains the blocker)."""

    def __init__(self, repository: SqlAlchemyAgentRepository):
        self._repo = repository

    async def has_standing_grant(self, *, user_id: str, device_id: str | None,
                                 tool_name: str, tool_version: str) -> bool:
        return await self._repo.has_standing_grant(
            user_id=user_id, device_id=device_id, tool_name=tool_name,
            tool_version=tool_version, now=_now(),
        )
