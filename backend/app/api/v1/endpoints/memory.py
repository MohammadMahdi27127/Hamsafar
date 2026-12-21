"""Memory API endpoints (Phase 4)."""
from __future__ import annotations

import uuid
from datetime import datetime

from fastapi import APIRouter, Depends, Query, Response
from pydantic import BaseModel, ConfigDict, Field
from datetime import timezone

from app.api.v1.deps import get_agent_components, get_db_session
from app.core.errors import NotFoundAppError, ValidationAppError
from app.core.security import require_authenticated_identity
from app.domains.identity.provider import get_identity_service

router = APIRouter(prefix="/memory", tags=["memory"])


class _Body(BaseModel):
    model_config = ConfigDict(extra="forbid")


class CreateMemoryItemBody(_Body):
    memory_type: str = Field(..., max_length=32)
    content: str = Field(..., max_length=5000)
    source_type: str = Field(..., max_length=32)
    activation_mode: str = Field(..., max_length=24)
    confirmation_status: str = Field(..., max_length=16)
    sensitivity_level: str = Field(..., max_length=16)
    status: str = Field(default="active", max_length=16)
    structured_value: dict | None = Field(default=None, max_length=500)
    source_message_id: uuid.UUID | None = Field(default=None, max_length=36)
    confidence: float | None = Field(default=None, ge=0, le=1)


def _user_id(identity) -> str:
    if isinstance(identity, dict):
        return str(identity["user_id"])
    return str(getattr(identity, "user_id"))


def _iso(value: datetime | None) -> str | None:
    if value is None:
        return None
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc).isoformat()
    return value.isoformat()


def _wire_memory_item(item: dict) -> dict:
    return {
        "id": item.get("id"),
        "user_id": item.get("user_id"),
        "memory_type": item.get("memory_type"),
        "content": item.get("content"),
        "structured_value": item.get("structured_value"),
        "source_type": item.get("source_type"),
        "source_message_id": item.get("source_message_id"),
        "confidence": item.get("confidence"),
        "activation_mode": item.get("activation_mode"),
        "confirmation_status": item.get("confirmation_status"),
        "sensitivity_level": item.get("sensitivity_level"),
        "status": item.get("status"),
        "valid_from": item.get("valid_from"),
        "expires_at": item.get("expires_at"),
        "supersedes_memory_id": item.get("supersedes_memory_id"),
        "created_at": item.get("created_at"),
        "updated_at": item.get("updated_at"),
    }


@router.get("")
async def list_memory_items(
    limit: int = Query(default=50, ge=1, le=200),
    cursor: str | None = Query(default=None),
    identity=Depends(require_authenticated_identity),
    components=Depends(get_agent_components),
):
    user_id = _user_id(identity)
    repository = components["memory_repository"]
    items = await repository.list_items(user_id)
    result = [_wire_memory_item(await repository.get_item(user_id, item.id)) if item else {} for item in items if item]
    return {"items": result, "next_cursor": None}


@router.post("", status_code=201)
async def create_memory_item(
    body: CreateMemoryItemBody,
    identity=Depends(require_authenticated_identity),
    components=Depends(get_agent_components),
):
    user_id = _user_id(identity)
    repository = components["memory_repository"]
    item = await repository.create_item(
        user_id=user_id,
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
    )
    return _wire_memory_item(item)


@router.get("/{item_id}")
async def get_memory_item(
    item_id: str,
    identity=Depends(require_authenticated_identity),
    components=Depends(get_agent_components),
):
    user_id = _user_id(identity)
    repository = components["memory_repository"]
    item = await repository.get_item(user_id, uuid.UUID(item_id))
    if item is None:
        raise NotFoundAppError("Memory item not found.")
    return _wire_memory_item(item)


@router.put("/{item_id}")
async def update_memory_item(
    item_id: str,
    body: CreateMemoryItemBody,
    identity=Depends(require_authenticated_identity),
    components=Depends(get_agent_components),
):
    user_id = _user_id(identity)
    repository = components["memory_repository"]
    item = await repository.get_item(user_id, uuid.UUID(item_id))
    if item is None:
        raise NotFoundAppError("Memory item not found.")
    updated = await repository.update_item(item, **body.model_dump(exclude_unset=True))
    return _wire_memory_item(updated)


@router.delete("/{item_id}", status_code=204)
async def delete_memory_item(
    item_id: str,
    identity=Depends(require_authenticated_identity),
    components=Depends(get_agent_components),
):
    user_id = _user_id(identity)
    repository = components["memory_repository"]
    item = await repository.get_item(user_id, uuid.UUID(item_id))
    if item is None:
        raise NotFoundAppError("Memory item not found.")
    await repository.delete_item(item)
    return Response(status_code=204)

