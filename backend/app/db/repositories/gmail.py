"""Gmail repository layer (Phase 6).

Thin wrappers around session_factory for Gmail connection and sync-state
queries. All queries scope by ``user_id`` so cross-user access is
impossible at the repository level.
"""
from __future__ import annotations

import uuid
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.gmail import GmailConnection, GmailSyncState


async def get_connection(session: AsyncSession, user_id: uuid.UUID, connection_id: str | uuid.UUID):
    try:
        uid = _uid(user_id)
        cid = _uid(connection_id)
    except (ValueError, AttributeError, TypeError):
        return None
    stmt = select(GmailConnection).where(
        GmailConnection.user_id == uid,
        GmailConnection.id == cid)
    result = await session.execute(stmt)
    return result.scalars().first()


async def list_connections(session: AsyncSession, user_id: uuid.UUID) -> list[GmailConnection]:
    stmt = select(GmailConnection).where(
        GmailConnection.user_id == _uid(user_id)).order_by(
        GmailConnection.connected_at.desc())
    result = await session.execute(stmt)
    return list(result.scalars().all())


async def find_connection_by_account(session: AsyncSession, user_id: uuid.UUID,
                                     account_id: str) -> GmailConnection | None:
    """Look up an existing connection by the verified Google account subject
    so re-authorization updates the same row instead of creating duplicates."""
    stmt = select(GmailConnection).where(
        GmailConnection.user_id == _uid(user_id),
        GmailConnection.provider == "gmail",
        GmailConnection.provider_account_id == account_id)
    result = await session.execute(stmt)
    return result.scalars().first()


async def get_sync_state(session: AsyncSession, user_id: uuid.UUID,
                         connection_id: str | uuid.UUID,
                         calendar_id: str) -> GmailSyncState | None:
    stmt = select(GmailSyncState).where(
        GmailSyncState.user_id == _uid(user_id),
        GmailSyncState.connection_id == _uid(connection_id),
        GmailSyncState.calendar_id == calendar_id)
    result = await session.execute(stmt)
    return result.scalars().first()


async def upsert_sync_state(session: AsyncSession, user_id: uuid.UUID,
                            connection_id: str | uuid.UUID,
                            calendar_id: str, status: str,
                            last_error_code: str | None = None,
                            last_synced_at=None) -> GmailSyncState:
    state = await get_sync_state(session, user_id, connection_id, calendar_id)
    now = None
    from datetime import datetime, timezone
    now = datetime.now(timezone.utc)
    if state is None:
        state = GmailSyncState(
            id=uuid.uuid4(), user_id=_uid(user_id),
            connection_id=_uid(connection_id), calendar_id=calendar_id,
            status=status, last_error_code=last_error_code,
            last_synced_at=last_synced_at or now)
        session.add(state)
    else:
        state.status = status
        state.last_error_code = last_error_code
        state.last_synced_at = last_synced_at or now
        state.updated_at = now
    await session.flush()
    await session.refresh(state)
    return state


def _uid(value) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))
