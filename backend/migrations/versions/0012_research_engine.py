"""0012 Search & Research Engine extension tables.

Revision ID: 0012_research_engine
Revises: 0011_sms_intelligence
Create Date: 2026-12-25

Forward-only additive extension beyond the canonical 36-table contract.
Reuses background_jobs, outbox_events, agent_runs and agent_run_events for
durable execution and SSE replay. All owned rows use composite (user_id, ...)
foreign keys so cross-tenant access is rejected at the database boundary.
"""
from __future__ import annotations

from typing import Union

import sqlalchemy as sa
from alembic import op

revision: str = "0012_research_engine"
down_revision: Union[str, None] = "0011_sms_intelligence"
branch_labels = None
depends_on = None


def upgrade() -> None:
    # Composite ownership FK from research_jobs -> background_jobs requires a
    # unique (user_id, id) key on the existing durable job table (ARCH-CONFLICT-01).
    with op.batch_alter_table("background_jobs") as batch_op:
        batch_op.create_unique_constraint(
            "uq_background_jobs_user_id_id", ["user_id", "id"]
        )
    op.create_table(
        "research_jobs",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("user_id", sa.Uuid(), nullable=False),
        sa.Column("job_id", sa.Uuid(), nullable=False),
        sa.Column("agent_run_id", sa.Uuid(), nullable=True),
        sa.Column("mode", sa.String(length=32), nullable=False),
        sa.Column("query", sa.Text(), nullable=False),
        sa.Column("constraints_json", sa.Text(), nullable=False, server_default="{}"),
        sa.Column("limits_json", sa.Text(), nullable=False, server_default="{}"),
        sa.Column("state", sa.String(length=32), nullable=False, server_default="pending"),
        sa.Column("checkpoint_json", sa.Text(), nullable=False, server_default="{}"),
        sa.Column("result_json", sa.Text(), nullable=True),
        sa.Column("warnings_json", sa.Text(), nullable=False, server_default="[]"),
        sa.Column("partial", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("usage_json", sa.Text(), nullable=False, server_default="{}"),
        sa.Column("cancel_requested", sa.Boolean(), nullable=False, server_default=sa.false()),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False,
                  server_default=sa.text("(CURRENT_TIMESTAMP)")),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False,
                  server_default=sa.text("(CURRENT_TIMESTAMP)")),
        sa.Column("finished_at", sa.DateTime(timezone=True), nullable=True),
        sa.PrimaryKeyConstraint("id", name="pk_research_jobs"),
        sa.UniqueConstraint("user_id", "id", name="uq_research_jobs_user_id_id"),
        sa.UniqueConstraint("user_id", "job_id", name="uq_research_jobs_user_id_job_id"),
        sa.ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_research_jobs_user",
                                ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["user_id", "job_id"],
                                ["background_jobs.user_id", "background_jobs.id"],
                                name="fk_research_jobs_background_job", ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["user_id", "agent_run_id"],
                                ["agent_runs.user_id", "agent_runs.id"],
                                name="fk_research_jobs_agent_run", ondelete="SET NULL"),
    )
    op.create_index("ix_research_jobs_user_id_created", "research_jobs", ["user_id", "created_at"])
    op.create_index("ix_research_jobs_state", "research_jobs", ["state"])

    op.create_table(
        "research_sources",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("user_id", sa.Uuid(), nullable=False),
        sa.Column("job_id", sa.Uuid(), nullable=False),
        sa.Column("url", sa.Text(), nullable=False),
        sa.Column("domain", sa.String(length=255), nullable=False),
        sa.Column("title", sa.String(length=500), nullable=False, server_default=""),
        sa.Column("content_type", sa.String(length=120), nullable=False, server_default=""),
        sa.Column("retrieved_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("content_hash", sa.String(length=64), nullable=False, server_default=""),
        sa.Column("extraction_json", sa.Text(), nullable=False, server_default="{}"),
        sa.Column("status", sa.String(length=32), nullable=False, server_default="fetched"),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False,
                  server_default=sa.text("(CURRENT_TIMESTAMP)")),
        sa.PrimaryKeyConstraint("id", name="pk_research_sources"),
        sa.UniqueConstraint("user_id", "id", name="uq_research_sources_user_id_id"),
        sa.UniqueConstraint("user_id", "job_id", "url", name="uq_research_sources_job_url"),
        sa.ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_research_sources_user",
                                ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["user_id", "job_id"],
                                ["research_jobs.user_id", "research_jobs.job_id"],
                                name="fk_research_sources_job", ondelete="CASCADE"),
    )
    op.create_index("ix_research_sources_user_job", "research_sources", ["user_id", "job_id"])

    op.create_table(
        "research_evidence",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("user_id", sa.Uuid(), nullable=False),
        sa.Column("job_id", sa.Uuid(), nullable=False),
        sa.Column("source_id", sa.Uuid(), nullable=False),
        sa.Column("evidence_key", sa.String(length=40), nullable=False),
        sa.Column("claim", sa.Text(), nullable=False, server_default=""),
        sa.Column("passage", sa.Text(), nullable=False),
        sa.Column("verification_status", sa.String(length=32), nullable=False),
        sa.Column("locator", sa.String(length=120), nullable=True),
        sa.Column("observed_at", sa.String(length=64), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False,
                  server_default=sa.text("(CURRENT_TIMESTAMP)")),
        sa.PrimaryKeyConstraint("id", name="pk_research_evidence"),
        sa.UniqueConstraint("user_id", "id", name="uq_research_evidence_user_id_id"),
        sa.UniqueConstraint("user_id", "job_id", "evidence_key",
                            name="uq_research_evidence_job_key"),
        sa.ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_research_evidence_user",
                                ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["user_id", "job_id"],
                                ["research_jobs.user_id", "research_jobs.job_id"],
                                name="fk_research_evidence_job", ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["user_id", "source_id"],
                                ["research_sources.user_id", "research_sources.id"],
                                name="fk_research_evidence_source", ondelete="CASCADE"),
    )
    op.create_index("ix_research_evidence_user_job", "research_evidence", ["user_id", "job_id"])


def downgrade() -> None:
    op.drop_index("ix_research_evidence_user_job", table_name="research_evidence")
    op.drop_table("research_evidence")
    op.drop_index("ix_research_sources_user_job", table_name="research_sources")
    op.drop_table("research_sources")
    op.drop_index("ix_research_jobs_state", table_name="research_jobs")
    op.drop_index("ix_research_jobs_user_id_created", table_name="research_jobs")
    op.drop_table("research_jobs")
    with op.batch_alter_table("background_jobs") as batch_op:
        batch_op.drop_constraint("uq_background_jobs_user_id_id", type_="unique")
