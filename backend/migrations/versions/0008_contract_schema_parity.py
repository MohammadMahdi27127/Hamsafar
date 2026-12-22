"""Migration 0008: align remaining canonical schema drift (Phase 4 audit).

Additive correction only; historical migrations 0001-0007 are untouched.
Revision ID: 0008_contract_parity
Depends on: 0007_memory_profile
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa

revision: str = "0008_contract_parity"
down_revision: Union[str, None] = "0007_memory_profile"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def _is_postgres() -> bool:
    return op.get_bind().dialect.name == "postgresql"


def upgrade() -> None:
    with op.batch_alter_table("tool_execution_attempts") as batch_op:
        batch_op.alter_column(
            "attempt_no", existing_type=sa.Integer(), type_=sa.SmallInteger(),
            existing_nullable=False,
        )
    with op.batch_alter_table("tasks") as batch_op:
        batch_op.alter_column(
            "priority", existing_type=sa.Integer(), type_=sa.SmallInteger(),
            existing_nullable=False, existing_server_default=sa.text("3"),
        )
    with op.batch_alter_table("scanner_reports") as batch_op:
        batch_op.alter_column(
            "device_id", existing_type=sa.Uuid(), type_=sa.Uuid(),
            existing_nullable=True, nullable=False,
        )
    with op.batch_alter_table("idempotency_records") as batch_op:
        batch_op.alter_column(
            "request_hash", existing_type=sa.String(length=64),
            type_=sa.CHAR(length=64), existing_nullable=False,
        )

    if not _is_postgres():
        return

    op.execute("ALTER TABLE users ALTER COLUMN timezone SET DEFAULT 'UTC'")
    op.execute(
        "CREATE OR REPLACE FUNCTION _contract_jsonb_to_text_array(value jsonb) "
        "RETURNS text[] LANGUAGE sql IMMUTABLE STRICT AS $$ "
        "SELECT COALESCE(array_agg(item), ARRAY[]::text[]) "
        "FROM jsonb_array_elements_text(value) AS item $$"
    )
    op.execute(
        "ALTER TABLE sync_conflicts ALTER COLUMN conflicting_fields "
        "TYPE text[] USING _contract_jsonb_to_text_array(conflicting_fields)"
    )
    op.execute("DROP FUNCTION _contract_jsonb_to_text_array(jsonb)")

    op.execute(
        "ALTER TABLE planning_proposals "
        "DROP CONSTRAINT IF EXISTS planning_proposals_agent_run_id_fkey"
    )
    op.execute(
        "ALTER TABLE planning_proposals "
        "DROP CONSTRAINT IF EXISTS planning_proposals_source_message_id_fkey"
    )
    op.execute(
        "ALTER TABLE planning_proposals ADD CONSTRAINT fk_proposals_agent_run "
        "FOREIGN KEY (agent_run_id, user_id) REFERENCES agent_runs(id, user_id) "
        "ON DELETE SET NULL (agent_run_id)"
    )
    op.execute(
        "ALTER TABLE planning_proposals ADD CONSTRAINT fk_proposals_source_message "
        "FOREIGN KEY (source_message_id, user_id) "
        "REFERENCES conversation_messages(id, user_id) "
        "ON DELETE SET NULL (source_message_id)"
    )


def downgrade() -> None:
    if _is_postgres():
        op.execute("ALTER TABLE users ALTER COLUMN timezone DROP DEFAULT")
        op.execute(
            "ALTER TABLE planning_proposals "
            "DROP CONSTRAINT IF EXISTS fk_proposals_source_message"
        )
        op.execute(
            "ALTER TABLE planning_proposals "
            "DROP CONSTRAINT IF EXISTS fk_proposals_agent_run"
        )
        op.execute(
            "ALTER TABLE planning_proposals "
            "ADD CONSTRAINT planning_proposals_agent_run_id_fkey "
            "FOREIGN KEY (agent_run_id) REFERENCES agent_runs(id) ON DELETE SET NULL"
        )
        op.execute(
            "ALTER TABLE planning_proposals "
            "ADD CONSTRAINT planning_proposals_source_message_id_fkey "
            "FOREIGN KEY (source_message_id) REFERENCES conversation_messages(id) "
            "ON DELETE SET NULL"
        )
        op.execute(
            "CREATE OR REPLACE FUNCTION _contract_text_array_to_jsonb(value text[]) "
            "RETURNS jsonb LANGUAGE sql IMMUTABLE STRICT AS $$ "
            "SELECT COALESCE(to_jsonb(value), '[]'::jsonb) $$"
        )
        op.execute(
            "ALTER TABLE sync_conflicts ALTER COLUMN conflicting_fields "
            "TYPE jsonb USING _contract_text_array_to_jsonb(conflicting_fields)"
        )
        op.execute("DROP FUNCTION _contract_text_array_to_jsonb(text[])")

    with op.batch_alter_table("idempotency_records") as batch_op:
        batch_op.alter_column(
            "request_hash", existing_type=sa.CHAR(length=64),
            type_=sa.String(length=64), existing_nullable=False,
        )
    with op.batch_alter_table("scanner_reports") as batch_op:
        batch_op.alter_column(
            "device_id", existing_type=sa.Uuid(), type_=sa.Uuid(),
            existing_nullable=False, nullable=True,
        )
    with op.batch_alter_table("tasks") as batch_op:
        batch_op.alter_column(
            "priority", existing_type=sa.SmallInteger(), type_=sa.Integer(),
            existing_nullable=False, existing_server_default=sa.text("3"),
        )
    with op.batch_alter_table("tool_execution_attempts") as batch_op:
        batch_op.alter_column(
            "attempt_no", existing_type=sa.SmallInteger(), type_=sa.Integer(),
            existing_nullable=False,
        )
