"""Scanner models (Phase 7, Appendix B).

Canonical shapes are DATA_DICTIONARY §Scanner (``scanner_reports``,
``scanner_findings``), identical to architecture §47.4. Composite
ownership follows the locked ``(user_id, id)`` pattern
(ARCH-CONFLICT-01): ``scanner_reports`` carries ``UQ(user_id, id)`` so
findings reference ``(user_id, report_id)`` and ownership can never be
crossed; ``device_id`` is a composite FK to ``devices(user_id, id)``.

Privacy boundary (B.11): the backend stores only summaries and
minimal/redacted findings. Raw file names, full paths, file contents
and granular usage history are local-only by contract and are rejected
by the service layer if a client tries to sync them as evidence.
"""
from __future__ import annotations

import uuid
from datetime import datetime

from sqlalchemy import (
    CheckConstraint,
    DateTime,
    ForeignKeyConstraint,
    Index,
    Numeric,
    String,
    Text,
    UniqueConstraint,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column
from sqlalchemy.types import JSON

from app.db.base import Base
from app.db.models.agent import _now

_JSONB = JSON().with_variant(JSONB(), "postgresql")

REPORT_TYPES = ("inventory", "permissions", "storage", "hygiene")
REPORT_STATUSES = ("queued", "running", "completed", "partial", "failed", "cancelled")
FINDING_SEVERITIES = ("info", "low", "medium", "high", "critical")
FINDING_STATUSES = ("open", "acknowledged", "resolved", "dismissed")


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


def _enum_check(name: str, column: str, values: tuple[str, ...]) -> CheckConstraint:
    allowed = ", ".join(f"'{value}'" for value in values)
    return CheckConstraint(f"{column} IN ({allowed})", name=name)


class ScannerReport(Base):
    __tablename__ = "scanner_reports"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_scanner_reports_user"),
        ForeignKeyConstraint(["user_id", "device_id"], ["devices.user_id", "devices.id"],
                             name="fk_scanner_reports_device"),
        UniqueConstraint("user_id", "id", name="uq_scanner_reports_user_id_id"),
        _enum_check("ck_scanner_reports_type", "report_type", REPORT_TYPES),
        _enum_check("ck_scanner_reports_status", "status", REPORT_STATUSES),
        Index("ix_scanner_reports_user_created", "user_id", "created_at"),
        Index("ix_scanner_reports_user_status_created", "user_id", "status", "created_at"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    device_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    report_type: Mapped[str] = mapped_column(String(32), nullable=False)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="queued")
    summary: Mapped[dict | None] = mapped_column(_JSONB, nullable=True)
    started_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    completed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now)


class ScannerFinding(Base):
    __tablename__ = "scanner_findings"
    __table_args__ = (
        ForeignKeyConstraint(["user_id", "report_id"],
                             ["scanner_reports.user_id", "scanner_reports.id"],
                             name="fk_scanner_findings_report"),
        _enum_check("ck_scanner_findings_severity", "severity", FINDING_SEVERITIES),
        _enum_check("ck_scanner_findings_status", "status", FINDING_STATUSES),
        CheckConstraint("confidence IS NULL OR (confidence >= 0 AND confidence <= 1)",
                        name="ck_scanner_findings_confidence"),
        Index("ix_scanner_findings_user_report", "user_id", "report_id", "created_at"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    report_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    category: Mapped[str] = mapped_column(String(32), nullable=False)
    severity: Mapped[str] = mapped_column(String(16), nullable=False)
    title: Mapped[str] = mapped_column(String(240), nullable=False)
    description: Mapped[str | None] = mapped_column(Text, nullable=True)
    evidence: Mapped[dict | None] = mapped_column(_JSONB, nullable=True)
    confidence: Mapped[float | None] = mapped_column(Numeric(4, 3), nullable=True)
    recommendation: Mapped[dict | None] = mapped_column(_JSONB, nullable=True)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="open")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False,
                                                default=_now, onupdate=_now)
