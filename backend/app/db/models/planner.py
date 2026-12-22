"""SQLAlchemy models for Phase 5 Planner MVP + Sync (C-01 subset).

Canonical §47/DATA_DICTIONARY shapes:
planning_proposals, planning_proposal_items, tasks, task_reminders,
sync_operations, sync_changes, sync_conflicts, idempotency_records.

task_recurrence_rules is modelled in task_recurrence_rules.py; its
RFC 5545 subset validation and wall-clock expansion live in
domains/planner/recurrence.py (B-11 safe documented defaults).

Schema is owned by Alembic (migrations/versions/0001_initial_schema.py
is the baseline for ALL models incl. Phase 4 agent tables, which had
no migration before Phase 5). Tests may still create_all on SQLite.
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone

from sqlalchemy import (
    BigInteger,
    Boolean,
    CHAR,
    CheckConstraint,
    DateTime,
    ForeignKeyConstraint,
    Identity,
    Index,
    Integer,
    JSON,
    SmallInteger,
    String,
    Text,
    UniqueConstraint,
    Uuid,
    event,
    func,
    select,
)
from sqlalchemy.dialects.postgresql import ARRAY, JSONB
from sqlalchemy.ext.compiler import compiles
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class _ColumnListSetNullForeignKey(ForeignKeyConstraint):
    """Composite ownership FK using PostgreSQL's column-list SET NULL.

    SQLite does not support ``ON DELETE SET NULL (column)``; its DDL compiler
    omits the cascade so test/dev ``create_all`` remains portable.
    """


@compiles(_ColumnListSetNullForeignKey, "sqlite")
def _compile_sqlite_column_list_fk(constraint, compiler, **kw):
    text = compiler.define_constraint_preamble(constraint, **kw)
    text += compiler.define_foreign_key_body(constraint, **kw)
    text += compiler.define_constraint_match(constraint)
    text += compiler.define_constraint_deferrability(constraint)
    return text


class PlanningProposal(Base):
    __tablename__ = "planning_proposals"
    __table_args__ = (
        UniqueConstraint("user_id", "id", name="uq_proposals_user_id_id"),
        _ColumnListSetNullForeignKey(
            ["agent_run_id", "user_id"], ["agent_runs.id", "agent_runs.user_id"],
            name="fk_proposals_agent_run", ondelete="SET NULL (agent_run_id)"),
        _ColumnListSetNullForeignKey(
            ["source_message_id", "user_id"],
            ["conversation_messages.id", "conversation_messages.user_id"],
            name="fk_proposals_source_message", ondelete="SET NULL (source_message_id)"),
        Index("ix_planning_proposals_user_updated_at", "user_id", "updated_at"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, index=True)
    agent_run_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    source_message_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    status: Mapped[str] = mapped_column(String(20), nullable=False, default="pending_approval", index=True)
    summary: Mapped[str] = mapped_column(Text, nullable=False, default="")
    version: Mapped[int] = mapped_column(BigInteger, nullable=False, default=1)
    expires_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    approved_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    rejected_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now, onupdate=_now)


class PlanningProposalItem(Base):
    __tablename__ = "planning_proposal_items"
    __table_args__ = (
        ForeignKeyConstraint(
            ["user_id", "proposal_id"], ["planning_proposals.user_id", "planning_proposals.id"],
            name="fk_proposal_items_proposal", ondelete="CASCADE"),
        CheckConstraint("position >= 0", name="ck_proposal_items_position_nonnegative"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, index=True)
    proposal_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, index=True)
    item_type: Mapped[str] = mapped_column(String(16), nullable=False)  # task | reminder
    payload: Mapped[dict] = mapped_column(JSON().with_variant(JSONB(), "postgresql"), nullable=False, default=dict)
    schema_version: Mapped[str] = mapped_column(String(40), nullable=False, default="1.0")
    position: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    validation_status: Mapped[str] = mapped_column(String(16), nullable=False, default="valid")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now)


class Task(Base):
    __tablename__ = "tasks"
    __table_args__ = (
        UniqueConstraint("user_id", "id", name="uq_tasks_user_id_id"),
        CheckConstraint("priority BETWEEN 1 AND 5", name="ck_tasks_priority_range"),
        CheckConstraint(
            "due_at IS NULL OR start_at IS NULL OR due_at >= start_at",
            name="ck_tasks_due_after_start"),
        Index("ix_tasks_user_status_due", "user_id", "status", "due_at"),
        Index("ix_tasks_user_updated_at", "user_id", "updated_at"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, index=True)
    title: Mapped[str] = mapped_column(String(240), nullable=False)
    description: Mapped[str | None] = mapped_column(Text, nullable=True)
    status: Mapped[str] = mapped_column(String(20), nullable=False, default="pending", index=True)
    priority: Mapped[int] = mapped_column(SmallInteger, nullable=False, default=3)
    start_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    due_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    timezone: Mapped[str] = mapped_column(String(64), nullable=False)
    all_day: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    source_type: Mapped[str] = mapped_column(String(24), nullable=False, default="user")
    source_reference: Mapped[dict | None] = mapped_column(JSON().with_variant(JSONB(), "postgresql"), nullable=True)
    version: Mapped[int] = mapped_column(BigInteger, nullable=False, default=1)
    completed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now, onupdate=_now)


class TaskReminder(Base):
    __tablename__ = "task_reminders"
    __table_args__ = (
        ForeignKeyConstraint(
            ["user_id", "task_id"], ["tasks.user_id", "tasks.id"],
            name="fk_reminders_task", ondelete="CASCADE"),
        Index("ix_reminders_task_remind", "task_id", "remind_at"),
        Index("ix_task_reminders_user_updated_at", "user_id", "updated_at"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, index=True)
    task_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, index=True)
    remind_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    timezone: Mapped[str] = mapped_column(String(64), nullable=False)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="scheduled", index=True)
    delivery_channel: Mapped[str] = mapped_column(String(20), nullable=False, default="android_local")
    reminder_type: Mapped[str] = mapped_column(String(20), nullable=False, default="custom")
    created_by: Mapped[str] = mapped_column(String(16), nullable=False, default="user")
    version: Mapped[int] = mapped_column(BigInteger, nullable=False, default=1)
    delivered_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    dismissed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now, onupdate=_now)


class SyncOperation(Base):
    """Inbound per-device submission record (idempotency anchor)."""

    __tablename__ = "sync_operations"
    __table_args__ = (
        UniqueConstraint("user_id", "device_id", "operation_id", name="uq_sync_ops_user_device_op"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, index=True)
    device_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    operation_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    entity_type: Mapped[str] = mapped_column(String(40), nullable=False)
    entity_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    operation: Mapped[str] = mapped_column(String(16), nullable=False)
    base_version: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    payload: Mapped[dict] = mapped_column(JSON().with_variant(JSONB(), "postgresql"), nullable=False, default=dict)
    payload_schema_version: Mapped[str] = mapped_column(String(40), nullable=False, default="1.0")
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="received", index=True)
    received_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now)
    processed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)


class SyncChange(Base):
    """Outbound per-user monotonic change log (pull stream)."""

    __tablename__ = "sync_changes"
    __table_args__ = (
        UniqueConstraint("user_id", "change_seq", name="uq_sync_changes_user_seq"),
        Index("ix_sync_changes_user_change_seq", "user_id", "change_seq"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, index=True)
    # Canonical (audit #1): BIGINT GENERATED BY DEFAULT AS IDENTITY on
    # PostgreSQL — one global monotonic server sequence; pull filters
    # per-user over it and UNIQUE(user_id, change_seq) is retained.
    # SQLite (test/dev only) has no identity columns: the before_insert
    # listener below emulates the same global sequence. Production is
    # PostgreSQL; the listener is a no-op there.
    change_seq: Mapped[int] = mapped_column(
        BigInteger().with_variant(Integer(), "sqlite"),
        Identity(always=False), nullable=False)
    entity_type: Mapped[str] = mapped_column(String(40), nullable=False)
    entity_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    entity_version: Mapped[int] = mapped_column(BigInteger, nullable=False)
    operation: Mapped[str] = mapped_column(String(16), nullable=False)  # upsert | delete
    payload: Mapped[dict | None] = mapped_column(JSON().with_variant(JSONB(), "postgresql"), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now)


@event.listens_for(SyncChange, "before_insert")
def _sync_change_seq_sqlite_emulation(mapper, connection, target) -> None:
    """SQLite-only global-sequence emulation (test/dev databases).

    PostgreSQL generates change_seq via GENERATED BY DEFAULT AS
    IDENTITY (migration 0002) and this hook returns immediately."""
    if connection.dialect.name != "sqlite":
        return
    if getattr(target, "change_seq", None) is not None:
        return
    current = connection.scalar(select(func.max(SyncChange.change_seq)))
    target.change_seq = int(current or 0) + 1


class SyncConflict(Base):
    __tablename__ = "sync_conflicts"

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, index=True)
    device_id: Mapped[uuid.UUID | None] = mapped_column(Uuid, nullable=True)
    entity_type: Mapped[str] = mapped_column(String(40), nullable=False)
    entity_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    base_version: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    server_version: Mapped[int] = mapped_column(BigInteger, nullable=False)
    client_version: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    conflicting_fields: Mapped[list] = mapped_column(
        JSON().with_variant(ARRAY(Text), "postgresql"),
        nullable=False, default=list,
    )
    server_snapshot: Mapped[dict] = mapped_column(JSON().with_variant(JSONB(), "postgresql"), nullable=False, default=dict)
    client_snapshot: Mapped[dict] = mapped_column(JSON().with_variant(JSONB(), "postgresql"), nullable=False, default=dict)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="open", index=True)
    resolution: Mapped[str | None] = mapped_column(String(20), nullable=True)
    resolved_snapshot: Mapped[dict | None] = mapped_column(JSON().with_variant(JSONB(), "postgresql"), nullable=True)
    resolved_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now)


class IdempotencyRecord(Base):
    """Generic endpoint/command idempotency store (canonical §47)."""

    __tablename__ = "idempotency_records"
    __table_args__ = (
        UniqueConstraint("user_id", "operation_scope", "idempotency_key", name="uq_idempotency_user_scope_key"),
        Index("ix_idempotency_records_status_expires_at", "status", "expires_at"),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, index=True)
    operation_scope: Mapped[str] = mapped_column(String(120), nullable=False)
    idempotency_key: Mapped[str] = mapped_column(String(160), nullable=False)
    request_hash: Mapped[str] = mapped_column(CHAR(64), nullable=False)
    status: Mapped[str] = mapped_column(String(16), nullable=False, default="processing")
    response_reference: Mapped[dict | None] = mapped_column(JSON().with_variant(JSONB(), "postgresql"), nullable=True)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False, default=_now, onupdate=_now)
