"""Storage API endpoints (Phase 4)."""
from __future__ import annotations

import uuid
from datetime import datetime

from fastapi import APIRouter, Depends, Query, Response
from pydantic import BaseModel, ConfigDict, Field

from app.api.v1.deps import get_storage_service, get_db_session
from app.core.errors import NotFoundAppError, ValidationAppError
from app.core.security import require_authenticated_identity
from app.domains.storage.repository import StorageRepository


class _Body(BaseModel):
    model_config = ConfigDict(extra="forbid")


class CreateStorageObjectBody(_Body):
    object_key: str = Field(..., max_length=512)
    original_name: str | None = Field(default=None, max_length=255)
    mime_type: str | None = Field(default=None, max_length=160)
    size_bytes: int = Field(..., ge=0)
    checksum_sha256: str | None = Field(default=None, max_length=64)
    status: str = Field(default="active", max_length=20)


def _user_id(identity) -> str:
    return str(getattr(identity, "user_id"))


router = APIRouter(prefix="/storage", tags=["storage"])


@router.get("")
async def list_storage_objects(
    user_id: uuid.UUID,
    limit: int = Query(default=50, ge=1, le=200),
    offset: int = Query(default=0, ge=0),
    components=Depends(get_storage_service),
):
    repo = components["storage_repository"]
    result = await repo.list_objects(user_id, limit=limit, offset=offset)
    return {"items": result["items"], "next_cursor": None, "has_more": False}


@router.post("", status_code=201)
async def create_storage_object(
    body: CreateStorageObjectBody,
    identity=Depends(require_authenticated_identity),
    components=Depends(get_storage_service),
):
    user_id = _user_id(identity)
    repo = components["storage_repository"]
    obj = await repo.create_object(
        user_id=user_id,
        object_key=body.object_key,
        original_name=body.original_name,
        mime_type=body.mime_type,
        size_bytes=body.size_bytes,
        checksum_sha256=body.checksum_sha256,
        status=body.status,
    )
    return {"id": str(obj.id), "user_id": str(obj.user_id), "object_key": obj.object_key}
