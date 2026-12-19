"""Storage quotas, objects and reservations (DATA_DICTIONARY §Storage).

``storage_objects``: composite FK ``(user_id, id)`` for referencing.
``storage_reservations``: composite FK ``(user_id, storage_object_id)`` -> storage_objects.
"""
from __future__ import annotations

import uuid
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
    """storage_quotas (DATA_DICTIONARY §Storage). PK = user_id (5 GiB locked)."""

    __tablename__ = "storage_quotas"
    __table_args__ = (
        UniqueConstraint("user_id", "quota_bytes", name="uq_storage_quota_user_quota"),
        CheckConstraint(
            "used_bytes >= 0 AND reserved_bytes >= 0 AND used_bytes + reserved_bytes <= quota_bytes",
            name="ck_storage_used_reserved_total",
        ),
    )

    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True)
    quota_bytes: Mapped[int] = mapped_column(BigInteger, nullable=False)
    used_bytes: Mapped[int] = mapped_column(BigInteger, nullable=False)
    reserved_bytes: Mapped[int] = mapped_column(BigInteger, nullable=False)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)


class StorageObject(Base):
    """storage_objects (DATA_DICTIONARY §Storage)."""

    __tablename__ = "storage_objects"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_storage_object_user"),
        UniqueConstraint("user_id", "object_key", name="uq_storage_object_user_key"),
        UniqueConstraint("user_id", "id", name="uq_storage_object_user_id"),
        CheckConstraint("size_bytes >= 0", name="ck_storage_object_size_nonneg"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    object_key: Mapped[str] = mapped_column(String(512), nullable=False)
    original_name: Mapped[Optional[str]] = mapped_column(String(255), nullable=True)
    mime_type: Mapped[Optional[str]] = mapped_column(String(160), nullable=True)
    size_bytes: Mapped[int] = mapped_column(BigInteger, nullable=False)
    checksum_sha256: Mapped[Optional[str]] = mapped_column(CHAR(64), nullable=True)
    status: Mapped[str] = mapped_column(String(20), nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)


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
        UniqueConstraint("user_id", "expected_bytes", name="uq_reservation_user_expected"),
        CheckConstraint("expected_bytes > 0", name="ck_reservation_expected_bytes_positive"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    expected_bytes: Mapped[int] = mapped_column(BigInteger, nullable=False)
    status: Mapped[str] = mapped_column(String(16), nullable=False)
    storage_object_id: Mapped[Optional[uuid.UUID]] = mapped_column(Uuid, nullable=True)
    expires_at: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)


__all__ = ["StorageQuota", "StorageObject", "StorageReservation"]
