"""SMS Intelligence domain models (Phase 7).

Additive extension tables beyond the canonical 36-table contract. Ownership
follows the locked composite ``(user_id, id)`` pattern: every child references
its parent through ``(user_id, parent_id)`` so cross-user access is rejected
at the database layer as well as the service layer.
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone

import sqlalchemy as sa
from sqlalchemy import (
    Boolean,
    DateTime,
    Enum,
    ForeignKeyConstraint,
    Index,
    String,
    Text,
    UniqueConstraint,
    Uuid,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base
from app.feature.sms.sms_models import SmsRuleStatus


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


def _utcnow() -> datetime:
    return datetime.now(timezone.utc)


class SmsMonitoringRule(Base):
    """Monitoring rule (device-executed; backend stores the specification)."""

    __tablename__ = "sms_monitoring_rules"
    __table_args__ = (
        UniqueConstraint("user_id", "id", name="uq_sms_monitoring_rules_user_id_id"),
        ForeignKeyConstraint(
            ["user_id"], ["users.id"], name="fk_sms_monitoring_rules_user",
            ondelete="CASCADE",
        ),
        Index("ix_sms_monitoring_rules_user_id", "user_id"),
        Index("ix_sms_monitoring_rules_user_status", "user_id", "status"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    name: Mapped[str] = mapped_column(String(255), nullable=False)
    status: Mapped[SmsRuleStatus] = mapped_column(
        Enum(SmsRuleStatus, name="smsrulestatus"),
        nullable=False,
        default=SmsRuleStatus.proposed,
    )
    spec_json: Mapped[str] = mapped_column(Text, nullable=False)
    version: Mapped[int] = mapped_column(nullable=False, default=1)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utcnow,
        server_default=sa.text("(CURRENT_TIMESTAMP)"),
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utcnow,
        onupdate=_utcnow, server_default=sa.text("(CURRENT_TIMESTAMP)"),
    )
    last_execution_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    match_count: Mapped[int] = mapped_column(nullable=False, default=0)


class SmsMonitoringHistory(Base):
    """On-device match/execution history uploaded for a rule."""

    __tablename__ = "sms_monitoring_history"
    __table_args__ = (
        UniqueConstraint("user_id", "id", name="uq_sms_monitoring_history_user_id_id"),
        ForeignKeyConstraint(
            ["user_id", "rule_id"],
            ["sms_monitoring_rules.user_id", "sms_monitoring_rules.id"],
            name="fk_sms_monitoring_history_rule",
            ondelete="CASCADE",
        ),
        Index("ix_sms_monitoring_history_user_id", "user_id"),
        Index("ix_sms_monitoring_history_rule_id", "rule_id"),
        Index("ix_sms_monitoring_history_message_fingerprint", "message_fingerprint"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    rule_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    message_fingerprint: Mapped[str] = mapped_column(String(64), nullable=False)
    received_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    outcome: Mapped[str] = mapped_column(String(50), nullable=False)
    matched_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True), nullable=True
    )
    extraction_summary: Mapped[str] = mapped_column(Text, nullable=False, default="")
    notification_sent: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    proposal_created: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    proposal_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)


class SmsExtractionFeedback(Base):
    """User feedback on an extraction outcome (never stores raw SMS content)."""

    __tablename__ = "sms_extraction_feedback"
    __table_args__ = (
        ForeignKeyConstraint(
            ["user_id", "match_id"],
            ["sms_monitoring_history.user_id", "sms_monitoring_history.id"],
            name="fk_sms_extraction_feedback_match",
            ondelete="CASCADE",
        ),
        Index("ix_sms_extraction_feedback_user_id", "user_id"),
        Index("ix_sms_extraction_feedback_match_id", "match_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    match_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    feedback_type: Mapped[str] = mapped_column(String(50), nullable=False)
    feedback_note: Mapped[str | None] = mapped_column(Text, nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utcnow,
        server_default=sa.text("(CURRENT_TIMESTAMP)"),
    )


__all__ = [
    "SmsMonitoringRule",
    "SmsMonitoringHistory",
    "SmsExtractionFeedback",
]
