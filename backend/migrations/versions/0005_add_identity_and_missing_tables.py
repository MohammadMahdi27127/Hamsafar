"""Migration 0005: add missing identity & missing tables from canonical contract.

Canonical 36-table contract: DATA_DICTIONARY.md §47 + DATABASE_CONTRACT.md §2-§6.
Adds 13 tables (sessions, session_token_history, user_preferences, message_attachments,
agent_memory_items, preference_observations, task_recurrence_rules, storage_quotas,
storage_objects, storage_reservations, outbox_events, usage_events, audit_events),
plus missing defaults/checks/indexes/composite FKs on existing tables.

Downgrade reverses additions only; historical migrations 0001-0004 are preserved.
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql

# revision identifiers, used by Alembic.
revision: str = "0005_identity_missing_tables"
down_revision: Union[str, None] = "7f3a9c1e5b02"  # migration 0004 (head)
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

_JSONB = sa.JSON().with_variant(postgresql.JSONB(), "postgresql")
_Uuid = sa.Uuid

_CURTIME = sa.text('(CURRENT_TIMESTAMP)')


def _json(col_name: str, **kw) -> sa.Column:
    return sa.Column(col_name, _JSONB, nullable=True, **kw)


def upgrade() -> None:
    # =========================================================================
    # NEW TABLES
    # =========================================================================
    op.create_table(
        'sessions',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('device_id', _Uuid(), nullable=True),
        sa.Column('token_family_id', _Uuid(), nullable=False),
        sa.Column('refresh_token_hash', sa.Text(), nullable=False),
        sa.Column('status', sa.String(length=16), nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('expires_at', sa.DateTime(timezone=True), nullable=False),
        sa.Column('last_used_at', sa.DateTime(timezone=True), nullable=True),
        sa.Column('revoked_at', sa.DateTime(timezone=True), nullable=True),
        sa.Column('revoke_reason', sa.String(length=80), nullable=True),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_sessions_user'),
        sa.ForeignKeyConstraint(['user_id', 'device_id'], ['devices.user_id', 'devices.id'], name='fk_sessions_device'),
        sa.PrimaryKeyConstraint('id'),
        sa.UniqueConstraint('user_id', 'id', name='uq_sessions_user_id_id'),
        sa.UniqueConstraint('refresh_token_hash', name='uq_sessions_refresh_token_hash'),
        sa.CheckConstraint('expires_at > created_at', name='ck_sessions_expires_after_created'),
    )
    op.create_index('ix_sessions_user_id', 'sessions', ['user_id'])
    op.create_index('ix_sessions_user_status_expires_at', 'sessions', ['user_id', 'status', 'expires_at'])
    op.create_index('ix_sessions_token_family_status', 'sessions', ['token_family_id', 'status'])

    op.create_table(
        'session_token_history',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('session_id', _Uuid(), nullable=False),
        sa.Column('token_family_id', _Uuid(), nullable=False),
        sa.Column('token_hash', sa.Text(), nullable=False),
        sa.Column('consumed_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('replaced_by_hash', sa.Text(), nullable=True),
        sa.ForeignKeyConstraint(['user_id', 'session_id'], ['sessions.user_id', 'sessions.id'], name='fk_sth_session'),
        sa.PrimaryKeyConstraint('id'),
        sa.UniqueConstraint('token_hash', name='uq_sth_token_hash'),
    )
    op.create_index('ix_sth_user_session', 'session_token_history', ['user_id', 'session_id'])

    op.create_table(
        'agent_memory_items',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('memory_type', sa.String(length=20), nullable=False),
        sa.Column('content', sa.Text(), nullable=False),
        sa.Column('structured_value', _JSONB, nullable=True),
        sa.Column('source_type', sa.String(length=32), nullable=False),
        sa.Column('source_message_id', _Uuid(), nullable=True),
        sa.Column('confidence', sa.Numeric(4, 3), nullable=True),
        sa.Column('activation_mode', sa.String(length=24), nullable=False),
        sa.Column('confirmation_status', sa.String(length=16), nullable=False),
        sa.Column('sensitivity_level', sa.String(length=16), nullable=False),
        sa.Column('status', sa.String(length=16), nullable=False),
        sa.Column('valid_from', sa.DateTime(timezone=True), nullable=True),
        sa.Column('expires_at', sa.DateTime(timezone=True), nullable=True),
        sa.Column('supersedes_memory_id', _Uuid(), nullable=True),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('updated_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_ami_user'),
        sa.ForeignKeyConstraint(['user_id', 'source_message_id'], ['conversation_messages.user_id', 'conversation_messages.id'], name='fk_ami_source_msg'),
        sa.ForeignKeyConstraint(['user_id', 'supersedes_memory_id'], ['agent_memory_items.user_id', 'agent_memory_items.id'], name='fk_ami_supersedes'),
        sa.PrimaryKeyConstraint('id'),
        sa.UniqueConstraint('user_id', 'id', name='uq_ami_user_id_id'),
        sa.CheckConstraint('confidence IS NULL OR (confidence >= 0 AND confidence <= 1)', name='ck_ami_confidence'),
    )
    op.create_index('ix_ami_user_id', 'agent_memory_items', ['user_id'])
    op.create_index('ix_ami_user_memory_type', 'agent_memory_items', ['user_id', 'memory_type'])
    op.create_index('ix_ami_user_status_memory', 'agent_memory_items', ['user_id', 'status', 'memory_type'])

    op.create_table(
        'user_preferences',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('preference_key', sa.String(length=120), nullable=False),
        sa.Column('value', _JSONB, nullable=False),
        sa.Column('source', sa.String(length=20), nullable=False),
        sa.Column('confidence', sa.Numeric(4, 3), nullable=True),
        sa.Column('memory_item_id', _Uuid(), nullable=True),
        sa.Column('confirmation_status', sa.String(length=16), nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('updated_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_user_preferences_user'),
        sa.ForeignKeyConstraint(['user_id', 'memory_item_id'], ['agent_memory_items.user_id', 'agent_memory_items.id'], name='fk_up_memory'),
        sa.PrimaryKeyConstraint('id'),
        sa.UniqueConstraint('user_id', 'preference_key', name='uq_user_preferences_user_key'),
        sa.CheckConstraint('confidence IS NULL OR (confidence >= 0 AND confidence <= 1)', name='ck_up_confidence'),
    )
    op.create_index('ix_up_user_id', 'user_preferences', ['user_id'])

    op.create_table(
        'preference_observations',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('memory_item_id', _Uuid(), nullable=True),
        sa.Column('source_message_id', _Uuid(), nullable=True),
        sa.Column('preference_key', sa.String(length=120), nullable=False),
        sa.Column('observed_value', _JSONB, nullable=False),
        sa.Column('confidence', sa.Numeric(4, 3), nullable=True),
        sa.Column('observed_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('evaluation_status', sa.String(length=20), nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.ForeignKeyConstraint(['user_id', 'memory_item_id'], ['agent_memory_items.user_id', 'agent_memory_items.id'], name='fk_po_memory'),
        sa.ForeignKeyConstraint(['user_id', 'source_message_id'], ['conversation_messages.user_id', 'conversation_messages.id'], name='fk_po_source_msg'),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_po_user'),
        sa.PrimaryKeyConstraint('id'),
        sa.CheckConstraint('confidence IS NULL OR (confidence >= 0 AND confidence <= 1)', name='ck_po_confidence'),
    )
    op.create_index('ix_po_user_id', 'preference_observations', ['user_id'])
    op.create_index('ix_po_user_key', 'preference_observations', ['user_id', 'preference_key'])

    op.create_table(
        'task_recurrence_rules',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('task_id', _Uuid(), nullable=False),
        sa.Column('rrule', sa.String(length=500), nullable=False),
        sa.Column('timezone', sa.String(length=64), nullable=False),
        sa.Column('starts_at', sa.DateTime(timezone=True), nullable=False),
        sa.Column('ends_at', sa.DateTime(timezone=True), nullable=True),
        sa.Column('exceptions', _JSONB, server_default=sa.text("'[]'"), nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('updated_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.ForeignKeyConstraint(['user_id', 'task_id'], ['tasks.user_id', 'tasks.id'], name='fk_recurrence_task'),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_recurrence_user'),
        sa.PrimaryKeyConstraint('id'),
        sa.UniqueConstraint('task_id', name='uq_recurrence_task_id'),
        sa.CheckConstraint('ends_at IS NULL OR ends_at >= starts_at', name='ck_recurrence_ends_after_starts'),
    )
    op.create_index('ix_recurrence_user_id', 'task_recurrence_rules', ['user_id'])

    op.create_table(
        'storage_quotas',
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('quota_bytes', sa.BigInteger(), nullable=True),
        sa.Column('used_bytes', sa.BigInteger(), nullable=False, server_default=sa.text('0')),
        sa.Column('reserved_bytes', sa.BigInteger(), nullable=False, server_default=sa.text('0')),
        sa.Column('updated_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_storage_quota_user'),
        sa.PrimaryKeyConstraint('user_id'),
        sa.CheckConstraint('used_bytes >= 0 AND reserved_bytes >= 0 AND (quota_bytes IS NULL OR used_bytes + reserved_bytes <= quota_bytes)', name='ck_storage_used_reserved_total'),
    )
    op.create_index('ix_storage_quota_user', 'storage_quotas', ['user_id'])

    op.create_table(
        'storage_objects',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('object_key', sa.String(length=512), nullable=False),
        sa.Column('original_name', sa.String(length=255), nullable=True),
        sa.Column('mime_type', sa.String(length=160), nullable=True),
        sa.Column('size_bytes', sa.BigInteger(), nullable=False),
        sa.Column('checksum_sha256', sa.CHAR(length=64), nullable=True),
        sa.Column('status', sa.String(length=20), nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('updated_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('deleted_at', sa.DateTime(timezone=True), nullable=True),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_storage_object_user'),
        sa.PrimaryKeyConstraint('id'),
        sa.UniqueConstraint('object_key', name='uq_storage_object_object_key'),
        sa.UniqueConstraint('user_id', 'id', name='uq_storage_object_user_id'),
        sa.CheckConstraint('size_bytes >= 0', name='ck_storage_object_size_nonneg'),
    )
    op.create_index('ix_storage_object_user_id', 'storage_objects', ['user_id'])

    op.create_table(
        'message_attachments',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('message_id', _Uuid(), nullable=False),
        sa.Column('storage_object_id', _Uuid(), nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.ForeignKeyConstraint(['user_id', 'message_id'], ['conversation_messages.user_id', 'conversation_messages.id'], name='fk_ma_conversation_msg'),
        sa.ForeignKeyConstraint(['user_id', 'storage_object_id'], ['storage_objects.user_id', 'storage_objects.id'], name='fk_ma_storage_obj'),
        sa.PrimaryKeyConstraint('id'),
        sa.UniqueConstraint('message_id', 'storage_object_id', name='uq_ma_message_storage'),
    )
    op.create_index('ix_ma_message_id', 'message_attachments', ['message_id'])

    op.create_table(
        'storage_reservations',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('expected_bytes', sa.BigInteger(), nullable=False),
        sa.Column('status', sa.String(length=16), nullable=False),
        sa.Column('storage_object_id', _Uuid(), nullable=True),
        sa.Column('expires_at', sa.DateTime(timezone=True), nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('updated_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_reservation_user'),
        sa.ForeignKeyConstraint(['user_id', 'storage_object_id'], ['storage_objects.user_id', 'storage_objects.id'], name='fk_reservation_storage_object'),
        sa.PrimaryKeyConstraint('id'),
        sa.CheckConstraint('expected_bytes > 0', name='ck_reservation_expected_bytes_positive'),
    )
    op.create_index('ix_reservation_user_id', 'storage_reservations', ['user_id'])
    op.create_index('ix_storage_reservations_status_expires_at', 'storage_reservations', ['status', 'expires_at'])

    op.create_table(
        'outbox_events',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=True),
        sa.Column('aggregate_type', sa.String(length=80), nullable=False),
        sa.Column('aggregate_id', _Uuid(), nullable=False),
        sa.Column('event_type', sa.String(length=100), nullable=False),
        sa.Column('payload', _JSONB, nullable=False),
        sa.Column('status', sa.String(length=16), nullable=False),
        sa.Column('attempts', sa.SmallInteger(), nullable=False),
        sa.Column('available_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('locked_at', sa.DateTime(timezone=True), nullable=True),
        sa.Column('published_at', sa.DateTime(timezone=True), nullable=True),
        sa.Column('last_error_code', sa.String(length=80), nullable=True),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_outbox_user', ondelete='SET NULL'),
        sa.PrimaryKeyConstraint('id'),
        sa.CheckConstraint('attempts >= 0', name='ck_outbox_attempts_nonneg'),
    )
    op.create_index('ix_outbox_status_available', 'outbox_events', ['status', 'available_at'])
    op.create_index('ix_outbox_user_id', 'outbox_events', ['user_id'])

    op.create_table(
        'usage_events',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=False),
        sa.Column('event_type', sa.String(length=80), nullable=False),
        sa.Column('resource', sa.String(length=80), nullable=True),
        sa.Column('quantity', sa.Numeric(20, 6), nullable=True),
        sa.Column('unit', sa.String(length=32), nullable=True),
        sa.Column('metadata', _JSONB, nullable=True),
        sa.Column('occurred_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_usage_user'),
        sa.PrimaryKeyConstraint('id'),
        sa.CheckConstraint('quantity IS NULL OR (quantity >= 0)', name='ck_usage_quantity_nonneg'),
    )
    op.create_index('ix_usage_user_id', 'usage_events', ['user_id'])
    op.create_index('ix_usage_user_occurred', 'usage_events', ['user_id', 'occurred_at'])

    op.create_table(
        'audit_events',
        sa.Column('id', _Uuid(), nullable=False),
        sa.Column('user_id', _Uuid(), nullable=True),
        sa.Column('actor_id', _Uuid(), nullable=True),
        sa.Column('resource_id', _Uuid(), nullable=True),
        sa.Column('request_id', _Uuid(), nullable=True),
        sa.Column('actor_type', sa.String(length=20), nullable=False),
        sa.Column('action', sa.String(length=120), nullable=False),
        sa.Column('resource_type', sa.String(length=80), nullable=True),
        sa.Column('result', sa.String(length=20), nullable=False),
        sa.Column('metadata', _JSONB, nullable=True),
        sa.Column('occurred_at', sa.DateTime(timezone=True), server_default=_CURTIME, nullable=False),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_audit_user', ondelete='SET NULL'),
        sa.PrimaryKeyConstraint('id'),
        sa.CheckConstraint("result IN ('success', 'denied', 'failure')", name='ck_audit_result'),
    )
    op.create_index('ix_audit_user_id', 'audit_events', ['user_id'])
    op.create_index('ix_audit_user_occurred', 'audit_events', ['user_id', 'occurred_at'])

    # =========================================================================
    # ADD missing defaults/checks/indexes on existing tables (additive)
    # =========================================================================
    # conversations -> devices composite FK (ARCH-CONFLICT-01 LOCKED)
    with op.batch_alter_table('conversations') as batch_op:
        batch_op.create_foreign_key('fk_conversations_device', 'devices', ['user_id', 'device_id'], ['user_id', 'id'])

    # tasks: add default 3 for priority if not present
    with op.batch_alter_table('tasks') as batch_op:
        batch_op.alter_column('priority', existing_type=sa.Integer(), server_default=sa.text('3'), existing_nullable=False)

    # agent_runs: check finished_at >= started_at
    with op.batch_alter_table('agent_runs') as batch_op:
        batch_op.create_check_constraint('ck_agent_runs_finished_after_started', 'finished_at IS NULL OR started_at IS NULL OR finished_at >= started_at')
        batch_op.create_check_constraint('ck_agent_runs_tokens_nonneg', 'input_tokens IS NULL OR input_tokens >= 0')
        batch_op.create_check_constraint('ck_agent_runs_output_tokens_nonneg', 'output_tokens IS NULL OR output_tokens >= 0')

    # users: case-insensitive uniqueness via expression indexes (partial unique)
    op.execute("CREATE UNIQUE INDEX IF NOT EXISTS uq_users_email_lower ON users (lower(email)) WHERE email IS NOT NULL")
    op.execute("CREATE UNIQUE INDEX IF NOT EXISTS uq_users_phone_e164_norm ON users (phone_e164) WHERE phone_e164 IS NOT NULL")

    # indexes contract minimum
    op.create_index('ix_tasks_user_updated_at', 'tasks', ['user_id', 'updated_at'])
    op.create_index('ix_planning_proposals_user_updated_at', 'planning_proposals', ['user_id', 'updated_at'])
    op.create_index('ix_task_reminders_user_updated_at', 'task_reminders', ['user_id', 'updated_at'])
    op.create_index('ix_conversations_user_updated_at', 'conversations', ['user_id', 'updated_at'])
    op.create_index('ix_agent_runs_user_updated_at', 'agent_runs', ['user_id', 'updated_at'])
    op.create_index('ix_idempotency_records_status_expires_at', 'idempotency_records', ['status', 'expires_at'])
    op.create_index('ix_tool_grants_status_expires_at', 'tool_grants', ['status', 'expires_at'])
    op.create_index('ix_pending_confirmations_status_expires_at', 'pending_confirmations', ['status', 'expires_at'])
    op.create_index('ix_sync_changes_user_change_seq', 'sync_changes', ['user_id', 'change_seq'])
    op.create_index('ix_scanner_reports_user_status_created', 'scanner_reports', ['user_id', 'status', 'created_at'])


def downgrade() -> None:
    # Drop indexes added in upgrade (in reverse order of creation)
    for idx in [
        'ix_storage_reservations_status_expires_at',
        'ix_ami_user_status_memory',
        'ix_sessions_token_family_status',
        'ix_sessions_user_status_expires_at',
        'ix_scanner_reports_user_status_created',
        'ix_sync_changes_user_change_seq',
        'ix_pending_confirmations_status_expires_at',
        'ix_tool_grants_status_expires_at',
        'ix_idempotency_records_status_expires_at',
        'ix_agent_runs_user_updated_at',
        'ix_conversations_user_updated_at',
        'ix_task_reminders_user_updated_at',
        'ix_planning_proposals_user_updated_at',
        'ix_tasks_user_updated_at',
    ]:
        op.drop_index(idx)

    # expression indexes
    op.execute("DROP INDEX IF EXISTS uq_users_phone_e164_norm")
    op.execute("DROP INDEX IF EXISTS uq_users_email_lower")

    with op.batch_alter_table('agent_runs') as batch_op:
        batch_op.drop_constraint('ck_agent_runs_output_tokens_nonneg', type_='check')
        batch_op.drop_constraint('ck_agent_runs_tokens_nonneg', type_='check')
        batch_op.drop_constraint('ck_agent_runs_finished_after_started', type_='check')
    with op.batch_alter_table('conversations') as batch_op:
        batch_op.drop_constraint('fk_conversations_device', type_='foreignkey')
    with op.batch_alter_table('tasks') as batch_op:
        batch_op.alter_column('priority', existing_type=sa.Integer(), server_default=None, existing_nullable=False)

    op.drop_table('audit_events')
    op.drop_table('usage_events')
    op.drop_table('outbox_events')
    op.drop_table('storage_reservations')
    op.drop_table('message_attachments')
    op.drop_table('storage_objects')
    op.drop_table('storage_quotas')
    op.drop_table('task_recurrence_rules')
    op.drop_table('preference_observations')
    op.drop_table('user_preferences')
    op.drop_table('agent_memory_items')
    op.drop_table('session_token_history')
    op.drop_table('sessions')
