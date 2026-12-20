"""Task recurrence rules (DATA_DICTIONARY §Planner).

``task_recurrence_rules``: composite FK ``(user_id, task_id)`` -> ``tasks(user_id, id)``.
"""
from __future__ import annotations

import uuid
from datetime import datetime
from typing import Optional

import sqlalchemy as sa
from sqlalchemy import (
    BigInteger,
    CheckConstraint,
    DateTime,
    ForeignKeyConstraint,
    Index,
    JSON,
    String,
    UniqueConstraint,
    Uuid,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column
from app.db.base import Base


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class TaskRecurrenceRule(Base):
    """task_recurrence_rules (DATA_DICTIONARY §Planner)."""

    __tablename__ = "task_recurrence_rules"
    __table_args__ = (
        ForeignKeyConstraint(
            ["user_id", "task_id"],
            ["tasks.user_id", "tasks.id"],
            name="fk_recurrence_task",
        ),
        UniqueConstraint("task_id", name="uq_recurrence_task_id"),
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_recurrence_user"),
        CheckConstraint(
            "ends_at IS NULL OR ends_at >= starts_at",
            name="ck_recurrence_ends_after_starts",
        ),
        Index("ix_recurrence_user_id", "user_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    task_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    rrule: Mapped[str] = mapped_column(String(500), nullable=False)
    timezone: Mapped[str] = mapped_column(String(64), nullable=False)
    version: Mapped[int] = mapped_column(BigInteger, nullable=False, default=1, server_default=sa.text("1"))
    starts_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    ends_at: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)
    exceptions: Mapped[list] = mapped_column(
        JSON().with_variant(JSONB(), "postgresql"),
        nullable=False,
        default=list,
        server_default=sa.text("'[]'"),
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)"), onupdate=lambda: datetime.now(timezone.utc)
    )

__all__ = ["TaskRecurrenceRule"]
