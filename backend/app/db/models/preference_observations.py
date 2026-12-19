"""Preference observations (DATA_DICTIONARY §UserPreferences).

``preference_observations``: composite FKs ``(user_id, memory_item_id)`` -> agent_memory_items
and ``(user_id, source_message_id)`` -> conversation_messages.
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
    UniqueConstraint,
    Uuid,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column
from app.db.base import Base


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class PreferenceObservation(Base):
    """preference_observations (DATA_DICTIONARY §UserPreferences)."""

    __tablename__ = "preference_observations"
    __table_args__ = (
        ForeignKeyConstraint(
            ["user_id", "memory_item_id"],
            ["agent_memory_items.user_id", "agent_memory_items.id"],
            name="fk_po_memory",
        ),
        ForeignKeyConstraint(
            ["user_id", "source_message_id"],
            ["conversation_messages.user_id", "conversation_messages.id"],
            name="fk_po_source_msg",
        ),
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_po_user"),
        CheckConstraint(
            "confidence IS NULL OR (confidence >= 0 AND confidence <= 1)",
            name="ck_po_confidence",
        ),
        Index("ix_po_user_id", "user_id"),
        Index("ix_po_user_key", "user_id", "preference_key"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    memory_item_id: Mapped[Optional[uuid.UUID]] = mapped_column(Uuid, nullable=True)
    source_message_id: Mapped[Optional[uuid.UUID]] = mapped_column(Uuid, nullable=True)
    preference_key: Mapped[str] = mapped_column(String(120), nullable=False)
    observed_value: Mapped[dict] = mapped_column(JSON().with_variant(JSONB(), "postgresql"), nullable=False)
    confidence: Mapped[Optional[float]] = mapped_column(Numeric(4, 3), nullable=True)
    observed_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    evaluation_status: Mapped[str] = mapped_column(String(20), nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )

__all__ = ["PreferenceObservation"]
