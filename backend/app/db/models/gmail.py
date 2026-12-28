"""Gmail domain models (Phase 6).

Canonical shape mirrors ``calendar_connections`` / ``calendar_sync_state``
but uses provider="gmail". Columns follow the same envelope-encryption pattern:
access/refresh token ciphertexts are AES-256-GCM wrapped by DEK stored in
``token_dek_ciphertext`` alongside ``token_key_version`` and ``token_expires_at``.
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone
from sqlalchemy import (
    Boolean,
    DateTime,
    ForeignKeyConstraint,
    Index,
    LargeBinary,
    String,
    Text,
    UniqueConstraint,
    func,
    text,
)
from sqlalchemy.dialects.postgresql import ARRAY
from sqlalchemy.orm import Mapped, mapped_column
from sqlalchemy.types import JSON

from app.db.base import Base

# granted_scopes is TEXT[] on PostgreSQL (canonical); JSON on SQLite (dev/test).
_TEXT_ARRAY = ARRAY(Text).with_variant(JSON(), "sqlite")


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class GmailConnection(Base):
    """Durable per-user Gmail connection record."""
    __tablename__ = "gmail_connections"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"],
                               name="fk_gmail_connections_user"),
        UniqueConstraint("user_id", "id", name="uq_gmail_connections_user_id_id"),
        Index("ix_gmail_connections_user_id", "user_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    provider: Mapped[str] = mapped_column(String(24), nullable=False, default="gmail")
    provider_account_id: Mapped[str | None] = mapped_column(String(255), nullable=True)
    account_email: Mapped[str | None] = mapped_column(String(320), nullable=True)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="connected")
    access_token_ciphertext: Mapped[bytes | None] = mapped_column(LargeBinary, nullable=True)
    refresh_token_ciphertext: Mapped[bytes | None] = mapped_column(LargeBinary, nullable=True)
    token_dek_ciphertext: Mapped[bytes | None] = mapped_column(LargeBinary, nullable=True)
    token_key_version: Mapped[str | None] = mapped_column(String(40), nullable=True)
    token_expires_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    granted_scopes: Mapped[list] = mapped_column(_TEXT_ARRAY, nullable=False, default=list)
    # Explicit user opt-in required before any outbound event written (Phase 6 mandatory rule).
    write_enabled: Mapped[bool] = mapped_column(
        Boolean, nullable=False, server_default=text("false")
    )
    connected_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    revoked_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    history_id: Mapped[str | None] = mapped_column(String(255), nullable=True)
    last_synced_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    last_error_code: Mapped[str | None] = mapped_column(String(80), nullable=True)


class GmailSyncState(Base):
    """Per-connection sync cursor state (history checkpoint, sync token, errors)."""
    __tablename__ = "gmail_sync_state"
    __table_args__ = (
        ForeignKeyConstraint(["user_id", "connection_id"],
                               ["gmail_connections.user_id", "gmail_connections.id"],
                               name="fk_gmail_sync_state_user"),
        UniqueConstraint("connection_id", "calendar_id",
                         name="uq_gmail_sync_state_connection_calendar"),
        Index("ix_gmail_sync_state_user_id", "user_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    connection_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    calendar_id: Mapped[str] = mapped_column(String(255), nullable=False)
    sync_token_ciphertext: Mapped[bytes | None] = mapped_column(LargeBinary, nullable=True)
    last_synced_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="idle")
    last_error_code: Mapped[str | None] = mapped_column(String(80), nullable=True)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )
