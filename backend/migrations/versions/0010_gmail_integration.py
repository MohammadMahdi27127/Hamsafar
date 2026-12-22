"""Migration 0010: Gmail integration (Phase 6).

Additive migration that creates ``gmail_connections`` and ``gmail_sync_state``
tables referenced from the existing ``users`` table. Historical migrations
``0001``–``0009`` are untouched.
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql

revision: str = "0010_gmail_integration"
down_revision: Union[str, None] = "0009_worker_infrastructure"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    # gmail_connections table
    op.create_table(
        "gmail_connections",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("user_id", sa.Uuid(), nullable=False),
        sa.Column("provider", sa.String(length=24), nullable=False, server_default=sa.text("'gmail'")),
        sa.Column("provider_account_id", sa.String(length=255), nullable=True),
        sa.Column("status", sa.String(length=16), nullable=False, server_default=sa.text("'connected'")),
        sa.Column("access_token_ciphertext", sa.LargeBinary(), nullable=True),
        sa.Column("refresh_token_ciphertext", sa.LargeBinary(), nullable=True),
        sa.Column("token_dek_ciphertext", sa.LargeBinary(), nullable=True),
        sa.Column("token_key_version", sa.String(length=40), nullable=True),
        sa.Column("token_expires_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("granted_scopes", postgresql.ARRAY(sa.Text()).with_variant(sa.JSON(), "sqlite"), nullable=False, server_default=sa.text("'{}'")),
        sa.Column("write_enabled", sa.Boolean(), nullable=False, server_default=sa.text("false")),
        sa.Column("connected_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("revoked_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("history_id", sa.String(length=255), nullable=True),
        sa.Column("last_synced_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("last_error_code", sa.String(length=80), nullable=True),
        sa.ForeignKeyConstraint(["user_id"], ["users.id"], name="fk_gmail_connections_user"),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("user_id", "id", name="uq_gmail_connections_user_id_id"),
    )
    op.create_index("ix_gmail_connections_user_id", "gmail_connections", ["user_id"], unique=False)

    # gmail_sync_state table
    op.create_table(
        "gmail_sync_state",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("user_id", sa.Uuid(), nullable=False),
        sa.Column("connection_id", sa.Uuid(), nullable=False),
        sa.Column("calendar_id", sa.String(length=255), nullable=False),
        sa.Column("sync_token_ciphertext", sa.LargeBinary(), nullable=True),
        sa.Column("last_synced_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("status", sa.String(length=16), nullable=False, server_default=sa.text("'idle'")),
        sa.Column("last_error_code", sa.String(length=80), nullable=True),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("(CURRENT_TIMESTAMP)")),
        sa.ForeignKeyConstraint(
            ["user_id", "connection_id"],
            ["gmail_connections.user_id", "gmail_connections.id"],
            name="fk_gmail_sync_state_user"
        ),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("connection_id", "calendar_id", name="uq_gmail_sync_state_connection_calendar"),
    )
    op.create_index("ix_gmail_sync_state_user_id", "gmail_sync_state", ["user_id"], unique=False)


def downgrade() -> None:
    op.drop_index("ix_gmail_sync_state_user_id", table_name="gmail_sync_state")
    op.drop_table("gmail_sync_state")
    op.drop_index("ix_gmail_connections_user_id", table_name="gmail_connections")
    op.drop_table("gmail_connections")

