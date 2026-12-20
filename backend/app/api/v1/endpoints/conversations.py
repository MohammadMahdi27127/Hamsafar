"""Authenticated conversation and message history endpoints."""
from __future__ import annotations

import base64
from datetime import datetime

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel, ConfigDict, Field

from app.api.v1.deps import get_agent_components
from app.core.errors import NotFoundAppError, ValidationAppError
from app.core.security import require_authenticated_identity

router = APIRouter(prefix="/conversations", tags=["conversations"])


class _Body(BaseModel):
    model_config = ConfigDict(extra="forbid")


class ConversationCreateBody(_Body):
    title: str | None = Field(default=None, max_length=200)


def _user_id(identity) -> str:
    if isinstance(identity, dict):
        return str(identity["user_id"])
    return str(getattr(identity, "user_id"))


def _jsonable(value):
    if isinstance(value, datetime):
        return value.isoformat()
    if isinstance(value, (str, int, float, bool)) or value is None:
        return value
    return str(value)


def _conversation_wire(row: dict) -> dict:
    return {
        "id": _jsonable(row.get("id")),
        "title": row.get("title"),
        "status": row.get("status"),
        "last_message_at": _jsonable(row.get("last_message_at")),
        "created_at": _jsonable(row.get("created_at")),
        "updated_at": _jsonable(row.get("updated_at")),
    }


def _message_wire(row: dict) -> dict:
    return {
        "id": _jsonable(row.get("id")),
        "conversation_id": _jsonable(row.get("conversation_id")),
        "sequence_no": int(row["sequence_no"]),
        "role": row.get("role"),
        "content": row.get("content"),
        "content_type": row.get("content_type"),
        "created_at": _jsonable(row.get("created_at")),
    }


def _encode_cursor(value: int) -> str:
    raw = base64.urlsafe_b64encode(str(value).encode("ascii")).decode("ascii")
    return raw.rstrip("=")


def _decode_cursor(value: str | None) -> int:
    if not value:
        return 0
    try:
        padded = value + "=" * (-len(value) % 4)
        decoded = base64.urlsafe_b64decode(padded.encode("ascii")).decode("ascii")
        number = int(decoded)
    except Exception as exc:  # noqa: BLE001 - validation boundary
        raise ValidationAppError("Invalid pagination cursor.") from exc
    if number < 0:
        raise ValidationAppError("Invalid pagination cursor.")
    return number


@router.get("")
async def list_conversations(
    limit: int = Query(default=30, ge=1, le=100),
    cursor: str | None = Query(default=None),
    identity=Depends(require_authenticated_identity),
    components=Depends(get_agent_components),
):
    offset = _decode_cursor(cursor)
    items, has_more = await components["repository"].list_conversations(
        user_id=_user_id(identity), limit=limit, offset=offset)
    return {
        "items": [_conversation_wire(item) for item in items],
        "next_cursor": _encode_cursor(offset + limit) if has_more else None,
    }


@router.post("", status_code=201)
async def create_conversation(
    body: ConversationCreateBody,
    identity=Depends(require_authenticated_identity),
    components=Depends(get_agent_components),
):
    conversation = await components["repository"].ensure_conversation(
        _user_id(identity), title=body.title)
    return _conversation_wire(conversation)


@router.get("/{conversation_id}/messages")
async def list_messages(
    conversation_id: str,
    limit: int = Query(default=30, ge=1, le=100),
    cursor: str | None = Query(default=None),
    identity=Depends(require_authenticated_identity),
    components=Depends(get_agent_components),
):
    user_id = _user_id(identity)
    repository = components["repository"]
    conversation = await repository.get_conversation(
        user_id=user_id, conversation_id=conversation_id)
    if conversation is None:
        raise NotFoundAppError("Conversation not found.")
    before_sequence = _decode_cursor(cursor) or None
    messages = await repository.list_messages(
        user_id=user_id, conversation_id=conversation_id,
        limit=limit, before_sequence=before_sequence)
    next_cursor = None
    if len(messages) == limit and messages:
        oldest_sequence = int(messages[0]["sequence_no"])
        if oldest_sequence > 1:
            next_cursor = _encode_cursor(oldest_sequence)
    return {
        "items": [_message_wire(message) for message in messages],
        "next_cursor": next_cursor,
    }
