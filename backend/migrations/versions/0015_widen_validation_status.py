"""0015 Widen planning_proposal_items.validation_status to VARCHAR(32).

Revision ID: 0015_widen_validation_status
Revises: 0014_merge_search_otp
Create Date: 2026-12-28

``app.domains.planner.payloads.validate_item_payload`` emits the canonical
status ``"needs_clarification"`` (19 chars) for well-formed items lacking a
time anchor. Migration ``0001_initial_schema`` defined ``validation_status``
as ``VARCHAR(16)``, which caused ``DataError`` on PostgreSQL whenever Gmail
intelligence (or any planner flow) inserted a ``needs_clarification`` item.
SQLite ignored the length limit.

This additive migration widens the column to ``VARCHAR(32)`` with zero data
loss (metadata-only ALTER in PostgreSQL).
"""
from __future__ import annotations

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0015_widen_validation_status"
down_revision: Union[str, Sequence[str], None] = "0014_merge_search_otp"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    with op.batch_alter_table("planning_proposal_items") as batch_op:
        batch_op.alter_column(
            "validation_status",
            existing_type=sa.String(length=16),
            type_=sa.String(length=32),
            existing_nullable=False,
        )


def downgrade() -> None:
    with op.batch_alter_table("planning_proposal_items") as batch_op:
        batch_op.alter_column(
            "validation_status",
            existing_type=sa.String(length=32),
            type_=sa.String(length=16),
            existing_nullable=False,
        )
