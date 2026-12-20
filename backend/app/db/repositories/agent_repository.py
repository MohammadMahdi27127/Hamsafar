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

import uuid
from collections.abc import Callable
from datetime import datetime, timezone

from sqlalchemy import func, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import NotFoundAppError
from app.db.models.agent import (
    AgentRun,
    AgentRunEvent,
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

SessionFactory = Callable[[], AsyncSession]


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

    async def get_invocation(self, invocation_id: str, *, user_id: str | None = None) -> dict | None:
        async with self._factory() as session:
            row = await session.get(ToolInvocation, _uid(invocation_id))
            if row is None or (user_id is not None and str(row.user_id) != str(_uid(user_id))):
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
        async with self._factory() as session:
            row = await session.get(PendingConfirmation, _uid(confirmation_id))
            if row is None or (user_id is not None and str(row.user_id) != str(_uid(user_id))):
                return None
            return _dict(row)

    async def get_confirmation_by_invocation(self, invocation_id: str) -> dict | None:
        async with self._factory() as session:
            row = (await session.execute(
                select(PendingConfirmation).where(PendingConfirmation.invocation_id == _uid(invocation_id))
            )).scalars().first()
            return _dict(row) if row else None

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
