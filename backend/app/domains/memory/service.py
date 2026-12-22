"""Memory domain service (Phase 4).

The service is the boundary between API/agent retrieval and the memory
repository. It enforces lifecycle rules, user scoping, idempotent provisioning,
bounded relevance retrieval, and short per-operation sessions.
"""
from __future__ import annotations

import json
import re
import uuid
from contextlib import asynccontextmanager
from datetime import datetime, timezone

from app.core.errors import NotFoundAppError, ValidationAppError
from app.domains.memory.repository import MemoryRepository

_MEMORY_TYPES = {"fact", "preference", "goal", "context", "constraint", "learning"}
_SOURCE_TYPES = {
    "explicit_user", "conversation_inference", "tool_result", "user_correction",
}
_ACTIVATION_MODES = {"explicit", "inferred_low_risk"}
_CONFIRMATION_STATUSES = {"confirmed", "inferred", "corrected", "rejected"}
_SENSITIVITY_LEVELS = {"normal", "sensitive", "restricted"}
_STATUSES = {"active", "candidate", "superseded", "deleted"}
_PATCH_FIELDS = {
    "memory_type", "content", "structured_value", "source_type",
    "source_message_id", "confidence", "activation_mode",
    "confirmation_status", "sensitivity_level", "status", "valid_from",
    "expires_at",
}
_TOKEN_RE = re.compile(r"[0-9a-z\u0600-\u06FF_]+", re.IGNORECASE)


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _iso(value: datetime | None) -> str | None:
    if value is None:
        return None
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return value.isoformat()


def _aware(value: datetime | None) -> datetime | None:
    if value is None:
        return None
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc)
    return value


def _number(value) -> float | None:
    if value is None:
        return None
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def _wire_item(item) -> dict:
    return {
        "id": str(item.id),
        "user_id": str(item.user_id),
        "memory_type": item.memory_type,
        "content": item.content,
        "structured_value": item.structured_value,
        "source_type": item.source_type,
        "source_message_id": str(item.source_message_id) if item.source_message_id else None,
        "confidence": _number(item.confidence),
        "activation_mode": item.activation_mode,
        "confirmation_status": item.confirmation_status,
        "sensitivity_level": item.sensitivity_level,
        "status": item.status,
        "valid_from": _iso(item.valid_from),
        "expires_at": _iso(item.expires_at),
        "supersedes_memory_id": (
            str(item.supersedes_memory_id) if item.supersedes_memory_id else None
        ),
        "created_at": _iso(item.created_at),
        "updated_at": _iso(item.updated_at),
    }


def _wire_profile(profile) -> dict:
    return {
        "user_id": str(profile.user_id),
        "active": bool(profile.active),
        "created_at": _iso(profile.created_at),
        "updated_at": _iso(profile.updated_at),
    }


def _validate_common(*, memory_type: str, activation_mode: str,
                     confirmation_status: str, sensitivity_level: str,
                     status: str, source_type: str | None = None) -> None:
    if memory_type not in _MEMORY_TYPES:
        raise ValidationAppError("Unsupported memory_type.")
    if source_type is not None and source_type not in _SOURCE_TYPES:
        raise ValidationAppError("Unsupported source_type.")
    if activation_mode not in _ACTIVATION_MODES:
        raise ValidationAppError("Unsupported activation_mode.")
    if confirmation_status not in _CONFIRMATION_STATUSES:
        raise ValidationAppError("Unsupported confirmation_status.")
    if sensitivity_level not in _SENSITIVITY_LEVELS:
        raise ValidationAppError("Unsupported sensitivity_level.")
    if status not in _STATUSES:
        raise ValidationAppError("Unsupported memory status.")
    if activation_mode == "inferred_low_risk" and sensitivity_level != "normal":
        raise ValidationAppError(
            "Inferred activation is forbidden for sensitive or restricted data."
        )


def _validate_content(content: str | None) -> None:
    if not isinstance(content, str) or not content.strip():
        raise ValidationAppError("Memory content must not be blank.")
    if len(content) > 5000:
        raise ValidationAppError("Memory content exceeds the maximum length.")


class MemoryService:
    """Memory profile lifecycle, explicit/inferred items, retrieval and learning."""

    def __init__(self, session_factory) -> None:
        if isinstance(session_factory, MemoryRepository):
            self._bound_repo: MemoryRepository | None = session_factory
            self._factory = None
        else:
            if hasattr(session_factory, "session_factory"):
                session_factory = session_factory.session_factory
            if not callable(session_factory):
                raise TypeError("MemoryService requires a session_factory or MemoryRepository.")
            self._bound_repo = None
            self._factory = session_factory

    @asynccontextmanager
    async def _scope(self):
        if self._bound_repo is not None:
            yield self._bound_repo
            return
        async with self._factory() as session:
            repo = MemoryRepository(session)
            try:
                yield repo
            except BaseException:
                await session.rollback()
                raise
            else:
                await session.commit()

    # -- memory profiles ----------------------------------------------------
    async def get_profile(self, user_id: uuid.UUID) -> dict | None:
        user_id = _as_uuid(user_id)
        async with self._scope() as repo:
            profile = await repo.get_profile(user_id)
            return _wire_profile(profile) if profile is not None else None

    async def create_profile(self, user_id: uuid.UUID) -> dict:
        user_id = _as_uuid(user_id)
        async with self._scope() as repo:
            profile = await repo.ensure_profile(user_id)
            return _wire_profile(profile)

    async def provision_on_user_creation(self, user_id: uuid.UUID) -> dict:
        """Idempotent profile provisioning; atomic when given a bound repository."""
        return await self.create_profile(user_id)

    async def deactivate_profile(self, user_id: uuid.UUID) -> dict | None:
        user_id = _as_uuid(user_id)
        async with self._scope() as repo:
            profile = await repo.get_profile(user_id)
            if profile is None:
                return None
            await repo.deactivate_profile(profile)
            return _wire_profile(profile)

    # -- memory items ------------------------------------------------------
    async def list_items(self, user_id: uuid.UUID, *, limit: int = 50,
                         cursor: str | None = None) -> dict:
        user_id = _as_uuid(user_id)
        limit = max(1, min(int(limit), 100))
        offset = _parse_cursor(cursor)
        async with self._scope() as repo:
            rows = await repo.list_items(user_id, limit=limit, offset=offset,
                                         active_only=True)
        has_more = len(rows) > limit
        items = [_wire_item(row) for row in rows[:limit]]
        return {
            "items": items,
            "next_cursor": str(offset + limit) if has_more else None,
        }

    async def get_item(self, user_id: uuid.UUID, item_id: uuid.UUID) -> dict | None:
        user_id = _as_uuid(user_id)
        item_id = _as_uuid(item_id)
        async with self._scope() as repo:
            item = await repo.get_item(user_id, item_id)
            if item is None or item.status == "deleted":
                return None
            return _wire_item(item)

    async def create_item(
        self,
        user_id: uuid.UUID,
        memory_type: str,
        content: str,
        source_type: str,
        activation_mode: str,
        confirmation_status: str,
        sensitivity_level: str,
        status: str = "active",
        structured_value: dict | None = None,
        source_message_id: uuid.UUID | None = None,
        confidence: float | None = None,
        supersedes_memory_id: uuid.UUID | None = None,
        valid_from: datetime | None = None,
        expires_at: datetime | None = None,
    ) -> dict:
        user_id = _as_uuid(user_id)
        _validate_content(content)
        _validate_common(
            memory_type=memory_type, activation_mode=activation_mode,
            confirmation_status=confirmation_status,
            sensitivity_level=sensitivity_level, status=status,
            source_type=source_type,
        )
        if confidence is not None and not (0 <= float(confidence) <= 1):
            raise ValidationAppError("confidence must be between 0 and 1.")
        if structured_value is not None and not isinstance(structured_value, dict):
            raise ValidationAppError("structured_value must be an object.")
        if source_message_id is not None:
            source_message_id = _as_uuid(source_message_id)
        if supersedes_memory_id is not None:
            supersedes_memory_id = _as_uuid(supersedes_memory_id)
        async with self._scope() as repo:
            item = await repo.create_item(
                user_id=user_id, memory_type=memory_type, content=content,
                structured_value=structured_value, source_type=source_type,
                source_message_id=source_message_id, confidence=confidence,
                activation_mode=activation_mode,
                confirmation_status=confirmation_status,
                sensitivity_level=sensitivity_level, status=status,
                supersedes_memory_id=supersedes_memory_id,
                valid_from=valid_from, expires_at=expires_at,
            )
            return _wire_item(item)

    async def update_item(self, user_id: uuid.UUID, item_id: uuid.UUID,
                          **kwargs) -> dict:
        user_id = _as_uuid(user_id)
        item_id = _as_uuid(item_id)
        clean = {k: v for k, v in kwargs.items()
                 if k in _PATCH_FIELDS and v is not None}
        if "content" in clean:
            _validate_content(clean["content"])
        async with self._scope() as repo:
            item = await repo.get_item(user_id, item_id)
            if item is None or item.status == "deleted":
                raise NotFoundAppError("Memory item not found.")
            merged = {
                "memory_type": clean.get("memory_type", item.memory_type),
                "activation_mode": clean.get("activation_mode", item.activation_mode),
                "confirmation_status": clean.get(
                    "confirmation_status", item.confirmation_status
                ),
                "sensitivity_level": clean.get(
                    "sensitivity_level", item.sensitivity_level
                ),
                "status": clean.get("status", item.status),
                "source_type": clean.get("source_type", item.source_type),
            }
            _validate_common(**merged)
            if "confidence" in clean and clean["confidence"] is not None:
                if not (0 <= float(clean["confidence"]) <= 1):
                    raise ValidationAppError("confidence must be between 0 and 1.")
            if "structured_value" in clean and not isinstance(
                clean["structured_value"], dict
            ):
                raise ValidationAppError("structured_value must be an object.")
            if "source_message_id" in clean:
                clean["source_message_id"] = _as_uuid(clean["source_message_id"])
            if "valid_from" in clean:
                clean["valid_from"] = _aware(clean["valid_from"])
            if "expires_at" in clean:
                clean["expires_at"] = _aware(clean["expires_at"])
            updated = await repo.update_item(item, **clean)
            return _wire_item(updated)

    async def delete_item(self, user_id: uuid.UUID, item_id: uuid.UUID) -> dict:
        user_id = _as_uuid(user_id)
        item_id = _as_uuid(item_id)
        async with self._scope() as repo:
            item = await repo.get_item(user_id, item_id)
            if item is None or item.status == "deleted":
                raise NotFoundAppError("Memory item not found.")
            await repo.delete_item(item)
            return {"deleted": True, "id": str(item_id), "status": "deleted"}

    async def correct_item(
        self,
        user_id: uuid.UUID,
        item_id: uuid.UUID,
        new_content: str,
        new_activation_mode: str = "explicit",
        new_confirmation_status: str = "corrected",
        new_sensitivity_level: str | None = None,
    ) -> dict:
        """Correct a memory item without overwriting the historical record."""
        user_id = _as_uuid(user_id)
        item_id = _as_uuid(item_id)
        _validate_content(new_content)
        async with self._scope() as repo:
            old = await repo.get_item(user_id, item_id)
            if old is None or old.status == "deleted":
                raise NotFoundAppError("Memory item not found.")
            sensitivity = (
                new_sensitivity_level
                if new_sensitivity_level is not None
                else old.sensitivity_level
            )
            _validate_common(
                memory_type=old.memory_type,
                activation_mode=new_activation_mode,
                confirmation_status=new_confirmation_status,
                sensitivity_level=sensitivity,
                status="active",
            )
            await repo.update_item(old, status="superseded", updated_at=_now())
            created = await repo.create_item(
                user_id=user_id, memory_type=old.memory_type,
                content=new_content, structured_value=old.structured_value,
                source_type="user_correction",
                source_message_id=old.source_message_id,
                confidence=old.confidence,
                activation_mode=new_activation_mode,
                confirmation_status=new_confirmation_status,
                sensitivity_level=sensitivity,
                status="active", supersedes_memory_id=old.id,
            )
            return _wire_item(created)

    async def reject_item(self, user_id: uuid.UUID, item_id: uuid.UUID) -> dict:
        """Reject an inferred memory item."""
        return await self.update_item(
            user_id, item_id, confirmation_status="rejected",
        )

    async def supersede_item(
        self,
        user_id: uuid.UUID,
        item_id: uuid.UUID,
        new_content: str,
        new_activation_mode: str = "explicit",
        new_confirmation_status: str = "confirmed",
        new_sensitivity_level: str = "normal",
    ) -> dict:
        """Supersede a prior item with a new explicit item, preserving history."""
        user_id = _as_uuid(user_id)
        item_id = _as_uuid(item_id)
        _validate_content(new_content)
        async with self._scope() as repo:
            old = await repo.get_item(user_id, item_id)
            if old is None or old.status == "deleted":
                raise NotFoundAppError("Memory item not found.")
            _validate_common(
                memory_type=old.memory_type,
                activation_mode=new_activation_mode,
                confirmation_status=new_confirmation_status,
                sensitivity_level=new_sensitivity_level,
                status="active",
            )
            await repo.update_item(
                old, status="superseded", updated_at=_now(),
            )
            created = await repo.create_item(
                user_id=user_id, memory_type=old.memory_type,
                content=new_content, structured_value=old.structured_value,
                source_type="user_correction",
                source_message_id=old.source_message_id,
                confidence=old.confidence,
                activation_mode=new_activation_mode,
                confirmation_status=new_confirmation_status,
                sensitivity_level=new_sensitivity_level,
                status="active", supersedes_memory_id=old.id,
            )
            return _wire_item(created)

    async def list_learning_records(self, user_id: uuid.UUID, *, limit: int = 50,
                                    cursor: str | None = None) -> dict:
        user_id = _as_uuid(user_id)
        limit = max(1, min(int(limit), 100))
        offset = _parse_cursor(cursor)
        async with self._scope() as repo:
            rows = await repo.list_learning_records(
                user_id, limit=limit, offset=offset,
            )
        has_more = len(rows) > limit
        items = [
            {
                "id": str(i.id),
                "user_id": str(i.user_id),
                "memory_type": i.memory_type,
                "content": i.content,
                "confidence": _number(i.confidence),
                "activation_mode": i.activation_mode,
                "confirmation_status": i.confirmation_status,
                "status": i.status,
                "created_at": _iso(i.created_at),
                "updated_at": _iso(i.updated_at),
            }
            for i in rows[:limit]
        ]
        return {
            "items": items,
            "next_cursor": str(offset + limit) if has_more else None,
        }

    # -- agent retrieval ----------------------------------------------------
    async def retrieve_relevant_items(self, user_id: uuid.UUID, *,
                                      query: str | None = None,
                                      limit: int = 10) -> list[dict]:
        """Return bounded, relevant, provenance-aware active memory for a turn.

        Inactive profiles, deleted/rejected/superseded/expired/future items and
        restricted data are excluded. Relevance is a deterministic lexical
        overlap against the current user message; no item is retrieved purely
        because it exists.
        """
        user_id = _as_uuid(user_id)
        limit = max(1, min(int(limit), 20))
        tokens = {m.group(0).lower() for m in _TOKEN_RE.finditer(query or "")}
        tokens = {t for t in tokens if len(t) >= 2}
        if not tokens:
            return []
        now = _now()
        async with self._scope() as repo:
            profile = await repo.get_profile(user_id)
            if profile is None or not profile.active:
                return []
            rows = await repo.list_items(
                user_id, limit=200, offset=0, active_only=True,
            )
        scored: list[tuple[int, int, str, object]] = []
        for item in rows:
            if item.status != "active" or item.confirmation_status == "rejected":
                continue
            if item.sensitivity_level == "restricted":
                continue
            if item.memory_type == "learning":
                continue
            expires = _aware(item.expires_at)
            if expires is not None and expires <= now:
                continue
            valid = _aware(item.valid_from)
            if valid is not None and valid > now:
                continue
            haystack = " ".join(filter(None, (
                item.content,
                item.memory_type,
                item.source_type,
                json.dumps(item.structured_value or {}, sort_keys=True),
            ))).lower()
            matches = sum(1 for token in tokens if token in haystack)
            if matches <= 0:
                continue
            trust = (
                2 if item.activation_mode == "explicit"
                and item.confirmation_status == "confirmed"
                else 1 if item.confirmation_status in ("confirmed", "corrected")
                else 0
            )
            score = matches * 10 + trust
            updated = _aware(item.updated_at) or now
            scored.append((score, trust, updated.isoformat(), item))
        scored.sort(key=lambda entry: (entry[0], entry[1], entry[2]), reverse=True)
        results: list[dict] = []
        for _, _, _, item in scored[:limit]:
            results.append({
                "id": str(item.id),
                "memory_type": item.memory_type,
                "content": item.content,
                "source_type": item.source_type,
                "activation_mode": item.activation_mode,
                "confirmation_status": item.confirmation_status,
                "sensitivity_level": item.sensitivity_level,
                "confidence": _number(item.confidence),
                "provenance": (
                    "explicit" if item.activation_mode == "explicit"
                    else "inferred_unconfirmed"
                ),
                "updated_at": _iso(item.updated_at),
            })
        return results


def _as_uuid(value) -> uuid.UUID:
    if isinstance(value, uuid.UUID):
        return value
    try:
        return uuid.UUID(str(value))
    except (TypeError, ValueError) as exc:
        raise ValidationAppError("Invalid identifier.") from exc


def _parse_cursor(cursor: str | None) -> int:
    if cursor is None or cursor == "":
        return 0
    try:
        value = int(str(cursor))
    except (TypeError, ValueError) as exc:
        raise ValidationAppError("Invalid pagination cursor.") from exc
    if value < 0:
        raise ValidationAppError("Invalid pagination cursor.")
    return value


__all__ = ["MemoryService"]
