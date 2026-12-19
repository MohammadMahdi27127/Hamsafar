"""Agent memory items (DATA_DICTIONARY §Memory, agent_memory_items).

Composite ownership FKs follow the locked ``(user_id, id)`` pattern
(ARCH-CONFLICT-01).
"""
from __future__ import annotations

import uuid
from datetime import datetime
from typing import Optional

import sqlalchemy as sa
from sqlalchemy import (
    CheckConstraint,
    DateTime,
    ForeignKeyConstraint,
    Index,
    JSON,
    Numeric,
    String,
    Text,
    UniqueConstraint,
    Uuid,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base

_JSONB = JSON().with_variant(JSONB(), "postgresql")


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class AgentMemoryItem(Base):
    """agent_memory_items (DATA_DICTIONARY §Memory, agent_memory_items)."""

    __tablename__ = "agent_memory_items"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_ami_user"),
        ForeignKeyConstraint(
            ["user_id", "source_message_id"],
            ["conversation_messages.user_id", "conversation_messages.id"],
            name="fk_ami_source_msg",
        ),
        ForeignKeyConstraint(
            ["user_id", "supersedes_memory_id"],
            ["agent_memory_items.user_id", "agent_memory_items.id"],
            name="fk_ami_supersedes",
        ),
        UniqueConstraint("user_id", "id", name="uq_ami_user_id_id"),
        CheckConstraint(
            "confidence IS NULL OR (confidence >= 0 AND confidence <= 1)",
            name="ck_ami_confidence",
        ),
        Index("ix_ami_user_id", "user_id"),
        Index("ix_ami_user_memory_type", "user_id", "memory_type"),
        Index("ix_ami_user_status_memory", "user_id", "status", "memory_type"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    memory_type: Mapped[str] = mapped_column(String(20), nullable=False)
    content: Mapped[str | None] = mapped_column(Text, nullable=True)
    structured_value: Mapped[dict | None] = mapped_column(_JSONB, nullable=True)
    source_type: Mapped[str] = mapped_column(String(32), nullable=False)
    source_message_id: Mapped[Optional[uuid.UUID]] = mapped_column(Uuid, nullable=True)
    confidence: Mapped[Optional[float]] = mapped_column(Numeric(4, 3), nullable=True)
    activation_mode: Mapped[str] = mapped_column(String(24), nullable=False)
    confirmation_status: Mapped[str] = mapped_column(String(16), nullable=False)
    sensitivity_level: Mapped[str] = mapped_column(String(16), nullable=False)
    status: Mapped[str] = mapped_column(String(16), nullable=False)
    valid_from: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    expires_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    supersedes_memory_id: Mapped[Optional[uuid.UUID]] = mapped_column(Uuid, nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )


__all__ = [
    "AgentMemoryItem",
]
