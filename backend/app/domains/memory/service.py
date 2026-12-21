"""Memory domain service (Phase 4)."""
from __future__ import annotations

import uuid
from datetime import datetime, timezone

from app.core.errors import NotFoundAppError
from app.domains.memory.repository import MemoryRepository
from app.api.v1.deps import get_agent_components


class MemoryService:
    """Service for memory profile lifecycle, explicit/inferred items, and learning."""

    def __init__(self, repo: MemoryRepository) -> None:
        self._repo = repo

    # -- memory profiles ----------------------------------------------------

    async def get_profile(self, user_id: uuid.UUID) -> MemoryProfile | None:
        return await self._repo.get_profile(user_id)

    async def create_profile(self, user_id: uuid.UUID) -> MemoryProfile:
        # Idempotent: create or retrieve existing.
        profile = await self._repo.get_profile(user_id)
        if profile is None:
            profile = await self._repo.create_profile_for_user(user_id)
        elif not profile.active:
            await self._repo.activate_profile(profile)
        return profile

    async def provision_on_user_creation(self, user_id: uuid.UUID) -> MemoryProfile:
        """Atomic provisioning called during user registration.

        Must be invoked within the same transaction as user creation.
        Returns the profile (created or retrieved).
        """
        profile = await self._repo.get_profile(user_id)
        if profile is None:
            profile = await self._repo.create_profile_for_user(user_id)
        elif not profile.active:
            await self._repo.activate_profile(profile)
        return profile

    async def deactivate_profile(self, user_id: uuid.UUID) -> MemoryProfile | None:
        profile = await self._repo.get_profile(user_id)
        if profile is None:
            return None
        await self._repo.deactivate_profile(profile)
        return profile

    # -- memory items ------------------------------------------------------

    async def list_items(self, user_id: uuid.UUID) -> list:
        return await self._repo.list_items(user_id)

    async def get_item(self, user_id: uuid.UUID, item_id: uuid.UUID) -> dict | None:
        item = await self._repo.get_item(user_id, item_id)
        if item is None:
            return None
        return {
            "id": str(item.id),
            "user_id": str(item.user_id),
            "memory_type": item.memory_type,
            "content": item.content,
            "structured_value": item.structured_value,
            "source_type": item.source_type,
            "source_message_id": str(item.source_message_id) if item.source_message_id else None,
            "confidence": str(item.confidence) if item.confidence is not None else None,
            "activation_mode": item.activation_mode,
            "confirmation_status": item.confirmation_status,
            "sensitivity_level": item.sensitivity_level,
            "status": item.status,
            "valid_from": _iso(item.valid_from) if item.valid_from else None,
            "expires_at": _iso(item.expires_at) if item.expires_at else None,
            "supersedes_memory_id": str(item.supersedes_memory_id) if item.supersedes_memory_id else None,
            "created_at": _iso(item.created_at),
            "updated_at": _iso(item.updated_at),
        }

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
    ) -> dict:
        item = await self._repo.create_item(
            user_id=user_id,
            memory_type=memory_type,
            content=content,
            structured_value=structured_value,
            source_type=source_type,
            source_message_id=source_message_id,
            confidence=confidence,
            activation_mode=activation_mode,
            confirmation_status=confirmation_status,
            sensitivity_level=sensitivity_level,
            status=status,
        )
        return self.get_item(user_id, item.id) if item else {}

    async def update_item(
        self,
        user_id: uuid.UUID,
        item_id: uuid.UUID,
        **kwargs,
    ) -> dict:
        item = await self._repo.get_item(user_id, item_id)
        if item is None:
            raise NotFoundAppError("Memory item not found.")
        updated = await self._repo.update_item(item, **kwargs)
        return self.get_item(user_id, item_id) if item else {}

    async def delete_item(self, user_id: uuid.UUID, item_id: uuid.UUID) -> dict:
        item = await self._repo.get_item(user_id, item_id)
        if item is None:
            raise NotFoundAppError("Memory item not found.")
        await self._repo.delete_item(item)
        return {"deleted": True, "id": item_id}

    async def correct_item(
        self,
        user_id: uuid.UUID,
        item_id: uuid.UUID,
        new_content: str,
        new_activation_mode: str,
        new_confirmation_status: str,
        new_sensitivity_level: str,
    ) -> dict:
        """Correct an inferred memory item (explicit user override)."""
        item = await self._repo.get_item(user_id, item_id)
        if item is None:
            raise NotFoundAppError("Memory item not found.")
        updated = await self._repo.update_item(
            item,
            content=new_content,
            activation_mode=new_activation_mode,
            confirmation_status=new_confirmation_status,
            sensitivity_level=new_sensitivity_level,
        )
        return self.get_item(user_id, item_id) if item else {}

    async def reject_item(self, user_id: uuid.UUID, item_id: uuid.UUID) -> dict:
        """Reject an inferred memory item."""
        item = await self._repo.get_item(user_id, item_id)
        if item is None:
            raise NotFoundAppError("Memory item not found.")
        updated = await self._repo.update_item(item, confirmation_status="rejected")
        return self.get_item(user_id, item_id) if item else {}

    async def supersede_item(
        self,
        user_id: uuid.UUID,
        item_id: uuid.UUID,
        new_content: str,
        new_activation_mode: str,
        new_confirmation_status: str,
        new_sensitivity_level: str,
    ) -> dict:
        """Supersede an earlier inference with a new user-provided preference."""
        item = await self._repo.get_item(user_id, item_id)
        if item is None:
            raise NotFoundAppError("Memory item not found.")
        updated = await self._repo.update_item(
            item,
            content=new_content,
            activation_mode=new_activation_mode,
            confirmation_status=new_confirmation_status,
            sensitivity_level=new_sensitivity_level,
        )
        return self.get_item(user_id, item_id) if item else {}

    async def list_learning_records(self, user_id: uuid.UUID) -> list[dict]:
        items = await self._repo.list_learning_records(user_id)
        return [
            {
                "id": str(i.id),
                "user_id": str(i.user_id),
                "memory_type": i.memory_type,
                "content": i.content,
                "confidence": str(i.confidence) if i.confidence is not None else None,
                "activation_mode": i.activation_mode,
                "confirmation_status": i.confirmation_status,
                "status": i.status,
                "created_at": _iso(i.created_at),
            }
            for i in items
        ]


def _iso(value: datetime | None) -> str | None:
    if value is None:
        return None
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc).isoformat()
    return value.isoformat()