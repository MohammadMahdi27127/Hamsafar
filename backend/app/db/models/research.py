"""Search & Research extension models (Phase 7).

Additive extension tables beyond the canonical 36-table contract. Reuse the
existing ``background_jobs``/``outbox_events``/``agent_runs``/``agent_run_events``
infrastructure for durable execution, progress events and SSE replay; these
tables hold only Research-specific metadata, sources and evidence.
Ownership uses the locked composite ``(user_id, id)`` FK pattern.
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone

import sqlalchemy as sa
from sqlalchemy import (
    Boolean,
    DateTime,
    ForeignKeyConstraint,
    Index,
    String,
    Text,
    UniqueConstraint,
    Uuid,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


def _utcnow() -> datetime:
    return datetime.now(timezone.utc)


class ResearchJobRecord(Base):
    """Research metadata tied 1:1 to a durable ``background_jobs`` row."""

    __tablename__ = "research_jobs"
    __table_args__ = (
        UniqueConstraint("user_id", "id", name="uq_research_jobs_user_id_id"),
        UniqueConstraint("user_id", "job_id", name="uq_research_jobs_user_id_job_id"),
        ForeignKeyConstraint(
            ["user_id"], ["users.id"], name="fk_research_jobs_user", ondelete="CASCADE"
        ),
        ForeignKeyConstraint(
            ["user_id", "job_id"],
            ["background_jobs.user_id", "background_jobs.id"],
            name="fk_research_jobs_background_job",
            ondelete="CASCADE",
        ),
        ForeignKeyConstraint(
            ["user_id", "agent_run_id"],
            ["agent_runs.user_id", "agent_runs.id"],
            name="fk_research_jobs_agent_run",
            ondelete="SET NULL",
        ),
        Index("ix_research_jobs_user_id_created", "user_id", "created_at"),
        Index("ix_research_jobs_state", "state"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    job_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    agent_run_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    mode: Mapped[str] = mapped_column(String(32), nullable=False)
    query: Mapped[str] = mapped_column(Text, nullable=False)
    constraints_json: Mapped[str] = mapped_column(Text, nullable=False, default="{}")
    limits_json: Mapped[str] = mapped_column(Text, nullable=False, default="{}")
    state: Mapped[str] = mapped_column(String(32), nullable=False, default="pending")
    checkpoint_json: Mapped[str] = mapped_column(Text, nullable=False, default="{}")
    result_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    warnings_json: Mapped[str] = mapped_column(Text, nullable=False, default="[]")
    partial: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    usage_json: Mapped[str] = mapped_column(Text, nullable=False, default="{}")
    cancel_requested: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utcnow,
        server_default=sa.text("(CURRENT_TIMESTAMP)"),
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utcnow,
        onupdate=_utcnow, server_default=sa.text("(CURRENT_TIMESTAMP)"),
    )
    finished_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)


class ResearchSourceRecord(Base):
    """Verified source snapshot for a research job (immutable content hash)."""

    __tablename__ = "research_sources"
    __table_args__ = (
        UniqueConstraint("user_id", "id", name="uq_research_sources_user_id_id"),
        UniqueConstraint("user_id", "job_id", "url", name="uq_research_sources_job_url"),
        ForeignKeyConstraint(
            ["user_id"], ["users.id"], name="fk_research_sources_user", ondelete="CASCADE"
        ),
        ForeignKeyConstraint(
            ["user_id", "job_id"],
            ["research_jobs.user_id", "research_jobs.job_id"],
            name="fk_research_sources_job",
            ondelete="CASCADE",
        ),
        Index("ix_research_sources_user_job", "user_id", "job_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    job_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    url: Mapped[str] = mapped_column(Text, nullable=False)
    domain: Mapped[str] = mapped_column(String(255), nullable=False)
    title: Mapped[str] = mapped_column(String(500), nullable=False, default="")
    content_type: Mapped[str] = mapped_column(String(120), nullable=False, default="")
    retrieved_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    content_hash: Mapped[str] = mapped_column(String(64), nullable=False, default="")
    extraction_json: Mapped[str] = mapped_column(Text, nullable=False, default="{}")
    status: Mapped[str] = mapped_column(String(32), nullable=False, default="fetched")
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utcnow,
        server_default=sa.text("(CURRENT_TIMESTAMP)"),
    )


class ResearchEvidenceRecord(Base):
    """Claim/evidence/passage link bound to a specific source snapshot."""

    __tablename__ = "research_evidence"
    __table_args__ = (
        UniqueConstraint("user_id", "id", name="uq_research_evidence_user_id_id"),
        UniqueConstraint("user_id", "job_id", "evidence_key", name="uq_research_evidence_job_key"),
        ForeignKeyConstraint(
            ["user_id"], ["users.id"], name="fk_research_evidence_user", ondelete="CASCADE"
        ),
        ForeignKeyConstraint(
            ["user_id", "job_id"],
            ["research_jobs.user_id", "research_jobs.job_id"],
            name="fk_research_evidence_job",
            ondelete="CASCADE",
        ),
        ForeignKeyConstraint(
            ["user_id", "source_id"],
            ["research_sources.user_id", "research_sources.id"],
            name="fk_research_evidence_source",
            ondelete="CASCADE",
        ),
        Index("ix_research_evidence_user_job", "user_id", "job_id"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    job_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    source_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    evidence_key: Mapped[str] = mapped_column(String(40), nullable=False)
    claim: Mapped[str] = mapped_column(Text, nullable=False, default="")
    passage: Mapped[str] = mapped_column(Text, nullable=False)
    verification_status: Mapped[str] = mapped_column(String(32), nullable=False)
    locator: Mapped[str | None] = mapped_column(String(120), nullable=True)
    observed_at: Mapped[str | None] = mapped_column(String(64), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utcnow,
        server_default=sa.text("(CURRENT_TIMESTAMP)"),
    )
