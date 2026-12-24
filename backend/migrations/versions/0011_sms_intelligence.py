"""Migration 0011: SMS Intelligence (Phase 7).

Forward-only additive migration creating the three SMS extension tables
(``sms_monitoring_rules``, ``sms_monitoring_history``,
``sms_extraction_feedback``). Historical migrations ``0001``–``0010`` are
untouched. Ownership uses composite ``(user_id, id)`` foreign keys; the
status enum ``smsrulestatus`` exists only on PostgreSQL (SQLite stores the
enum as ``VARCHAR`` + CHECK).
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa

revision: str = "0011_sms_intelligence"
down_revision: Union[str, None] = "0010_gmail_integration"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

_SMS_RULE_STATUS = sa.Enum(
    "proposed", "approved", "active", "paused", "failed", "deleted",
    name="smsrulestatus",
)


def upgrade() -> None:
    op.create_table(
        "sms_monitoring_rules",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("user_id", sa.Uuid(), nullable=False),
        sa.Column("name", sa.String(length=255), nullable=False),
        sa.Column("status", _SMS_RULE_STATUS, nullable=False),
        sa.Column("spec_json", sa.Text(), nullable=False),
        sa.Column("version", sa.Integer(), nullable=False),
        sa.Column(
            "created_at", sa.DateTime(timezone=True), nullable=False,
            server_default=sa.text("(CURRENT_TIMESTAMP)"),
        ),
        sa.Column(
            "updated_at", sa.DateTime(timezone=True), nullable=False,
            server_default=sa.text("(CURRENT_TIMESTAMP)"),
        ),
        sa.Column("last_execution_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("match_count", sa.Integer(), nullable=False),
        sa.ForeignKeyConstraint(
            ["user_id"], ["users.id"], name="fk_sms_monitoring_rules_user",
            ondelete="CASCADE",
        ),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("user_id", "id", name="uq_sms_monitoring_rules_user_id_id"),
    )
    op.create_index(
        "ix_sms_monitoring_rules_user_id", "sms_monitoring_rules", ["user_id"],
        unique=False,
    )
    op.create_index(
        "ix_sms_monitoring_rules_user_status", "sms_monitoring_rules",
        ["user_id", "status"], unique=False,
    )

    op.create_table(
        "sms_monitoring_history",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("user_id", sa.Uuid(), nullable=False),
        sa.Column("rule_id", sa.Uuid(), nullable=False),
        sa.Column("message_fingerprint", sa.String(length=64), nullable=False),
        sa.Column("received_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("outcome", sa.String(length=50), nullable=False),
        sa.Column("matched_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("extraction_summary", sa.Text(), nullable=False),
        sa.Column("notification_sent", sa.Boolean(), nullable=False),
        sa.Column("proposal_created", sa.Boolean(), nullable=False),
        sa.Column("proposal_id", sa.Uuid(), nullable=True),
        sa.ForeignKeyConstraint(
            ["user_id", "rule_id"],
            ["sms_monitoring_rules.user_id", "sms_monitoring_rules.id"],
            name="fk_sms_monitoring_history_rule",
            ondelete="CASCADE",
        ),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("user_id", "id", name="uq_sms_monitoring_history_user_id_id"),
    )
    op.create_index(
        "ix_sms_monitoring_history_user_id", "sms_monitoring_history", ["user_id"],
        unique=False,
    )
    op.create_index(
        "ix_sms_monitoring_history_rule_id", "sms_monitoring_history", ["rule_id"],
        unique=False,
    )
    op.create_index(
        "ix_sms_monitoring_history_message_fingerprint", "sms_monitoring_history",
        ["message_fingerprint"], unique=False,
    )

    op.create_table(
        "sms_extraction_feedback",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("user_id", sa.Uuid(), nullable=False),
        sa.Column("match_id", sa.Uuid(), nullable=False),
        sa.Column("feedback_type", sa.String(length=50), nullable=False),
        sa.Column("feedback_note", sa.Text(), nullable=True),
        sa.Column(
            "created_at", sa.DateTime(timezone=True), nullable=False,
            server_default=sa.text("(CURRENT_TIMESTAMP)"),
        ),
        sa.ForeignKeyConstraint(
            ["user_id", "match_id"],
            ["sms_monitoring_history.user_id", "sms_monitoring_history.id"],
            name="fk_sms_extraction_feedback_match",
            ondelete="CASCADE",
        ),
        sa.PrimaryKeyConstraint("id"),
    )
    op.create_index(
        "ix_sms_extraction_feedback_user_id", "sms_extraction_feedback", ["user_id"],
        unique=False,
    )
    op.create_index(
        "ix_sms_extraction_feedback_match_id", "sms_extraction_feedback", ["match_id"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index("ix_sms_extraction_feedback_match_id", table_name="sms_extraction_feedback")
    op.drop_index("ix_sms_extraction_feedback_user_id", table_name="sms_extraction_feedback")
    op.drop_table("sms_extraction_feedback")

    op.drop_index(
        "ix_sms_monitoring_history_message_fingerprint", table_name="sms_monitoring_history"
    )
    op.drop_index("ix_sms_monitoring_history_rule_id", table_name="sms_monitoring_history")
    op.drop_index("ix_sms_monitoring_history_user_id", table_name="sms_monitoring_history")
    op.drop_table("sms_monitoring_history")

    op.drop_index("ix_sms_monitoring_rules_user_status", table_name="sms_monitoring_rules")
    op.drop_index("ix_sms_monitoring_rules_user_id", table_name="sms_monitoring_rules")
    op.drop_table("sms_monitoring_rules")

    bind = op.get_bind()
    if bind.dialect.name == "postgresql":
        sa.Enum(name="smsrulestatus").drop(bind, checkfirst=True)
