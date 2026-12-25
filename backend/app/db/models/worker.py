"""Durable Phase 5 background-worker persistence models.

PostgreSQL is the source of truth for job lifecycle, attempts, dead letters,
and periodic schedule state. Redis/Celery is only the broker/transport.
These are documented Phase 5 extension tables (not part of the 36 canonical
data-dictionary tables); ``outbox_events`` is extended additively.
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone

from sqlalchemy import (
    Boolean,
    CheckConstraint,
    DateTime,
    ForeignKeyConstraint,
    Index,
    Integer,
    JSON,
    SmallInteger,
    String,
    UniqueConstraint,
    Uuid,
    text,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base

_JSONB = JSON().with_variant(JSONB(), "postgresql")


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


JOB_STATUSES = (
    "pending", "queued", "running", "retry_wait",
    "succeeded", "dead_letter", "cancelled",
)
ACTIVE_JOB_STATUSES = ("pending", "queued", "running", "retry_wait")
TERMINAL_JOB_STATUSES = ("succeeded", "dead_letter", "cancelled")
ATTEMPT_OUTCOMES = ("started", "succeeded", "failed", "timed_out", "cancelled")
SCHEDULE_LAST_STATUSES = (
    "never", "scheduled", "queued", "running", "retry_wait",
    "succeeded", "dead_letter", "cancelled", "skipped_overlap",
)


class PeriodicScheduleState(Base):
    """periodic_schedules (Phase 5 extension). Fixed-interval UTC schedules."""

    __tablename__ = "periodic_schedules"
    __table_args__ = (
        CheckConstraint("interval_seconds > 0", name="ck_periodic_interval_positive"),
        CheckConstraint("overlap_policy IN ('skip', 'allow')", name="ck_periodic_overlap_policy"),
        CheckConstraint(
            "last_status IS NULL OR last_status IN ("
            "'never','scheduled','queued','running','retry_wait',"
            "'succeeded','dead_letter','cancelled','skipped_overlap')",
            name="ck_periodic_last_status",
        ),
        Index("ix_periodic_schedules_due", "enabled", "next_run_at"),
    )

    name: Mapped[str] = mapped_column(String(100), primary_key=True)
    job_type: Mapped[str] = mapped_column(String(100), nullable=False)
    interval_seconds: Mapped[int] = mapped_column(Integer, nullable=False)
    timezone: Mapped[str] = mapped_column(String(64), nullable=False, default="UTC", server_default="UTC")
    payload: Mapped[dict] = mapped_column(_JSONB, nullable=False, default=dict)
    enabled: Mapped[bool] = mapped_column(Boolean, nullable=False, default=True, server_default=text("true"))
    overlap_policy: Mapped[str] = mapped_column(
        String(16), nullable=False, default="skip", server_default="skip"
    )
    next_run_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    last_scheduled_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    last_run_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    last_completed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    last_job_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    last_status: Mapped[str | None] = mapped_column(String(24), nullable=True)
    lease_owner: Mapped[str | None] = mapped_column(String(120), nullable=True)
    lease_expires_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_now, server_default=text("(CURRENT_TIMESTAMP)")
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_now, onupdate=_now,
        server_default=text("(CURRENT_TIMESTAMP)"),
    )


class BackgroundJob(Base):
    """background_jobs (Phase 5 extension): durable execution state."""

    __tablename__ = "background_jobs"
    __table_args__ = (
        ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_jobs_user", ondelete="SET NULL"),
        ForeignKeyConstraint(
            ["schedule_name"], ["periodic_schedules.name"],
            name="fk_jobs_schedule", ondelete="SET NULL",
        ),
        UniqueConstraint("job_type", "idempotency_key", name="uq_jobs_type_idempotency"),
        UniqueConstraint("user_id", "id", name="uq_background_jobs_user_id_id"),
        CheckConstraint(
            "status IN ('pending','queued','running','retry_wait',"
            "'succeeded','dead_letter','cancelled')",
            name="ck_jobs_status",
        ),
        CheckConstraint("max_attempts > 0", name="ck_jobs_max_attempts_positive"),
        CheckConstraint("attempt_count >= 0", name="ck_jobs_attempt_count_nonneg"),
        Index("ix_jobs_status_available", "status", "available_at"),
        Index("ix_jobs_status_lease", "status", "lease_expires_at"),
        Index("ix_jobs_schedule_name", "schedule_name"),
        Index("ix_jobs_user_id", "user_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    job_type: Mapped[str] = mapped_column(String(100), nullable=False)
    queue: Mapped[str] = mapped_column(String(64), nullable=False, default="default", server_default="default")
    payload: Mapped[dict] = mapped_column(_JSONB, nullable=False, default=dict)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="pending")
    idempotency_key: Mapped[str | None] = mapped_column(String(200), nullable=True)
    max_attempts: Mapped[int] = mapped_column(SmallInteger, nullable=False, default=5)
    attempt_count: Mapped[int] = mapped_column(SmallInteger, nullable=False, default=0)
    available_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_now, server_default=text("(CURRENT_TIMESTAMP)")
    )
    started_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    finished_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    lease_owner: Mapped[str | None] = mapped_column(String(120), nullable=True)
    lease_expires_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    last_error_code: Mapped[str | None] = mapped_column(String(80), nullable=True)
    last_error_message: Mapped[str | None] = mapped_column(String(500), nullable=True)
    result: Mapped[dict | None] = mapped_column(_JSONB, nullable=True)
    correlation_id: Mapped[str | None] = mapped_column(String(100), nullable=True)
    schedule_name: Mapped[str | None] = mapped_column(String(100), nullable=True)
    scheduled_for: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_now, server_default=text("(CURRENT_TIMESTAMP)")
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_now, onupdate=_now,
        server_default=text("(CURRENT_TIMESTAMP)"),
    )


class JobAttempt(Base):
    """job_attempts (Phase 5 extension): persisted execution ledger."""

    __tablename__ = "job_attempts"
    __table_args__ = (
        ForeignKeyConstraint(["job_id"], ["background_jobs.id"], name="fk_attempts_job", ondelete="CASCADE"),
        UniqueConstraint("job_id", "attempt_no", name="uq_attempts_job_attempt"),
        CheckConstraint("attempt_no > 0", name="ck_attempts_number_positive"),
        CheckConstraint(
            "outcome IN ('started','succeeded','failed','timed_out','cancelled')",
            name="ck_attempts_outcome",
        ),
        Index("ix_attempts_job_id", "job_id"),
        Index("ix_attempts_outcome", "outcome"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    job_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    attempt_no: Mapped[int] = mapped_column(SmallInteger, nullable=False)
    worker_id: Mapped[str | None] = mapped_column(String(120), nullable=True)
    outcome: Mapped[str] = mapped_column(String(16), nullable=False, default="started")
    error_code: Mapped[str | None] = mapped_column(String(80), nullable=True)
    error_message: Mapped[str | None] = mapped_column(String(500), nullable=True)
    started_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_now, server_default=text("(CURRENT_TIMESTAMP)")
    )
    finished_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_now, server_default=text("(CURRENT_TIMESTAMP)")
    )


class JobDeadLetter(Base):
    """job_dead_letters (Phase 5 extension): durable dead-letter records."""

    __tablename__ = "job_dead_letters"
    __table_args__ = (
        ForeignKeyConstraint(["job_id"], ["background_jobs.id"], name="fk_dead_letters_job", ondelete="CASCADE"),
        CheckConstraint("attempts >= 0", name="ck_dead_letters_attempts_nonneg"),
        CheckConstraint("status IN ('open','reprocessed','discarded')", name="ck_dead_letters_status"),
        Index("ix_dead_letters_status_time", "status", "dead_lettered_at"),
        Index("ix_dead_letters_job_id", "job_id"),
        Index(
            "uq_dead_letters_open_job", "job_id", unique=True,
            postgresql_where=text("status = 'open'"),
            sqlite_where=text("status = 'open'"),
        ),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    job_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    job_type: Mapped[str] = mapped_column(String(100), nullable=False)
    queue: Mapped[str] = mapped_column(String(64), nullable=False)
    correlation_id: Mapped[str | None] = mapped_column(String(100), nullable=True)
    outbox_event_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    failure_code: Mapped[str] = mapped_column(String(80), nullable=False)
    failure_message: Mapped[str | None] = mapped_column(String(500), nullable=True)
    attempts: Mapped[int] = mapped_column(SmallInteger, nullable=False, default=0)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="open")
    dead_lettered_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_now, server_default=text("(CURRENT_TIMESTAMP)")
    )
    reprocessed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    reprocessed_by: Mapped[str | None] = mapped_column(String(120), nullable=True)
    reprocess_count: Mapped[int] = mapped_column(SmallInteger, nullable=False, default=0)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_now, server_default=text("(CURRENT_TIMESTAMP)")
    )


__all__ = [
    "ACTIVE_JOB_STATUSES",
    "ATTEMPT_OUTCOMES",
    "BackgroundJob",
    "JOB_STATUSES",
    "JobAttempt",
    "JobDeadLetter",
    "PeriodicScheduleState",
    "SCHEDULE_LAST_STATUSES",
    "TERMINAL_JOB_STATUSES",
]
