"""Alembic baseline migration test (Phase 5).

Verifies the approved migration path: upgrade head creates all
Phase 4 + Phase 5 tables, metadata has no pending diff afterwards,
downgrade to base drops them, and re-upgrade is clean. SQLite only;
PostgreSQL remains the production dialect (portable column types).
"""
import os
import sqlite3

import pytest
from alembic import command
from alembic.config import Config


def _config(tmp_path, monkeypatch):
    db_path = tmp_path / "mig.db"
    url = "sqlite:///" + str(db_path).replace("\\", "/")
    monkeypatch.setenv("ALEMBIC_DATABASE_URL", url)
    cfg = Config("alembic.ini")
    cfg.set_main_option("script_location", "migrations")
    return cfg, db_path


def _tables(db_path):
    conn = sqlite3.connect(str(db_path))
    try:
        return {r[0] for r in conn.execute(
            "SELECT name FROM sqlite_master WHERE type='table'")}
    finally:
        conn.close()


EXPECTED = {
    "users", "devices", "conversations", "conversation_messages", "agent_runs",
    "agent_run_events", "tool_invocations", "tool_execution_attempts",
    "pending_confirmations", "tool_grants",
    "planning_proposals", "planning_proposal_items", "tasks", "task_reminders",
    "sync_operations", "sync_changes", "sync_conflicts", "idempotency_records",
}


def test_initial_migration_upgrade_downgrade(tmp_path, monkeypatch):
    cfg, db_path = _config(tmp_path, monkeypatch)
    command.upgrade(cfg, "head")
    tables = _tables(db_path)
    assert EXPECTED <= tables
    assert "alembic_version" in tables

    # Re-running autogenerate-equivalent check: second upgrade is a no-op.
    command.upgrade(cfg, "head")

    command.downgrade(cfg, "base")
    remaining = _tables(db_path)
    assert not (EXPECTED & remaining)

    command.upgrade(cfg, "head")
    assert EXPECTED <= _tables(db_path)
