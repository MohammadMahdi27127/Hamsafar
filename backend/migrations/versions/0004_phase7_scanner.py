"""Phase 7: scanner_reports / scanner_findings.

Canonical shapes: DATA_DICTIONARY §Scanner (architecture §47.4,
Appendix B). Composite ownership FKs follow the locked (user_id, id)
pattern: scanner_reports carries UQ(user_id, id); findings reference
(user_id, report_id); device_id is a composite FK to
devices(user_id, id). Summary/evidence/recommendation are JSONB on
PostgreSQL (JSON variant on SQLite, matching Phases 2/5/6 migrations).

Report status includes `partial` (Appendix B.6 job/session outcome for
mixed-success scans) in addition to the dictionary enum; flagged for
architect review in the Phase 7 report.

Downgrade drops the two new tables (new-table migration: no data
migration of pre-existing rows is possible or needed).
"""
"""phase7 scanner reports findings

Revision ID: 7f3a9c1e5b02
Revises: 60c73507bb4d
Create Date: 2026-12-12 14:30:00.000000

"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql

# revision identifiers, used by Alembic.
revision: str = '7f3a9c1e5b02'
down_revision: Union[str, None] = '60c73507bb4d'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

_JSON = sa.JSON().with_variant(postgresql.JSONB(), "postgresql")


def upgrade() -> None:
    op.create_table(
        'scanner_reports',
        sa.Column('id', sa.Uuid(), nullable=False),
        sa.Column('user_id', sa.Uuid(), nullable=False),
        sa.Column('device_id', sa.Uuid(), nullable=True),
        sa.Column('report_type', sa.String(length=32), nullable=False),
        sa.Column('status', sa.String(length=16), nullable=False),
        sa.Column('summary', _JSON, nullable=True),
        sa.Column('started_at', sa.DateTime(timezone=True), nullable=True),
        sa.Column('completed_at', sa.DateTime(timezone=True), nullable=True),
        sa.Column('created_at', sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint("report_type IN ('inventory', 'permissions', 'storage', 'hygiene')",
                           name='ck_scanner_reports_type'),
        sa.CheckConstraint(
            "status IN ('queued', 'running', 'completed', 'partial', 'failed', 'cancelled')",
            name='ck_scanner_reports_status'),
        sa.ForeignKeyConstraint(['user_id'], ['users.id'], name='fk_scanner_reports_user'),
        sa.ForeignKeyConstraint(['user_id', 'device_id'], ['devices.user_id', 'devices.id'],
                                name='fk_scanner_reports_device'),
        sa.PrimaryKeyConstraint('id'),
        sa.UniqueConstraint('user_id', 'id', name='uq_scanner_reports_user_id_id'),
    )
    op.create_index('ix_scanner_reports_user_created', 'scanner_reports',
                    ['user_id', 'created_at'], unique=False)
    op.create_table(
        'scanner_findings',
        sa.Column('id', sa.Uuid(), nullable=False),
        sa.Column('user_id', sa.Uuid(), nullable=False),
        sa.Column('report_id', sa.Uuid(), nullable=False),
        sa.Column('category', sa.String(length=32), nullable=False),
        sa.Column('severity', sa.String(length=16), nullable=False),
        sa.Column('title', sa.String(length=240), nullable=False),
        sa.Column('description', sa.Text(), nullable=True),
        sa.Column('evidence', _JSON, nullable=True),
        sa.Column('confidence', sa.Numeric(4, 3), nullable=True),
        sa.Column('recommendation', _JSON, nullable=True),
        sa.Column('status', sa.String(length=16), nullable=False),
        sa.Column('created_at', sa.DateTime(timezone=True), nullable=False),
        sa.Column('updated_at', sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint("severity IN ('info', 'low', 'medium', 'high', 'critical')",
                           name='ck_scanner_findings_severity'),
        sa.CheckConstraint("status IN ('open', 'acknowledged', 'resolved', 'dismissed')",
                           name='ck_scanner_findings_status'),
        sa.CheckConstraint("confidence IS NULL OR (confidence >= 0 AND confidence <= 1)",
                           name='ck_scanner_findings_confidence'),
        sa.ForeignKeyConstraint(['user_id', 'report_id'],
                                ['scanner_reports.user_id', 'scanner_reports.id'],
                                name='fk_scanner_findings_report'),
        sa.PrimaryKeyConstraint('id'),
    )
    op.create_index('ix_scanner_findings_user_report', 'scanner_findings',
                    ['user_id', 'report_id', 'created_at'], unique=False)


def downgrade() -> None:
    op.drop_index('ix_scanner_findings_user_report', table_name='scanner_findings')
    op.drop_table('scanner_findings')
    op.drop_index('ix_scanner_reports_user_created', table_name='scanner_reports')
    op.drop_table('scanner_reports')
