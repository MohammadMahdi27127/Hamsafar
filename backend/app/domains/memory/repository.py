"""Memory domain repository (Phase 4).

Repository methods only build/execute SQL through the provided AsyncSession.
All queries are scoped by user_id (tenant isolation). Transaction
boundaries stay in the domain service.
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.agent_memory_items import AgentMemoryItem
from app.db.models.memory_profile import MemoryProfile


class MemoryRepository:
    """Repository for memory profile and memory item operations."""

    def __init__(self, db: AsyncSession) -> None:
        self._db = db

    @property
    def session(self) -> AsyncSession:
        return self._db

    # -- memory profiles ----------------------------------------------------
    async def get_profile(self, user_id: uuid.UUID) -> MemoryProfile | None:
        result = await self._db.execute(
            select(MemoryProfile).where(MemoryProfile.user_id == user_id)
        )
        return result.scalar_one_or_none()

    async def ensure_profile(self, user_id: uuid.UUID) -> MemoryProfile:
        """Idempotently create the one-per-user profile inside the caller's transaction."""
        existing = await self.get_profile(user_id)
        if existing is not None:
            if not existing.active:
                existing.active = True
                existing.updated_at = datetime.now(timezone.utc)
                await self._db.flush()
            return existing
        dialect = ""
        try:
            bind = self._db.get_bind()
            dialect = getattr(getattr(bind, "dialect", None), "name", "") or ""
        except Exception:  # noqa: BLE001
            dialect = ""
        values = {"user_id": user_id, "active": True}
        if dialect == "postgresql":
            await self._db.execute(
                pg_insert(MemoryProfile).values(**values).on_conflict_do_nothing(
                    index_elements=["user_id"]
                )
            )
        elif dialect == "sqlite":
            await self._db.execute(
                sqlite_insert(MemoryProfile).values(**values).on_conflict_do_nothing(
                    index_elements=["user_id"]
                )
            )
        else:
            self._db.add(MemoryProfile(user_id=user_id, active=True))
            await self._db.flush()
        profile = await self.get_profile(user_id)
        if profile is None:
            self._db.add(MemoryProfile(user_id=user_id, active=True))
            await self._db.flush()
            profile = await self.get_profile(user_id)
        if profile is None:
            raise RuntimeError("Memory profile could not be provisioned.")
        return profile

    async def create_profile_for_user(self, user_id: uuid.UUID) -> MemoryProfile:
        return await self.ensure_profile(user_id)

    async def activate_profile(self, profile: MemoryProfile) -> MemoryProfile:
        profile.active = True
        profile.updated_at = datetime.now(timezone.utc)
        await self._db.flush()
        return profile

    async def deactivate_profile(self, profile: MemoryProfile) -> MemoryProfile:
        profile.active = False
        profile.updated_at = datetime.now(timezone.utc)
        await self._db.flush()
        return profile

    # -- memory items ------------------------------------------------------
    async def list_items(self, user_id: uuid.UUID, *, limit: int = 50,
                         offset: int = 0, active_only: bool = True) -> list[AgentMemoryItem]:
        stmt = select(AgentMemoryItem).where(AgentMemoryItem.user_id == user_id)
        if active_only:
            stmt = stmt.where(AgentMemoryItem.status == "active")
        stmt = (
            stmt.order_by(
                AgentMemoryItem.updated_at.desc(),
                AgentMemoryItem.id.desc(),
            )
            .offset(max(0, offset))
            .limit(max(1, limit) + 1)
        )
        result = await self._db.execute(stmt)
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
        supersedes_memory_id: uuid.UUID | None = None,
        valid_from: datetime | None = None,
        expires_at: datetime | None = None,
    ) -> AgentMemoryItem:
        now = datetime.now(timezone.utc)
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
            supersedes_memory_id=supersedes_memory_id,
            valid_from=valid_from,
            expires_at=expires_at,
            created_at=now,
            updated_at=now,
        )
        self._db.add(item)
        await self._db.flush()
        return item

    async def update_item(self, item: AgentMemoryItem, **kwargs) -> AgentMemoryItem:
        for field, value in kwargs.items():
            if hasattr(item, field) and field not in ("id", "user_id", "created_at"):
                setattr(item, field, value)
        item.updated_at = datetime.now(timezone.utc)
        await self._db.flush()
        return item

    async def delete_item(self, item: AgentMemoryItem) -> None:
        # Logical delete (status change); physical row removal is out of scope.
        item.status = "deleted"
        item.updated_at = datetime.now(timezone.utc)
        await self._db.flush()

    async def list_learning_records(self, user_id: uuid.UUID, *, limit: int = 50,
                                    offset: int = 0) -> list[AgentMemoryItem]:
        result = await self._db.execute(
            select(AgentMemoryItem)
            .where(
                AgentMemoryItem.user_id == user_id,
                AgentMemoryItem.memory_type == "learning",
                AgentMemoryItem.status != "deleted",
            )
            .order_by(AgentMemoryItem.updated_at.desc(), AgentMemoryItem.id.desc())
            .offset(max(0, offset))
            .limit(max(1, limit) + 1)
        )
        return list(result.scalars().all())

    async def count_active(self, user_id: uuid.UUID) -> int:
        result = await self._db.execute(
            select(func.count()).select_from(AgentMemoryItem).where(
                AgentMemoryItem.user_id == user_id,
                AgentMemoryItem.status == "active",
            )
        )
        return int(result.scalar_one() or 0)


__all__ = ["MemoryRepository"]
