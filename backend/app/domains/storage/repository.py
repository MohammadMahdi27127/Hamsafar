"""Storage domain repository (Phase 4).

Repository methods only build/execute SQL through the provided AsyncSession.
All queries are scoped by user_id (tenant isolation). Transaction
boundaries stay in the domain service.
"""
from __future__ import annotations

from datetime import datetime, timezone
from typing import Optional

import uuid
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.storage import (
    StorageObject,
    StorageQuota,
    StorageReservation,
)


def _iso(value: datetime | None) -> str | None:
    if value is None:
        return None
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc).isoformat()
    return value.isoformat()


class StorageRepository:
    """Repository for storage objects, quotas and reservations."""

    def __init__(self, session: AsyncSession):
        self._session = session

    # -- storage objects ----------------------------------------------------
    async def get_object(self, user_id: uuid.UUID, object_key: str) -> StorageObject | None:
        result = await self._session.execute(
            select(StorageObject).where(
                StorageObject.user_id == user_id,
                StorageObject.object_key == object_key,
            )
        )
        return result.scalar_one_or_none()

    async def get_object_by_id(self, user_id: uuid.UUID, object_id: uuid.UUID) -> StorageObject | None:
        result = await self._session.execute(
            select(StorageObject).where(
                StorageObject.user_id == user_id,
                StorageObject.id == object_id,
            )
        )
        return result.scalar_one_or_none()

    async def create_object(
        self,
        *,
        user_id: uuid.UUID,
        object_key: str,
        original_name: str | None = None,
        mime_type: str | None = None,
        size_bytes: int,
        checksum_sha256: str | None = None,
        status: str = "active",
    ) -> StorageObject:
        obj = StorageObject(
            user_id=user_id,
            object_key=object_key,
            original_name=original_name,
            mime_type=mime_type,
            size_bytes=size_bytes,
            checksum_sha256=checksum_sha256,
            status=status,
        )
        self._session.add(obj)
        await self._session.flush()
        return obj

    async def update_object(self, obj: StorageObject, **kwargs) -> StorageObject:
        for field, value in kwargs.items():
            if hasattr(obj, field):
                setattr(obj, field, value)
        await self._session.flush()
        return obj

    async def delete_object(self, obj: StorageObject) -> None:
        obj.deleted_at = datetime.now(timezone.utc)
        obj.status = "deleted"
        await self._session.flush()

    async def list_objects(self, user_id: uuid.UUID, limit: int = 100, offset: int = 0):
        result = await self._session.execute(
            select(StorageObject)
            .where(StorageObject.user_id == user_id)
            .order_by(StorageObject.created_at.desc())
            .offset(offset)
            .limit(limit)
        )
        rows = [
            {
                "id": str(r.id),
                "user_id": str(r.user_id),
                "object_key": r.object_key,
                "original_name": r.original_name,
                "mime_type": r.mime_type,
                "size_bytes": r.size_bytes,
                "checksum_sha256": r.checksum_sha256,
                "status": r.status,
                "created_at": _iso(r.created_at),
                "updated_at": _iso(r.updated_at),
                "deleted_at": _iso(r.deleted_at),
            }
            for r in result.scalars().all()
        ]
        return {
            "items": rows,
            "next_cursor": None,
            "has_more": False,
        }

    # -- quotas / reservations ---------------------------------------------
    async def get_quota(self, user_id: uuid.UUID) -> StorageQuota | None:
        result = await self._session.execute(
            select(StorageQuota).where(StorageQuota.user_id == user_id)
        )
        return result.scalar_one_or_none()
