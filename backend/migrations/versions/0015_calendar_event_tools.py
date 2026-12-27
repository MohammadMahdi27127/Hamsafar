"""Calendar event tools: register calendar read/write tool capabilities.

No schema change required — the existing calendar_connections,
calendar_sync_state, and calendar_sync_records tables are sufficient
for the new tool executors. This migration documents the tool
registration event.

Revision ID: 0015_calendar_event_tools
Revises: 0014_merge_search_otp
Create Date: 2026-12-27
"""
from __future__ import annotations

from alembic import op

revision = "0015_calendar_event_tools"
down_revision = "0014_merge_search_otp"
branch_labels = None
depends_on = None


def upgrade() -> None:
    pass  # No schema changes required.


def downgrade() -> None:
    pass
