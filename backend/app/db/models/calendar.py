"""Calendar integration models (Phase 6).

Canonical shapes are DATA_DICTIONARY §47 / DATABASE_CONTRACT §47
(``calendar_connections``, ``calendar_sync_state``,
``calendar_sync_records``); the architecture §35.6 variant agrees except
where noted below. Composite ownership FKs follow the locked Phase 5
pattern ``(user_id, id)`` (ARCH-CONFLICT-01): every owner table carries
``UQ(user_id, id)`` so child tables can reference ``(user_id, parent_id)``
and ownership can never be crossed.

Additive columns beyond the dictionary (flagged for architect review,
Phase 6 report): ``token_dek_ciphertext`` (the wrapped per-connection DEK
of the envelope scheme — the dictionary's ``token_key_version`` alone
cannot hold it), ``write_enabled`` (the explicit user opt-in the Phase 6
brief requires before any write scope is requested), and
``local_version_at_sync`` on sync records (base local version used for
ETag conflict detection). ``calendar_id`` on the connection follows
architecture §35.6.
"""
from __future__ import annotations

import uuid
from datetime import datetime

from sqlalchemy import (
    BigInteger,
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

#: connection status values (DATA_DICTIONARY; architecture also lists
#: `disconnected`, which the API maps from `revoked` at disconnect time).
CONNECTION_STATUSES = ("connected", "expired", "revoked", "error")
#: sync-state status values.
SYNC_STATE_STATUSES = ("idle", "running", "error", "needs_full_sync")
#: sync-record status values.
SYNC_RECORD_STATUSES = ("pending", "synced", "conflict", "failed", "deleted")
SYNC_DIRECTIONS = ("to_google", "from_google", "bidirectional")


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class CalendarConnection(Base):
    __tablename__ = "calendar_connections"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_calendar_connections_user"),
        UniqueConstraint("user_id", "id", name="uq_calendar_connections_user_id_id"),
        Index("ix_calendar_connections_user_id", "user_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    provider: Mapped[str] = mapped_column(String(24), nullable=False, default="google")
    provider_account_id: Mapped[str | None] = mapped_column(String(255), nullable=True)
    account_email: Mapped[str | None] = mapped_column(String(320), nullable=True)
    # Selected calendar (architecture §35.6). Per-calendar sync cursors
    # live in calendar_sync_state.
    calendar_id: Mapped[str | None] = mapped_column(String(255), nullable=True)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="connected")
    # Envelope-encrypted token ciphertexts (nonce || AES-256-GCM), keys
    # never in the DB: only the KEK-wrapped DEK is stored.
    access_token_ciphertext: Mapped[bytes | None] = mapped_column(LargeBinary, nullable=True)
    refresh_token_ciphertext: Mapped[bytes | None] = mapped_column(LargeBinary, nullable=True)
    token_dek_ciphertext: Mapped[bytes | None] = mapped_column(LargeBinary, nullable=True)
    token_key_version: Mapped[str | None] = mapped_column(String(40), nullable=True)
    token_expires_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    granted_scopes: Mapped[list] = mapped_column(_TEXT_ARRAY, nullable=False, default=list)
    # Explicit user opt-in required before a write scope may be requested
    # or any outbound event written (Phase 6 mandatory rule).
    write_enabled: Mapped[bool] = mapped_column(
        Boolean, nullable=False, default=False, server_default=text("false")
    )
    connected_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    revoked_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )


class CalendarSyncState(Base):
    __tablename__ = "calendar_sync_state"
    __table_args__ = (
        ForeignKeyConstraint(
            ["user_id", "connection_id"],
            ["calendar_connections.user_id", "calendar_connections.id"],
            name="fk_calendar_sync_state_connection",
        ),
        UniqueConstraint("connection_id", "calendar_id", name="uq_calendar_sync_state_connection_calendar"),
        Index("ix_calendar_sync_state_user_id", "user_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    connection_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    calendar_id: Mapped[str] = mapped_column(String(255), nullable=False)
    # Provider sync token, encrypted at rest (canonical). NULL until the
    # first full sync completes; saved ONLY after a fully committed batch.
    sync_token_ciphertext: Mapped[bytes | None] = mapped_column(LargeBinary, nullable=True)
    last_synced_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="idle")
    last_error_code: Mapped[str | None] = mapped_column(String(80), nullable=True)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )


class CalendarSyncRecord(Base):
    __tablename__ = "calendar_sync_records"
    __table_args__ = (
        ForeignKeyConstraint(
            ["user_id", "connection_id"],
            ["calendar_connections.user_id", "calendar_connections.id"],
            name="fk_calendar_sync_records_connection",
        ),
        ForeignKeyConstraint(
            ["user_id", "task_id"],
            ["tasks.user_id", "tasks.id"],
            name="fk_calendar_sync_records_task",
        ),
        # Partial uniques (canonical §47): one mapping per remote event and
        # per local task within a connection, WHERE the key is present.
        Index(
            "uq_calendar_sync_records_conn_remote", "connection_id", "remote_event_id",
            unique=True,
            postgresql_where=text("remote_event_id IS NOT NULL"),
            sqlite_where=text("remote_event_id IS NOT NULL"),
        ),
        Index(
            "uq_calendar_sync_records_conn_task", "connection_id", "task_id",
            unique=True,
            postgresql_where=text("task_id IS NOT NULL"),
            sqlite_where=text("task_id IS NOT NULL"),
        ),
        Index("ix_calendar_sync_records_user_status", "user_id", "status"),
        Index("ix_calendar_sync_records_connection_status", "connection_id", "status"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    connection_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    task_id: Mapped[uuid.UUID | None] = mapped_column(nullable=True)
    remote_event_id: Mapped[str | None] = mapped_column(String(255), nullable=True)
    direction: Mapped[str] = mapped_column(String(12), nullable=False)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="pending")
    # Remote ETag / provider version at last successful sync.
    provider_version: Mapped[str | None] = mapped_column(String(255), nullable=True)
    # Local task version at last sync with this record — the base for
    # ETag conflict detection (local changed iff task.version differs).
    local_version_at_sync: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    last_synced_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    error_code: Mapped[str | None] = mapped_column(String(80), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )
