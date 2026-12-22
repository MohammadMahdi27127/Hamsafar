"""Memory API endpoints (Phase 4, canonical tenant-scoped paths)."""
from __future__ import annotations

import uuid
from typing import Any

from fastapi import APIRouter, Depends, Query, Response
from pydantic import BaseModel, ConfigDict, Field

from app.api.v1.deps import get_memory_service
from app.core.errors import NotFoundAppError
from app.core.security import require_authenticated_identity
from app.domains.memory.service import MemoryService

router = APIRouter(prefix="/memory", tags=["memory"])


class _Body(BaseModel):
    model_config = ConfigDict(extra="forbid")


class CreateMemoryItemBody(_Body):
    memory_type: str = Field(..., max_length=20)
    content: str = Field(..., min_length=1, max_length=5000)
    source_type: str = Field(..., max_length=32)
    activation_mode: str = Field(..., max_length=24)
    confirmation_status: str = Field(..., max_length=16)
    sensitivity_level: str = Field(..., max_length=16)
    status: str = Field(default="active", max_length=16)
    structured_value: dict | None = None
    source_message_id: uuid.UUID | None = None
    confidence: float | None = Field(default=None, ge=0, le=1)
    valid_from: str | None = None
    expires_at: str | None = None


class CorrectMemoryItemBody(_Body):
    new_content: str = Field(..., min_length=1, max_length=5000)
    new_activation_mode: str = Field(default="explicit", max_length=24)
    new_confirmation_status: str = Field(default="corrected", max_length=16)
    new_sensitivity_level: str | None = Field(default=None, max_length=16)


class SupersedeMemoryItemBody(_Body):
    new_content: str = Field(..., min_length=1, max_length=5000)
    new_activation_mode: str = Field(default="explicit", max_length=24)
    new_confirmation_status: str = Field(default="confirmed", max_length=16)
    new_sensitivity_level: str = Field(default="normal", max_length=16)


class PatchMemoryItemBody(_Body):
    memory_type: str | None = Field(default=None, max_length=20)
    content: str | None = Field(default=None, min_length=1, max_length=5000)
    structured_value: dict | None = None
    source_type: str | None = Field(default=None, max_length=32)
    source_message_id: uuid.UUID | None = None
    confidence: float | None = Field(default=None, ge=0, le=1)
    activation_mode: str | None = Field(default=None, max_length=24)
    confirmation_status: str | None = Field(default=None, max_length=16)
    sensitivity_level: str | None = Field(default=None, max_length=16)
    status: str | None = Field(default=None, max_length=16)
    valid_from: str | None = None
    expires_at: str | None = None


def _identity_user_id(identity) -> str:
    if isinstance(identity, dict):
        return str(identity["user_id"])
    return str(getattr(identity, "user_id"))


def _authorized_user_id(path_user_id: str, identity) -> uuid.UUID:
    caller = _identity_user_id(identity)
    if str(path_user_id) != caller:
        # Never disclose whether another user's memory exists.
        raise NotFoundAppError("Memory resource not found.")
    try:
        return uuid.UUID(str(path_user_id))
    except (TypeError, ValueError) as exc:
        raise NotFoundAppError("Memory resource not found.") from exc


def _item_id(value: str) -> uuid.UUID:
    try:
        return uuid.UUID(str(value))
    except (TypeError, ValueError) as exc:
        raise NotFoundAppError("Memory item not found.") from exc


def _parsed_dt(value: Any) -> Any:
    if value is None or isinstance(value, str) is False:
        return value
    from datetime import datetime
    try:
        return datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError as exc:
        from app.core.errors import ValidationAppError
        raise ValidationAppError("Invalid timestamp.") from exc


@router.get("/{user_id}/profile")
async def get_memory_profile(
    user_id: str,
    identity=Depends(require_authenticated_identity),
    service: MemoryService = Depends(get_memory_service),
):
    owner = _authorized_user_id(user_id, identity)
    profile = await service.get_profile(owner)
    if profile is None:
        raise NotFoundAppError("Memory profile not found.")
    return profile


@router.get("/{user_id}/items")
async def list_memory_items(
    user_id: str,
    limit: int = Query(default=50, ge=1, le=100),
    cursor: str | None = Query(default=None),
    identity=Depends(require_authenticated_identity),
    service: MemoryService = Depends(get_memory_service),
):
    owner = _authorized_user_id(user_id, identity)
    return await service.list_items(owner, limit=limit, cursor=cursor)


@router.post("/{user_id}/items", status_code=201)
async def create_memory_item(
    user_id: str,
    body: CreateMemoryItemBody,
    identity=Depends(require_authenticated_identity),
    service: MemoryService = Depends(get_memory_service),
):
    owner = _authorized_user_id(user_id, identity)
    return await service.create_item(
        owner,
        memory_type=body.memory_type,
        content=body.content,
        source_type=body.source_type,
        activation_mode=body.activation_mode,
        confirmation_status=body.confirmation_status,
        sensitivity_level=body.sensitivity_level,
        status=body.status,
        structured_value=body.structured_value,
        source_message_id=body.source_message_id,
        confidence=body.confidence,
        valid_from=_parsed_dt(body.valid_from),
        expires_at=_parsed_dt(body.expires_at),
    )


@router.get("/{user_id}/items/{item_id}")
async def get_memory_item(
    user_id: str,
    item_id: str,
    identity=Depends(require_authenticated_identity),
    service: MemoryService = Depends(get_memory_service),
):
    owner = _authorized_user_id(user_id, identity)
    item = await service.get_item(owner, _item_id(item_id))
    if item is None:
        raise NotFoundAppError("Memory item not found.")
    return item


@router.patch("/{user_id}/items/{item_id}")
async def update_memory_item(
    user_id: str,
    item_id: str,
    body: PatchMemoryItemBody,
    identity=Depends(require_authenticated_identity),
    service: MemoryService = Depends(get_memory_service),
):
    owner = _authorized_user_id(user_id, identity)
    payload = body.model_dump(exclude_unset=True)
    if "valid_from" in payload:
        payload["valid_from"] = _parsed_dt(payload["valid_from"])
    if "expires_at" in payload:
        payload["expires_at"] = _parsed_dt(payload["expires_at"])
    return await service.update_item(owner, _item_id(item_id), **payload)


@router.put("/{user_id}/items/{item_id}/correct")
async def correct_memory_item(
    user_id: str,
    item_id: str,
    body: CorrectMemoryItemBody,
    identity=Depends(require_authenticated_identity),
    service: MemoryService = Depends(get_memory_service),
):
    owner = _authorized_user_id(user_id, identity)
    return await service.correct_item(
        owner,
        _item_id(item_id),
        new_content=body.new_content,
        new_activation_mode=body.new_activation_mode,
        new_confirmation_status=body.new_confirmation_status,
        new_sensitivity_level=body.new_sensitivity_level,
    )


@router.put("/{user_id}/items/{item_id}/reject")
async def reject_memory_item(
    user_id: str,
    item_id: str,
    identity=Depends(require_authenticated_identity),
    service: MemoryService = Depends(get_memory_service),
):
    owner = _authorized_user_id(user_id, identity)
    return await service.reject_item(owner, _item_id(item_id))


@router.put("/{user_id}/items/{item_id}/supersede")
async def supersede_memory_item(
    user_id: str,
    item_id: str,
    body: SupersedeMemoryItemBody,
    identity=Depends(require_authenticated_identity),
    service: MemoryService = Depends(get_memory_service),
):
    owner = _authorized_user_id(user_id, identity)
    return await service.supersede_item(
        owner,
        _item_id(item_id),
        new_content=body.new_content,
        new_activation_mode=body.new_activation_mode,
        new_confirmation_status=body.new_confirmation_status,
        new_sensitivity_level=body.new_sensitivity_level,
    )


@router.delete("/{user_id}/items/{item_id}", status_code=204)
async def delete_memory_item(
    user_id: str,
    item_id: str,
    identity=Depends(require_authenticated_identity),
    service: MemoryService = Depends(get_memory_service),
):
    owner = _authorized_user_id(user_id, identity)
    await service.delete_item(owner, _item_id(item_id))
    return Response(status_code=204)


@router.get("/{user_id}/learning-records")
async def list_learning_records(
    user_id: str,
    limit: int = Query(default=50, ge=1, le=100),
    cursor: str | None = Query(default=None),
    identity=Depends(require_authenticated_identity),
    service: MemoryService = Depends(get_memory_service),
):
    owner = _authorized_user_id(user_id, identity)
    return await service.list_learning_records(owner, limit=limit, cursor=cursor)
