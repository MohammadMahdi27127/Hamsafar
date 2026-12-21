"""Storage domain service (Phase 4)."""
from __future__ import annotations

import uuid
from datetime import datetime, timezone

from app.domains.storage.repository import StorageRepository
from app.core.errors import NotFoundAppError, ValidationAppError


class StorageService:
    """Service for storage object lifecycle and provider abstraction."""

    def __init__(self, repo: StorageRepository):
        self._repo = repo

    @staticmethod
    def _iso(value: datetime | None) -> str | None:
        if value is None:
            return None
        if value.tzinfo is None:
            return value.replace(tzinfo=timezone.utc).isoformat()
        return value.isoformat()

    async def get_object(self, user_id: uuid.UUID, object_key: str | None = None) -> dict:
        if object_key is not None:
            obj = await self._repo.get_object(user_id, object_key=object_key)
            if obj is None:
                raise NotFoundAppError("Storage object not found.")
            return {
                "id": str(obj.id),
                "user_id": str(obj.user_id),
                "object_key": obj.object_key,
                "original_name": obj.original_name,
                "mime_type": obj.mime_type,
                "size_bytes": obj.size_bytes,
                "checksum_sha256": obj.checksum_sha256,
                "status": obj.status,
                "created_at": self._iso(obj.created_at),
                "updated_at": self._iso(obj.updated_at),
                "deleted_at": self._iso(obj.deleted_at),
            }
        result = await self._repo.list_objects(user_id, limit=1, offset=0)
        items = result["items"]
        if not items:
            raise NotFoundAppError("Storage object not found.")
        return items[0]

    async def create_object(self, user_id: uuid.UUID, object_key: str, size_bytes: int,
                            original_name: str | None = None,
                            mime_type: str | None = None, checksum_sha256: str | None = None,
                            status: str = "active"):
        obj = await self._repo.create_object(
            user_id=user_id, object_key=object_key, original_name=original_name,
            mime_type=mime_type, size_bytes=size_bytes, checksum_sha256=checksum_sha256, status=status,
        )
        return {"id": str(obj.id), "user_id": str(obj.user_id), "object_key": obj.object_key}

    async def update_object(self, user_id: uuid.UUID, object_key: str, **kwargs):
        obj = await self._repo.get_object(user_id, object_key=object_key)
        if obj is None:
            raise NotFoundAppError("Storage object not found.")
        updated = await self._repo.update_object(obj, **kwargs)
        return {"id": str(updated.id)}

    async def delete_object(self, user_id: uuid.UUID, object_key: str | None = None) -> dict:
        obj = await self._repo.get_object(user_id, object_key=object_key)
        if obj is None:
            raise NotFoundAppError("Storage object not found.")
        await self._repo.delete_object(obj)
        return {"deleted": True}

    async def list_objects(self, user_id: uuid.UUID, limit: int = 100, offset: int = 0):
        result = await self._repo.list_objects(user_id, limit=limit, offset=offset)
        return result
