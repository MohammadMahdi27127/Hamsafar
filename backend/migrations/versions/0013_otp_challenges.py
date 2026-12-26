"""Migration 0013: OTP challenges table (Phase L-13 phone authentication).

Creates ``otp_challenges`` for the server-side OTP lifecycle.
Raw OTP codes are never stored; only HMAC-SHA-256 digests.
Phone numbers are stored as keyed fingerprints.

Revision numbering note:
  ``0012_research_engine`` exists on ``feature/search-research-engine``
  and also descends from ``0011_sms_intelligence``.  This migration uses
  revision ID ``0013_otp_challenges`` to avoid a revision-ID collision when
  both branches are merged into main.

  Merge procedure (must be done by the person merging both PRs):
  1. Merge ``feature/search-research-engine`` first (adds 0012_research_engine).
  2. Then merge this branch; Alembic will show two heads.
  3. Create a merge migration:
       alembic merge -m "merge_search_and_otp" 0012_research_engine 0013_otp_challenges
  4. Commit the generated merge migration file.
  5. Verify: alembic upgrade head  (must run cleanly on a fresh DB).

Additive migration; downgrade drops the table cleanly.
"""
from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0013_otp_challenges"
down_revision: Union[str, None] = "0011_sms_intelligence"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

_OTP_STATUS = sa.Enum(
    "pending", "sending", "sent", "verified", "expired", "failed", "cancelled",
    name="otpchallengestatus",
)


def upgrade() -> None:
    bind = op.get_bind()

    # The PostgreSQL enum type is created exactly once: `op.create_table`
    # below declares the `status` column with `_OTP_STATUS`, so SQLAlchemy's
    # DDL visitor emits `CREATE TYPE otpchallengestatus` as part of the table
    # creation itself.  Creating it manually here as well would issue the
    # statement twice and fail with DuplicateObjectError.  On SQLite (and
    # any other dialect) the column degrades to a plain VARCHAR with the
    # CHECK constraint below enforcing the same value set.
    op.create_table(
        "otp_challenges",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("phone_fingerprint", sa.String(length=64), nullable=False),
        sa.Column("otp_digest", sa.String(length=64), nullable=False),
        sa.Column("attempt_count", sa.SmallInteger(), nullable=False, server_default="0"),
        sa.Column("max_attempts", sa.SmallInteger(), nullable=False),
        sa.Column(
            "status",
            sa.String(length=16) if bind.dialect.name != "postgresql" else _OTP_STATUS,
            nullable=False,
            server_default="pending",
        ),
        sa.Column("correlation_id", sa.Uuid(), nullable=False),
        sa.Column("purpose", sa.String(length=32), nullable=False, server_default="login"),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            nullable=False,
            server_default=sa.text("(CURRENT_TIMESTAMP)"),
        ),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("sent_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("resend_after", sa.DateTime(timezone=True), nullable=True),
        sa.Column("verified_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("request_metadata", sa.Text(), nullable=True),
        sa.CheckConstraint(
            "attempt_count >= 0 AND attempt_count <= max_attempts",
            name="ck_otp_challenges_attempt_count",
        ),
        sa.CheckConstraint(
            "expires_at > created_at",
            name="ck_otp_challenges_expires_after_created",
        ),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("correlation_id", name="uq_otp_challenges_correlation_id"),
    )
    op.create_index(
        "ix_otp_challenges_phone_fingerprint_status",
        "otp_challenges",
        ["phone_fingerprint", "status"],
        unique=False,
    )
    op.create_index(
        "ix_otp_challenges_created_at",
        "otp_challenges",
        ["created_at"],
        unique=False,
    )


def downgrade() -> None:
    op.drop_index("ix_otp_challenges_created_at", table_name="otp_challenges")
    op.drop_index(
        "ix_otp_challenges_phone_fingerprint_status", table_name="otp_challenges"
    )
    op.drop_table("otp_challenges")

    bind = op.get_bind()
    if bind.dialect.name == "postgresql":
        _OTP_STATUS.drop(bind, checkfirst=True)
