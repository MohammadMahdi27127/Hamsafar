"""Migration 0010: Gmail integration (Phase 6).

Additive migration that creates ``gmail_connections`` and ``gmail_sync_state``
tables referenced from the existing ``users`` table. Historical migrations
``0001``–``0009`` are untouched.
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa

revision: str = "0010_gmail_integration"
down_revision: Union[str, None] = "0009_worker_infrastructure"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def _is_postgres() -> bool:
    return op.get_bind().dialect.name == "postgresql"


def upgrade() -> None:
    # gmail_connections table
    with op.batch_alter_table("gmail_connections", schema=None) as batch_op:
        batch_op.drop_index("ix_gmail_connections_user_id", table_name="gmail_connections")
        batch_op.drop_constraint("uq_gmail_connections_user_id_id", type_="unique")
        batch_op.drop_constraint("fk_gmail_connections_user", type_="foreignkey")

    with op.batch_alter_table("gmail_connections", schema=None) as batch_op:
        batch_op.create_index("ix_gmail_connections_user_id", ["user_id"])
        batch_op.create_foreign_key(
            "fk_gmail_connections_user",
            "users",
            ["user_id"],
            ["id"],
        )
        batch_op.create_unique_constraint("uq_gmail_connections_user_id_id", ["user_id", "id"])

    # gmail_sync_state table
    with op.batch_alter_table("gmail_sync_state", schema=None) as batch_op:
        batch_op.drop_index("ix_gmail_sync_state_user_id", table_name="gmail_sync_state")
        batch_op.drop_constraint("fk_gmail_sync_state_user", type_="foreignkey")
        batch_op.drop_primary_key()

    with op.batch_alter_table("gmail_sync_state", schema=None) as batch_op:
        batch_op.create_index("ix_gmail_sync_state_user_id", ["user_id"])


def downgrade() -> None:
    if _is_postgres():
        with op.batch_alter_table("gmail_sync_state", schema=None) as batch_op:
            batch_op.drop_index("ix_gmail_sync_state_user_id", table_name="gmail_sync_state")
            batch_op.drop_constraint("fk_gmail_sync_state_user", type_="foreignkey")
            batch_op.drop_primary_key()
        with op.batch_alter_table("gmail_connections", schema=None) as batch_op:
            batch_op.drop_constraint("fk_gmail_connections_user", type_="foreignkey")
            batch_op.drop_constraint("uq_gmail_connections_user_id_id", type_="unique")
            batch_op.drop_index("ix_gmail_connections_user_id", table_name="gmail_connections")

