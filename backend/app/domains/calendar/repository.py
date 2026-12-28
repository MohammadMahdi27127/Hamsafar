"""Calendar persistence helpers (Phase 6). Session-level only; every
helper is user-scoped (ownership boundary) and the caller owns the
transaction. No Google API call ever happens inside these helpers."""
from __future__ import annotations

import uuid

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.calendar import CalendarConnection, CalendarSyncRecord, CalendarSyncState


def _uid(value: str | uuid.UUID) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))


async def get_connection(session: AsyncSession, user_id, connection_id) -> CalendarConnection | None:
    try:
        cid = _uid(connection_id)
        uid = _uid(user_id)
    except (ValueError, AttributeError, TypeError):
        return None
    result = await session.execute(select(CalendarConnection).where(
        CalendarConnection.id == cid,
        CalendarConnection.user_id == uid,
    ).execution_options(populate_existing=True))
    return result.scalar_one_or_none()


async def list_connections(session: AsyncSession, user_id) -> list[CalendarConnection]:
    result = await session.execute(select(CalendarConnection).where(
        CalendarConnection.user_id == _uid(user_id),
    ).order_by(CalendarConnection.created_at))
    return list(result.scalars().all())


async def find_connection_by_account(session: AsyncSession, user_id, provider_account_id: str,
                                     ) -> CalendarConnection | None:
    result = await session.execute(select(CalendarConnection).where(
        CalendarConnection.user_id == _uid(user_id),
        CalendarConnection.provider == "google",
        CalendarConnection.provider_account_id == provider_account_id,
        CalendarConnection.status != "revoked",
    ).execution_options(populate_existing=True))
    return result.scalar_one_or_none()


async def get_sync_state(session: AsyncSession, user_id, connection_id, calendar_id: str,
                         ) -> CalendarSyncState | None:
    result = await session.execute(select(CalendarSyncState).where(
        CalendarSyncState.user_id == _uid(user_id),
        CalendarSyncState.connection_id == _uid(connection_id),
        CalendarSyncState.calendar_id == calendar_id,
    ).execution_options(populate_existing=True))
    return result.scalar_one_or_none()


async def ensure_sync_state(session: AsyncSession, user_id, connection_id, calendar_id: str,
                            ) -> CalendarSyncState:
    state = await get_sync_state(session, user_id, connection_id, calendar_id)
    if state is None:
        state = CalendarSyncState(
            user_id=_uid(user_id), connection_id=_uid(connection_id), calendar_id=calendar_id,
            status="idle")
        session.add(state)
        await session.flush()
    return state


async def get_record_by_remote(session: AsyncSession, user_id, connection_id, remote_event_id: str,
                               ) -> CalendarSyncRecord | None:
    result = await session.execute(select(CalendarSyncRecord).where(
        CalendarSyncRecord.user_id == _uid(user_id),
        CalendarSyncRecord.connection_id == _uid(connection_id),
        CalendarSyncRecord.remote_event_id == remote_event_id,
    ).execution_options(populate_existing=True))
    return result.scalar_one_or_none()


async def get_record_by_task(session: AsyncSession, user_id, connection_id, task_id,
                             ) -> CalendarSyncRecord | None:
    result = await session.execute(select(CalendarSyncRecord).where(
        CalendarSyncRecord.user_id == _uid(user_id),
        CalendarSyncRecord.connection_id == _uid(connection_id),
        CalendarSyncRecord.task_id == _uid(task_id),
    ).execution_options(populate_existing=True))
    return result.scalar_one_or_none()


async def get_record(session: AsyncSession, user_id, connection_id, record_id) -> CalendarSyncRecord | None:
    result = await session.execute(select(CalendarSyncRecord).where(
        CalendarSyncRecord.id == _uid(record_id),
        CalendarSyncRecord.user_id == _uid(user_id),
        CalendarSyncRecord.connection_id == _uid(connection_id),
    ).execution_options(populate_existing=True))
    return result.scalar_one_or_none()


async def list_records(session: AsyncSession, user_id, connection_id,
                       *, status: str | None = None, limit: int = 200) -> list[CalendarSyncRecord]:
    stmt = select(CalendarSyncRecord).where(
        CalendarSyncRecord.user_id == _uid(user_id),
        CalendarSyncRecord.connection_id == _uid(connection_id),
    )
    if status:
        stmt = stmt.where(CalendarSyncRecord.status == status)
    result = await session.execute(stmt.order_by(CalendarSyncRecord.updated_at.desc()).limit(limit))
    return list(result.scalars().all())
