"""Planner repository: session-scoped queries + sync change appends.

Stateless helpers taking an ``AsyncSession``; the service owns
transaction boundaries. Every read/write is user-scoped — ownership
is enforced here, never by trusting a caller-supplied user_id beyond
the authenticated identity the endpoint resolved.
"""
from __future__ import annotations

import uuid

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.planner import (
    PlanningProposal,
    PlanningProposalItem,
    SyncChange,
    Task,
    TaskReminder,
)


def _uid(value: str | uuid.UUID) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))


async def append_change(session: AsyncSession, *, user_id, entity_type: str, entity_id,
                        entity_version: int, operation: str, payload: dict | None) -> SyncChange:
    """Append one change-log row. ``change_seq`` is DB-generated
    (PostgreSQL IDENTITY, canonical; SQLite test/dev emulation in the
    model listener) — never assigned by application code, so concurrent
    writers cannot collide and rollback only leaves harmless gaps."""
    change = SyncChange(
        user_id=_uid(user_id),
        entity_type=entity_type, entity_id=_uid(entity_id),
        entity_version=int(entity_version), operation=operation, payload=payload)
    session.add(change)
    await session.flush()
    await session.refresh(change)  # pick up the DB-generated change_seq
    return change


async def get_proposal(session: AsyncSession, user_id, proposal_id) -> PlanningProposal | None:
    result = await session.execute(select(PlanningProposal).where(
        PlanningProposal.id == _uid(proposal_id), PlanningProposal.user_id == _uid(user_id))
        .execution_options(populate_existing=True))
    return result.scalar_one_or_none()


async def list_proposal_items(session: AsyncSession, user_id, proposal_id) -> list[PlanningProposalItem]:
    result = await session.execute(select(PlanningProposalItem).where(
        PlanningProposalItem.user_id == _uid(user_id),
        PlanningProposalItem.proposal_id == _uid(proposal_id),
    ).order_by(PlanningProposalItem.position))
    return list(result.scalars().all())


async def get_task(session: AsyncSession, user_id, task_id, *, include_deleted: bool = False) -> Task | None:
    stmt = select(Task).where(Task.id == _uid(task_id), Task.user_id == _uid(user_id))
    if not include_deleted:
        stmt = stmt.where(Task.deleted_at.is_(None))
    result = await session.execute(stmt.execution_options(populate_existing=True))
    return result.scalar_one_or_none()


async def get_reminder(session: AsyncSession, user_id, reminder_id) -> TaskReminder | None:
    result = await session.execute(select(TaskReminder).where(
        TaskReminder.id == _uid(reminder_id), TaskReminder.user_id == _uid(user_id)))
    return result.scalar_one_or_none()


async def tasks_for_proposal(session: AsyncSession, user_id, proposal_id) -> list[Task]:
    result = await session.execute(select(Task).where(
        Task.user_id == _uid(user_id),
        Task.source_type == "agent_proposal",
    ).order_by(Task.created_at, Task.id))
    return [t for t in result.scalars().all()
            if isinstance(t.source_reference, dict) and t.source_reference.get("proposal_id") == str(proposal_id)]


async def cas_proposal_status(session: AsyncSession, *, user_id, proposal_id,
                              expected_version: int, from_statuses: tuple[str, ...],
                              to_status: str, extra_fields: dict) -> int:
    """Version+status CAS. Returns rowcount (1 = this caller won)."""
    result = await session.execute(
        update(PlanningProposal)
        .where(PlanningProposal.id == _uid(proposal_id),
               PlanningProposal.user_id == _uid(user_id),
               PlanningProposal.version == int(expected_version),
               PlanningProposal.status.in_(from_statuses))
        .values(status=to_status, version=PlanningProposal.version + 1, **extra_fields)
        .execution_options(synchronize_session=False))
    return int(result.rowcount or 0)


async def cas_entity_version(session: AsyncSession, model, *, user_id, entity_id,
                             expected_version: int, fields: dict) -> int:
    result = await session.execute(
        update(model)
        .where(model.id == _uid(entity_id), model.user_id == _uid(user_id),
               model.version == int(expected_version))
        .values(version=model.version + 1, **fields)
        .execution_options(synchronize_session=False))
    return int(result.rowcount or 0)
