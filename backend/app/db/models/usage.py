"""Usage events (DATA_DICTIONARY §Operations)."""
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
    Uuid,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base

_JSONB = JSON().with_variant(JSONB(), "postgresql")


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class UsageEvent(Base):
    """usage_events (DATA_DICTIONARY §Operations)."""

    __tablename__ = "usage_events"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_usage_user"),
        CheckConstraint("quantity IS NULL OR (quantity >= 0)", name="ck_usage_quantity_nonneg"),
        Index("ix_usage_user_id", "user_id"),
        Index("ix_usage_user_occurred", "user_id", "occurred_at"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    event_type: Mapped[str] = mapped_column(String(80), nullable=False)
    resource: Mapped[Optional[str]] = mapped_column(String(80), nullable=True)
    quantity: Mapped[Optional[float]] = mapped_column(Numeric(20, 6), nullable=True)
    unit: Mapped[Optional[str]] = mapped_column(String(32), nullable=True)
    event_metadata: Mapped[dict | None] = mapped_column(_JSONB, nullable=True, name="metadata")
    occurred_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )


__all__ = ["UsageEvent"]
