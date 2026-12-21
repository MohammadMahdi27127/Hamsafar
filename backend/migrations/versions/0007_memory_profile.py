"""Migration 0007: memory profile per user (Phase 4).

Adds a memory profile table with ownership boundary per user,
created automatically on user registration and safe to re-initialize.

Revision ID: 0007_memory_profile
Depends on: 0006_recurrence_version
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql

# revision identifiers, used by Alembic.
revision: str = "0007_memory_profile"
down_revision: Union[str, None] = "0006_recurrence_version"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        "memory_profiles",
        sa.Column("user_id", sa.Uuid(), nullable=False),
        sa.Column("active", sa.Boolean(), nullable=False, server_default=sa.text("TRUE")),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.text("(CURRENT_TIMESTAMP)"), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.text("(CURRENT_TIMESTAMP)"), nullable=False),
        sa.ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_mp_user"),
        sa.PrimaryKeyConstraint("user_id"),
    )
    op.create_index("ix_memory_profiles_user_id", "memory_profiles", ["user_id"])

    # Backfill: provision a memory profile for every existing user.
    # Idempotent: safe to re-run; users without profiles get one.
    op.execute(
        "INSERT INTO memory_profiles (user_id, active, created_at, updated_at) "
        "SELECT id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP "
        "FROM users "
        "WHERE NOT EXISTS (SELECT 1 FROM memory_profiles mp WHERE mp.user_id = users.id)"
    )


def downgrade() -> None:
    op.drop_index("ix_memory_profiles_user_id", "memory_profiles")
    op.drop_table("memory_profiles")
