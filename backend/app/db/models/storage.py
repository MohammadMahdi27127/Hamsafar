"""Storage quotas, objects and reservations (DATA_DICTIONARY §Storage).

``storage_objects``: composite FK ``(user_id, id)`` for referencing.
``storage_reservations``: composite FK ``(user_id, storage_object_id)`` -> storage_objects.
"""
from __future__ import annotations

import uuid
import sqlalchemy as sa
from datetime import datetime
from typing import Optional

from sqlalchemy import (
    BigInteger,
    CHAR,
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


class StorageQuota(Base):
    """storage_quotas (DATA_DICTIONARY §Storage). PK = user_id. Elastic quota: quota_bytes NULL = no per-user limit."""

    __tablename__ = "storage_quotas"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_storage_quota_user"),
        CheckConstraint(
            "used_bytes >= 0 AND reserved_bytes >= 0 AND (quota_bytes IS NULL OR used_bytes + reserved_bytes <= quota_bytes)",
            name="ck_storage_used_reserved_total",
        ),
        Index("ix_storage_quota_user", "user_id"),
    )

    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True)
    quota_bytes: Mapped[Optional[int]] = mapped_column(BigInteger, nullable=True)
    used_bytes: Mapped[int] = mapped_column(BigInteger, nullable=False, server_default=sa.text('0'))
    reserved_bytes: Mapped[int] = mapped_column(BigInteger, nullable=False, server_default=sa.text('0'))
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )


class StorageObject(Base):
    """storage_objects (DATA_DICTIONARY §Storage)."""

    __tablename__ = "storage_objects"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_storage_object_user"),
        UniqueConstraint("object_key", name="uq_storage_object_object_key"),
        UniqueConstraint("user_id", "id", name="uq_storage_object_user_id"),
        CheckConstraint("size_bytes >= 0", name="ck_storage_object_size_nonneg"),
        Index("ix_storage_object_user_id", "user_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    object_key: Mapped[str] = mapped_column(String(512), nullable=False)
    original_name: Mapped[Optional[str]] = mapped_column(String(255), nullable=True)
    mime_type: Mapped[Optional[str]] = mapped_column(String(160), nullable=True)
    size_bytes: Mapped[int] = mapped_column(BigInteger, nullable=False)
    checksum_sha256: Mapped[Optional[str]] = mapped_column(CHAR(64), nullable=True)
    status: Mapped[str] = mapped_column(String(20), nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    deleted_at: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)


class StorageReservation(Base):
    """storage_reservations (DATA_DICTIONARY §Storage)."""

    __tablename__ = "storage_reservations"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_reservation_user"),
        ForeignKeyConstraint(
            ["user_id", "storage_object_id"],
            ["storage_objects.user_id", "storage_objects.id"],
            name="fk_reservation_storage_object",
        ),
        CheckConstraint("expected_bytes > 0", name="ck_reservation_expected_bytes_positive"),
        Index("ix_reservation_user_id", "user_id"),
        Index("ix_storage_reservations_status_expires_at", "status", "expires_at"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    expected_bytes: Mapped[int] = mapped_column(BigInteger, nullable=False)
    status: Mapped[str] = mapped_column(String(16), nullable=False)
    storage_object_id: Mapped[Optional[uuid.UUID]] = mapped_column(Uuid, nullable=True)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")
    )


__all__ = ["StorageQuota", "StorageObject", "StorageReservation"]
