"""Migration 0006: recurrence rule optimistic version.

Additive only: adds task_recurrence_rules.version for CAS updates.
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa

revision: str = "0006_recurrence_version"
down_revision: Union[str, None] = "0005_identity_missing_tables"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column(
        "task_recurrence_rules",
        sa.Column("version", sa.BigInteger(), nullable=False, server_default=sa.text("1")),
    )


def downgrade() -> None:
    op.drop_column("task_recurrence_rules", "version")
