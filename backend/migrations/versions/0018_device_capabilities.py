"""0018 device capability synchronization fields.

Adds the reported capability map and its observation timestamp to ``devices``.
The device row remains the single source of truth for what this installation
can currently do; no separate capability table or endpoint family is added.
"""
from __future__ import annotations

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0018_device_capabilities"
down_revision: Union[str, Sequence[str], None] = "0017_device_action_delivery"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    with op.batch_alter_table("devices") as batch_op:
        batch_op.add_column(sa.Column("capabilities", sa.JSON(), nullable=True))
        batch_op.add_column(
            sa.Column("capabilities_observed_at", sa.DateTime(timezone=True), nullable=True)
        )


def downgrade() -> None:
    with op.batch_alter_table("devices") as batch_op:
        batch_op.drop_column("capabilities_observed_at")
        batch_op.drop_column("capabilities")
