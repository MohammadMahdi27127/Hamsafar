"""Memory profile per user (Phase 4).

Logical memory profile ownership boundary: exactly one per user,
safe to initialize more than once (idempotent), never shared between
users. Composite ownership rules follow the locked
``(user_id, id)`` pattern (ARCH-CONFLICT-01).
"""
from __future__ import annotations

import uuid
from datetime import datetime

import sqlalchemy as sa
from sqlalchemy import (
    Boolean,
    DateTime,
    ForeignKeyConstraint,
    Index,
    UniqueConstraint,
    Uuid,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class MemoryProfile(Base):
    """memory_profiles (Phase 4): one per user."""

    __tablename__ = "memory_profiles"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_mp_user"),
        UniqueConstraint("user_id", name="uq_memory_profile_user"),
        Index("ix_memory_profiles_user_id", "user_id"),
    )

    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True)
    active: Mapped[bool] = mapped_column(Boolean(), nullable=False, server_default=sa.text("TRUE"))
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=sa.text("(CURRENT_TIMESTAMP)"),
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=sa.text("(CURRENT_TIMESTAMP)"),
    )


__all__ = ["MemoryProfile"]
