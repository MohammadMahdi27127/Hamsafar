"""0014 Merge search/research and OTP migration heads.

Revision ID: 0014_merge_search_otp
Revises: 0012_research_engine, 0013_otp_challenges
Create Date: 2026-12-27

This is a no-op merge revision that reconciles the two independent sibling
migrations that both descend from ``0011_sms_intelligence``:

  ``0012_research_engine``  — Search & Research extension tables
  ``0013_otp_challenges``   — OTP challenges table (phone authentication)

Both migrations are purely additive; neither references objects created by
the other, so no ordering constraint exists between them. This merge revision
creates a single unified Alembic head (``0014_merge_search_otp``) so that
``alembic upgrade head`` applies both in sequence and leaves the database in
the correct state for the combined branch.

No schema operations are performed in this revision. All DDL is in the two
parent revisions.
"""
from __future__ import annotations

from typing import Sequence, Union

revision: str = "0014_merge_search_otp"
down_revision: Union[str, Sequence[str], None] = (
    "0012_research_engine",
    "0013_otp_challenges",
)
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    """No-op: all DDL is in the two parent revisions."""


def downgrade() -> None:
    """No-op: downgrade the individual parent revisions instead."""
