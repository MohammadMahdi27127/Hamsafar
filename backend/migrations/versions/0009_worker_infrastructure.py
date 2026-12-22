"""Migration 0009: durable background worker infrastructure (Phase 5).

Additive only; historical migrations 0001-0008 are untouched. Extends the
canonical outbox with lease ownership fields and adds documented Phase 5
extension tables for jobs, attempts, dead letters, and periodic schedules.
Revision ID: 0009_worker_infrastructure
Depends on: 0008_contract_parity
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql

revision: str = "0009_worker_infrastructure"
down_revision: Union[str, None] = "0008_contract_parity"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

_JSONB = sa.JSON().with_variant(postgresql.JSONB(), "postgresql")
_Uuid = sa.Uuid
_NOW = sa.text("(CURRENT_TIMESTAMP)")


def _ts(name: str, nullable: bool = True) -> sa.Column:
    return sa.Column(name, sa.DateTime(timezone=True), nullable=nullable)


def upgrade() -> None:
    with op.batch_alter_table("outbox_events") as batch_op:
        batch_op.add_column(sa.Column("locked_by", sa.String(length=120), nullable=True))
        batch_op.add_column(sa.Column("lease_expires_at", sa.DateTime(timezone=True), nullable=True))
    op.create_index("ix_outbox_status_lease", "outbox_events", ["status", "lease_expires_at"])

    op.create_table(
        "periodic_schedules",
        sa.Column("name", sa.String(length=100), nullable=False),
        sa.Column("job_type", sa.String(length=100), nullable=False),
        sa.Column("interval_seconds", sa.Integer(), nullable=False),
        sa.Column("timezone", sa.String(length=64), nullable=False, server_default="UTC"),
        sa.Column("payload", _JSONB, nullable=False),
        sa.Column("enabled", sa.Boolean(), nullable=False, server_default=sa.text("true")),
        sa.Column("overlap_policy", sa.String(length=16), nullable=False, server_default="skip"),
        sa.Column("next_run_at", sa.DateTime(timezone=True), nullable=False),
        _ts("last_scheduled_at"),
        _ts("last_run_at"),
        _ts("last_completed_at"),
        sa.Column("last_job_id", _Uuid(), nullable=True),
        sa.Column("last_status", sa.String(length=24), nullable=True),
        sa.Column("lease_owner", sa.String(length=120), nullable=True),
        _ts("lease_expires_at"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=_NOW),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=_NOW),
        sa.PrimaryKeyConstraint("name"),
        sa.CheckConstraint("interval_seconds > 0", name="ck_periodic_interval_positive"),
        sa.CheckConstraint("overlap_policy IN ('skip', 'allow')", name="ck_periodic_overlap_policy"),
        sa.CheckConstraint(
            "last_status IS NULL OR last_status IN ("
            "'never','scheduled','queued','running','retry_wait',"
            "'succeeded','dead_letter','cancelled','skipped_overlap')",
            name="ck_periodic_last_status",
        ),
    )
    op.create_index("ix_periodic_schedules_due", "periodic_schedules", ["enabled", "next_run_at"])

    op.create_table(
        "background_jobs",
        sa.Column("id", _Uuid(), nullable=False),
        sa.Column("user_id", _Uuid(), nullable=True),
        sa.Column("job_type", sa.String(length=100), nullable=False),
        sa.Column("queue", sa.String(length=64), nullable=False, server_default="default"),
        sa.Column("payload", _JSONB, nullable=False),
        sa.Column("status", sa.String(length=16), nullable=False),
        sa.Column("idempotency_key", sa.String(length=200), nullable=True),
        sa.Column("max_attempts", sa.SmallInteger(), nullable=False),
        sa.Column("attempt_count", sa.SmallInteger(), nullable=False),
        sa.Column("available_at", sa.DateTime(timezone=True), nullable=False, server_default=_NOW),
        _ts("started_at"),
        _ts("finished_at"),
        sa.Column("lease_owner", sa.String(length=120), nullable=True),
        _ts("lease_expires_at"),
        sa.Column("last_error_code", sa.String(length=80), nullable=True),
        sa.Column("last_error_message", sa.String(length=500), nullable=True),
        sa.Column("result", _JSONB, nullable=True),
        sa.Column("correlation_id", sa.String(length=100), nullable=True),
        sa.Column("schedule_name", sa.String(length=100), nullable=True),
        _ts("scheduled_for"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=_NOW),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=_NOW),
        sa.PrimaryKeyConstraint("id"),
        sa.ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_jobs_user", ondelete="SET NULL"),
        sa.ForeignKeyConstraint(
            ["schedule_name"], ["periodic_schedules.name"],
            name="fk_jobs_schedule", ondelete="SET NULL",
        ),
        sa.UniqueConstraint("job_type", "idempotency_key", name="uq_jobs_type_idempotency"),
        sa.CheckConstraint(
            "status IN ('pending','queued','running','retry_wait',"
            "'succeeded','dead_letter','cancelled')",
            name="ck_jobs_status",
        ),
        sa.CheckConstraint("max_attempts > 0", name="ck_jobs_max_attempts_positive"),
        sa.CheckConstraint("attempt_count >= 0", name="ck_jobs_attempt_count_nonneg"),
    )
    op.create_index("ix_jobs_status_available", "background_jobs", ["status", "available_at"])
    op.create_index("ix_jobs_status_lease", "background_jobs", ["status", "lease_expires_at"])
    op.create_index("ix_jobs_schedule_name", "background_jobs", ["schedule_name"])
    op.create_index("ix_jobs_user_id", "background_jobs", ["user_id"])

    op.create_table(
        "job_attempts",
        sa.Column("id", _Uuid(), nullable=False),
        sa.Column("job_id", _Uuid(), nullable=False),
        sa.Column("attempt_no", sa.SmallInteger(), nullable=False),
        sa.Column("worker_id", sa.String(length=120), nullable=True),
        sa.Column("outcome", sa.String(length=16), nullable=False),
        sa.Column("error_code", sa.String(length=80), nullable=True),
        sa.Column("error_message", sa.String(length=500), nullable=True),
        sa.Column("started_at", sa.DateTime(timezone=True), nullable=False, server_default=_NOW),
        _ts("finished_at"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=_NOW),
        sa.PrimaryKeyConstraint("id"),
        sa.ForeignKeyConstraint(["job_id"], ["background_jobs.id"], name="fk_attempts_job", ondelete="CASCADE"),
        sa.UniqueConstraint("job_id", "attempt_no", name="uq_attempts_job_attempt"),
        sa.CheckConstraint("attempt_no > 0", name="ck_attempts_number_positive"),
        sa.CheckConstraint(
            "outcome IN ('started','succeeded','failed','timed_out','cancelled')",
            name="ck_attempts_outcome",
        ),
    )
    op.create_index("ix_attempts_job_id", "job_attempts", ["job_id"])
    op.create_index("ix_attempts_outcome", "job_attempts", ["outcome"])

    op.create_table(
        "job_dead_letters",
        sa.Column("id", _Uuid(), nullable=False),
        sa.Column("job_id", _Uuid(), nullable=False),
        sa.Column("job_type", sa.String(length=100), nullable=False),
        sa.Column("queue", sa.String(length=64), nullable=False),
        sa.Column("correlation_id", sa.String(length=100), nullable=True),
        sa.Column("outbox_event_id", _Uuid(), nullable=True),
        sa.Column("failure_code", sa.String(length=80), nullable=False),
        sa.Column("failure_message", sa.String(length=500), nullable=True),
        sa.Column("attempts", sa.SmallInteger(), nullable=False),
        sa.Column("status", sa.String(length=16), nullable=False),
        sa.Column("dead_lettered_at", sa.DateTime(timezone=True), nullable=False, server_default=_NOW),
        _ts("reprocessed_at"),
        sa.Column("reprocessed_by", sa.String(length=120), nullable=True),
        sa.Column("reprocess_count", sa.SmallInteger(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=_NOW),
        sa.PrimaryKeyConstraint("id"),
        sa.ForeignKeyConstraint(["job_id"], ["background_jobs.id"], name="fk_dead_letters_job", ondelete="CASCADE"),
        sa.CheckConstraint("attempts >= 0", name="ck_dead_letters_attempts_nonneg"),
        sa.CheckConstraint("status IN ('open','reprocessed','discarded')", name="ck_dead_letters_status"),
    )
    op.create_index("ix_dead_letters_status_time", "job_dead_letters", ["status", "dead_lettered_at"])
    op.create_index("ix_dead_letters_job_id", "job_dead_letters", ["job_id"])
    op.create_index(
        "uq_dead_letters_open_job", "job_dead_letters", ["job_id"], unique=True,
        postgresql_where=sa.text("status = 'open'"),
        sqlite_where=sa.text("status = 'open'"),
    )


def downgrade() -> None:
    op.drop_index("uq_dead_letters_open_job", table_name="job_dead_letters")
    op.drop_index("ix_dead_letters_job_id", table_name="job_dead_letters")
    op.drop_index("ix_dead_letters_status_time", table_name="job_dead_letters")
    op.drop_table("job_dead_letters")
    op.drop_index("ix_attempts_outcome", table_name="job_attempts")
    op.drop_index("ix_attempts_job_id", table_name="job_attempts")
    op.drop_table("job_attempts")
    op.drop_index("ix_jobs_user_id", table_name="background_jobs")
    op.drop_index("ix_jobs_schedule_name", table_name="background_jobs")
    op.drop_index("ix_jobs_status_lease", table_name="background_jobs")
    op.drop_index("ix_jobs_status_available", table_name="background_jobs")
    op.drop_table("background_jobs")
    op.drop_index("ix_periodic_schedules_due", table_name="periodic_schedules")
    op.drop_table("periodic_schedules")
    op.drop_index("ix_outbox_status_lease", table_name="outbox_events")
    with op.batch_alter_table("outbox_events") as batch_op:
        batch_op.drop_column("lease_expires_at")
        batch_op.drop_column("locked_by")
