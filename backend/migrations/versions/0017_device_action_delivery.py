"""0017 durable Android device-action polling delivery fields.

Adds lease/acknowledgement fields to ``tool_invocations``. The invocation
remains the single source-of-truth queue item; no second action table or
broker is introduced.
"""
from __future__ import annotations

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0017_device_action_delivery"
down_revision: Union[str, Sequence[str], None] = "0016_connection_account_email"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    with op.batch_alter_table("tool_invocations") as batch_op:
        batch_op.add_column(sa.Column("device_action_expires_at", sa.DateTime(timezone=True), nullable=True))
        batch_op.add_column(sa.Column("delivery_claim_id", sa.String(length=64), nullable=True))
        batch_op.add_column(sa.Column("delivery_claimed_at", sa.DateTime(timezone=True), nullable=True))
        batch_op.add_column(sa.Column("delivery_claim_expires_at", sa.DateTime(timezone=True), nullable=True))
        batch_op.add_column(sa.Column("delivery_acknowledged_at", sa.DateTime(timezone=True), nullable=True))
    op.create_index(
        "ix_tool_invocations_device_action_expires_at",
        "tool_invocations", ["device_action_expires_at"], unique=False,
    )
    op.create_index(
        "uq_tool_invocations_delivery_claim_id",
        "tool_invocations", ["delivery_claim_id"], unique=True,
    )


def downgrade() -> None:
    op.drop_index("uq_tool_invocations_delivery_claim_id", table_name="tool_invocations")
    op.drop_index("ix_tool_invocations_device_action_expires_at", table_name="tool_invocations")
    with op.batch_alter_table("tool_invocations") as batch_op:
        batch_op.drop_column("delivery_acknowledged_at")
        batch_op.drop_column("delivery_claim_expires_at")
        batch_op.drop_column("delivery_claimed_at")
        batch_op.drop_column("delivery_claim_id")
        batch_op.drop_column("device_action_expires_at")
