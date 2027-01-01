"""0019 devices.capabilities JSON -> JSONB (canonical C-01 convention).

Migration 0018 introduced ``devices.capabilities`` as plain ``sa.JSON``; the
canonical PostgreSQL convention (established by ``0002_sync_identity_jsonb_checks``
and followed by the ORM's ``JSON().with_variant(JSONB(), "postgresql")``)
stores JSON payloads as JSONB and the schema parity contract only recognizes
JSONB. This forward migration converts the existing column in place.

- PostgreSQL: ``ALTER COLUMN ... TYPE JSONB USING capabilities::jsonb`` —
  the json -> jsonb cast is lossless and preserves NULLs.
- SQLite / other dialects: no-op; the portable JSON representation is
  unchanged and no PostgreSQL-only syntax is attempted.
- ``capabilities_observed_at`` is intentionally untouched.

Downgrade converts the column back to JSON on PostgreSQL (jsonb -> json) so a
rollback does not lose stored capability data; the historical intermediate
values remain readable by migration 0018's schema.
"""
from __future__ import annotations

from typing import Sequence, Union

from alembic import op

revision: str = "0019_device_capabilities_jsonb"
down_revision: Union[str, Sequence[str], None] = "0018_device_capabilities"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def _convert_capabilities_column(target_type: str) -> None:
    bind = op.get_bind()
    if bind.dialect.name != "postgresql":
        return
    cast = "jsonb" if target_type == "JSONB" else "json"
    op.execute(
        f"ALTER TABLE devices ALTER COLUMN capabilities "
        f"TYPE {target_type} USING capabilities::{cast}"
    )


def upgrade() -> None:
    _convert_capabilities_column("JSONB")


def downgrade() -> None:
    _convert_capabilities_column("JSON")
