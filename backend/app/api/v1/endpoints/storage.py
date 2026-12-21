"""Storage API endpoints (Phase 4)."""
from __future__ import annotations

import uuid
from datetime import datetime

from fastapi import APIRouter, Body, Depends, Query, Response, status
from pydantic import BaseModel, ConfigDict, Field

from app.api.v1.deps import get_storage_service, get_db_session
from app.core.errors import NotFoundAppError, ValidationAppError
from app.core.security import require_authenticated_identity
from app.domains.storage.service import StorageService
from app.domains.storage.repository import StorageRepository


class _Body(BaseModel):
    model_config = ConfigDict(extra="forbid")


class UploadFileBody(_Body):
    filename: str = Field(..., max_length=255)
    content_type: str | None = Field(default=None, max_length=160)
    checksum_sha256: str | None = Field(default=None, max_length=64)


def _user_id(identity) -> str:
    return str(getattr(identity, "user_id"))


router = APIRouter(prefix="/storage", tags=["storage"])


@router.get("", response_model=dict)
async def list_storage_objects(
    user_id: str = Depends(_user_id),
    limit: int = Query(default=50, ge=1, le=200),
    offset: int = Query(default=0, ge=0),
    service: StorageService = Depends(get_storage_service),
):
    result = await service.list_objects(user_id=uuid.UUID(user_id), limit=limit, offset=offset)
    return result


@router.post(
    "", status_code=status.HTTP_201_CREATED, response_model=dict
)
async def create_storage_object(
    body: UploadFileBody,
    identity=Depends(require_authenticated_identity),
    service: StorageService = Depends(get_storage_service),
):
    user_id = uuid.UUID(_user_id(identity))
    # Backend generates opaque object key; client never controls it.
    object_key = f"obj/{uuid.uuid4().hex}"
    result = await service.upload_file(
        user_id=user_id,
        data=body.filename.encode("utf-8"),
        filename=body.filename,
        content_type=body.content_type,
        checksum_sha256=body.checksum_sha256,
    )
    return result


@router.get("/{object_id}", response_model=dict)
async def download_storage_object(
    object_id: uuid.UUID,
    identity=Depends(require_authenticated_identity),
    service: StorageService = Depends(get_storage_service),
):
    user_id = uuid.UUID(_user_id(identity))
    result = await service.download_object(user_id=user_id, object_id=object_id)
    return result


@router.delete("/{object_id}", response_model=dict)
async def delete_storage_object(
    object_id: uuid.UUID,
    identity=Depends(require_authenticated_identity),
    service: StorageService = Depends(get_storage_service),
):
    user_id = uuid.UUID(_user_id(identity))
    result = await service.delete_object(user_id=user_id, object_id=object_id)
    return result


@router.get("/usage/{user_id}", response_model=dict)
async def get_storage_usage(
    user_id: str,
    service: StorageService = Depends(get_storage_service),
):
    result = await service.get_usage(user_id=uuid.UUID(user_id))
    return result
