"""Alembic environment (Phase 5 baseline).

Target metadata = ``app.db.models`` (all Phase 4 agent + Phase 5
planner/sync tables). URL resolution order:
1. ``HAMS...`` env var ``ALEMBIC_DATABASE_URL`` (explicit override),
2. ``DATABASE_URL`` from bluffed ``app.core.config.Settings`` env,
3. offline ``--sql`` mode uses the same resolved URL (render only).

The models use portable types (``Uuid``/``JSON``/``DateTime(tz)``), so
the generated baseline runs on PostgreSQL (production) and SQLite
(dev/tests). NOTE: ``sync_changes.change_seq`` is a per-user sequence
assigned in application code inside the caller's transaction (see
``domains.planner.repository.next_change_seq``), guarded by
UQ(user_id, change_seq); the canonical §47 IDENTITY column is a
production-hardening follow-up for the architect's migration phase.
"""
from __future__ import annotations

import os
from logging.config import fileConfig

from alembic import context
from sqlalchemy import engine_from_config, pool

import app.db.models  # noqa: F401  (registers all tables on Base.metadata)
from app.db.base import Base

config = context.config

if config.config_file_name is not None:
    try:
        fileConfig(config.config_file_name, disable_existing_loggers=False)
    except Exception:
        pass  # minimal alembic.ini (no [loggers] sections) — logging stays default

target_metadata = Base.metadata


def _resolved_url() -> str:
    url = os.environ.get("ALEMBIC_DATABASE_URL")
    if url:
        return url
    try:
        from app.core.config import Settings

        settings = Settings()
        if settings.database_configured and settings.database_url:
            return settings.database_url
    except Exception:
        pass
    return config.get_main_option("sqlalchemy.url") or "sqlite:///./hamsafar-dev.db"


def run_migrations_offline() -> None:
    context.configure(
        url=_resolved_url(),
        target_metadata=target_metadata,
        literal_binds=True,
        dialect_opts={"paramstyle": "named"},
    )
    with context.begin_transaction():
        context.run_migrations()


def run_migrations_online() -> None:
    configuration = config.get_section(config.config_ini_section, {}) or {}
    configuration["sqlalchemy.url"] = _resolved_url()
    connectable = engine_from_config(
        configuration, prefix="sqlalchemy.", poolclass=pool.NullPool)
    with connectable.connect() as connection:
        context.configure(connection=connection, target_metadata=target_metadata)
        with context.begin_transaction():
            context.run_migrations()


if context.is_offline_mode():
    run_migrations_offline()
else:
    run_migrations_online()
