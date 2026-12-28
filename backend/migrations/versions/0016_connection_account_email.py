"""0016 Add nullable account_email to calendar_connections and gmail_connections.

Revision ID: 0016_connection_account_email
Revises: 0015_widen_validation_status
Create Date: 2026-12-28

Stores the Google-verified email address returned by the OpenID ``userinfo``
endpoint separately from the opaque ``provider_account_id`` (``sub``).
Additive and backward-compatible: existing rows keep ``NULL`` and continue
to work without re-authentication or re-encryption.
"""
from __future__ import annotations

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0016_connection_account_email"
down_revision: Union[str, Sequence[str], None] = "0015_widen_validation_status"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column(
        "calendar_connections",
        sa.Column("account_email", sa.String(length=320), nullable=True),
    )
    op.add_column(
        "gmail_connections",
        sa.Column("account_email", sa.String(length=320), nullable=True),
    )


def downgrade() -> None:
    op.drop_column("gmail_connections", "account_email")
    op.drop_column("calendar_connections", "account_email")
