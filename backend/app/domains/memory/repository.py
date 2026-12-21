"""Memory domain repository (Phase 4).

Repository methods only build/execute SQL through the provided AsyncSession.
All queries are scoped by user_id (tenant isolation). Transaction
boundaries stay in the domain service.
"""
from __future__ import annotations

import uuid

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.agent_memory_items import AgentMemoryItem
from app.db.models.memory_profile import MemoryProfile


class MemoryRepository:
    """Repository for memory profile and memory item operations."""

    def __init__(self, db: AsyncSession) -> None:
        self._db = db

    # -- memory profiles ----------------------------------------------------
    async def get_profile(self, user_id: uuid.UUID) -> MemoryProfile | None:
        result = await self._db.execute(
            select(MemoryProfile).where(MemoryProfile.user_id == user_id)
        )
        return result.scalar_one_or_none()

    async def create_profile_for_user(self, user_id: uuid.UUID) -> MemoryProfile:
        profile = MemoryProfile(user_id=user_id)
        self._db.add(profile)
        await self._db.flush()
        return profile

    async def activate_profile(self, profile: MemoryProfile) -> MemoryProfile:
        profile.active = True
        await self._db.flush()
        return profile

    async def deactivate_profile(self, profile: MemoryProfile) -> MemoryProfile:
        profile.active = False
        await self._db.flush()
        return profile

    # -- memory items ------------------------------------------------------
    async def list_items(self, user_id: uuid.UUID) -> list[AgentMemoryItem]:
        result = await self._db.execute(
            select(AgentMemoryItem)
            .where(AgentMemoryItem.user_id == user_id)
            .order_by(AgentMemoryItem.created_at.desc())
        )
        return list(result.scalars().all())

    async def get_item(self, user_id: uuid.UUID, item_id: uuid.UUID) -> AgentMemoryItem | None:
        result = await self._db.execute(
            select(AgentMemoryItem).where(
                AgentMemoryItem.user_id == user_id,
                AgentMemoryItem.id == item_id,
            )
        )
        return result.scalar_one_or_none()

    async def create_item(
        self,
        *,
        user_id: uuid.UUID,
        memory_type: str,
        content: str,
        structured_value: dict | None = None,
        source_type: str,
        source_message_id: uuid.UUID | None = None,
        confidence: float | None = None,
        activation_mode: str,
        confirmation_status: str,
        sensitivity_level: str,
        status: str,
    ) -> AgentMemoryItem:
        item = AgentMemoryItem(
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
        self._db.add(item)
        await self._db.flush()
        return item

    async def update_item(self, item: AgentMemoryItem, **kwargs) -> AgentMemoryItem:
        for field, value in kwargs.items():
            if hasattr(item, field):
                setattr(item, field, value)
        item.updated_at = datetime.now(timezone.utc)
        await self._db.flush()
        return item

    async def delete_item(self, item: AgentMemoryItem) -> None:
        # Logical delete (status change); physical row removal is out of scope.
        item.status = "deleted"
        await self._db.flush()

    async def list_learning_records(self, user_id: uuid.UUID) -> list[AgentMemoryItem]:
        result = await self._db.execute(
            select(AgentMemoryItem).where(
                AgentMemoryItem.user_id == user_id,
                AgentMemoryItem.memory_type == "learning",
            )
        )
        return list(result.scalars().all())
