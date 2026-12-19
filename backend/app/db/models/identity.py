"""Identity domain models: sessions, session_token_history, user_preferences.

Canonical shapes: DATA_DICTIONARY.md "Identity & access" (architecture §47).
Composite ownership FKs follow the locked ``(user_id, id)`` pattern
(ARCH-CONFLICT-01): every parent table referenced by composite FK carries
``UQ(user_id, id)`` (users, devices, sessions already have UQ in migrations).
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
    Numeric,
    String,
    Text,
    UniqueConstraint,
    Uuid,
    JSON,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base

_JSONB = JSON().with_variant(JSONB(), "postgresql")


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class Session(Base):
    """Sessions (DATA_DICTIONARY §Identity).

    ``device_id`` is a composite FK to ``devices(user_id, id)``.
    """

    __tablename__ = "sessions"
    __table_args__ = (
        UniqueConstraint("user_id", "id", name="uq_sessions_user_id_id"),
        UniqueConstraint("refresh_token_hash", name="uq_sessions_refresh_token_hash"),
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_sessions_user"),
        ForeignKeyConstraint(
            ["user_id", "device_id"],
            ["devices.user_id", "devices.id"],
            name="fk_sessions_device",
        ),
        CheckConstraint("expires_at > created_at", name="ck_sessions_expires_after_created"),
        Index("ix_sessions_user_id", "user_id"),
        Index("ix_sessions_user_status_expires_at", "user_id", "status", "expires_at"),
        Index("ix_sessions_token_family_status", "token_family_id", "status"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    device_id: Mapped[Optional[uuid.UUID]] = mapped_column(Uuid, nullable=True)
    token_family_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    refresh_token_hash: Mapped[str] = mapped_column(Text, nullable=False)
    status: Mapped[str] = mapped_column(String(16), nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    last_used_at: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)
    revoked_at: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)
    revoke_reason: Mapped[Optional[str]] = mapped_column(String(80), nullable=True)


class SessionTokenHistory(Base):
    """session_token_history (DATA_DICTIONARY §Identity)."""

    __tablename__ = "session_token_history"
    __table_args__ = (
        UniqueConstraint("token_hash", name="uq_sth_token_hash"),
        ForeignKeyConstraint(
            ["user_id", "session_id"],
            ["sessions.user_id", "sessions.id"],
            name="fk_sth_session",
        ),
        Index("ix_sth_user_session", "user_id", "session_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    session_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    token_family_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    token_hash: Mapped[str] = mapped_column(Text, nullable=False)
    consumed_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    replaced_by_hash: Mapped[Optional[str]] = mapped_column(Text, nullable=True)


class UserPreference(Base):
    """user_preferences (DATA_DICTIONARY §Identity)."""

    __tablename__ = "user_preferences"
    __table_args__ = (
        UniqueConstraint("user_id", "preference_key", name="uq_user_preferences_user_key"),
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_user_preferences_user"),
        ForeignKeyConstraint(
            ["user_id", "memory_item_id"],
            ["agent_memory_items.user_id", "agent_memory_items.id"],
            name="fk_up_memory",
        ),
        CheckConstraint(
            "confidence IS NULL OR (confidence >= 0 AND confidence <= 1)",
            name="ck_up_confidence",
        ),
        Index("ix_up_user_id", "user_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    preference_key: Mapped[str] = mapped_column(String(120), nullable=False)
    value: Mapped[dict] = mapped_column(_JSONB, nullable=False)
    source: Mapped[str] = mapped_column(String(20), nullable=False)
    confidence: Mapped[Optional[float]] = mapped_column(Numeric(4, 3), nullable=True)
    memory_item_id: Mapped[Optional[uuid.UUID]] = mapped_column(Uuid, nullable=True)
    confirmation_status: Mapped[str] = mapped_column(String(16), nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )


__all__ = ["Session", "SessionTokenHistory", "UserPreference"]
