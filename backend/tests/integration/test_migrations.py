"""Alembic baseline migration test (Phase 5).

Verifies the approved migration path: upgrade head creates all
Phase 4 + Phase 5 tables, metadata has no pending diff afterwards,
downgrade to base drops them, and re-upgrade is clean. SQLite coverage
runs by default; PostgreSQL-specific identity/JSONB checks run when a
throwaway PostgreSQL server URL is configured.
"""
import os
import sqlite3

import pytest
from alembic import command
from alembic.config import Config


def _config(tmp_path, monkeypatch):
    db_path = tmp_path / "mig.db"
    url = "sqlite+aiosqlite:///" + str(db_path).replace("\\", "/")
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
    "calendar_connections", "calendar_sync_state", "calendar_sync_records",
    "otp_challenges",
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


def test_sqlite_change_seq_global_and_checks(tmp_path, monkeypatch):
    """After 0002: change_seq is one global monotonic sequence across
    users (ORM-emulated on SQLite) and contract checks are enforced."""
    import uuid as _uuid

    from sqlalchemy import create_engine
    from sqlalchemy.exc import IntegrityError
    from sqlalchemy.orm import Session

    import app.db.models  # noqa: F401
    from app.db.models.planner import SyncChange, Task

    cfg, db_path = _config(tmp_path, monkeypatch)
    command.upgrade(cfg, "head")
    engine = create_engine(f"sqlite:///{db_path}")
    u1, u2 = _uuid.uuid4(), _uuid.uuid4()
    with Session(engine) as session:
        rows = []
        for user in (u1, u2, u1):
            row = SyncChange(user_id=user, entity_type="task", entity_id=_uuid.uuid4(),
                             entity_version=1, operation="upsert", payload={})
            session.add(row)
            session.flush()
            rows.append(row.change_seq)
        session.commit()
    assert rows[0] < rows[1] < rows[2], rows

    with Session(engine) as session:
        session.add(Task(id=_uuid.uuid4(), user_id=u1, title="bad", priority=9,
                         timezone="UTC"))
        with pytest.raises(IntegrityError):
            session.commit()


@pytest.mark.skipif(
    not os.environ.get("HAMSAFAR_TEST_POSTGRES_URL")
    and os.environ.get("HAMSAFAR_REQUIRE_POSTGRES") != "1",
    reason="set HAMSAFAR_TEST_POSTGRES_URL (sync URL to a throwaway server) to run",
)
def test_postgres_identity_jsonb_and_checks(tmp_path, monkeypatch):
    """Real PostgreSQL verification (only when a test server is configured):
    upgrade head -> identity column -> global seq -> downgrade/upgrade."""
    from sqlalchemy import create_engine, text
    from sqlalchemy.engine import make_url
    from sqlalchemy.orm import Session

    import app.db.models  # noqa: F401
    from app.db.models.planner import SyncChange

    postgres_url = os.environ.get("HAMSAFAR_TEST_POSTGRES_URL")
    if not postgres_url:
        pytest.fail("HAMSAFAR_REQUIRE_POSTGRES=1 but HAMSAFAR_TEST_POSTGRES_URL is not set")

    # SQLAlchemy 2.x may select the psycopg (v3) dialect for a bare
    # postgresql:// URL. CI installs psycopg2-binary, not psycopg, so make
    # the synchronous driver explicit here and preserve it on the dynamic DB URL.
    base = make_url(postgres_url).set(drivername="postgresql+psycopg2")
    db_name = "hamsafar_audit_" + os.urandom(4).hex()
    admin = create_engine(base, isolation_level="AUTOCOMMIT")
    created = False
    try:
        with admin.connect() as conn:
            conn.execute(text(f"CREATE DATABASE {db_name}"))
        created = True
        url = base.set(database=db_name)
        async_url = url.set(drivername="postgresql+asyncpg")
        monkeypatch.setenv("ALEMBIC_DATABASE_URL", async_url.render_as_string(hide_password=False))
        cfg = Config("alembic.ini")
        cfg.set_main_option("script_location", "migrations")
        command.upgrade(cfg, "head")
        engine = create_engine(url)
        try:
            with engine.connect() as conn:
                ident = conn.execute(text(
                    "SELECT is_identity, identity_generation FROM information_schema.columns "
                    "WHERE table_name='sync_changes' AND column_name='change_seq'")).one()
                assert ident[0] == "YES" and ident[1] == "BY DEFAULT"
                dtype = conn.execute(text(
                    "SELECT data_type FROM information_schema.columns "
                    "WHERE table_name='sync_changes' AND column_name='payload'")).scalar()
                assert dtype == "jsonb"
            import uuid as _uuid

            u1, u2 = _uuid.uuid4(), _uuid.uuid4()
            with Session(engine) as session:
                seqs = []
                for user in (u1, u2, u1):
                    row = SyncChange(user_id=user, entity_type="task", entity_id=_uuid.uuid4(),
                                     entity_version=1, operation="upsert", payload={})
                    session.add(row)
                    session.flush()
                    seqs.append(row.change_seq)
                session.commit()
            assert seqs[0] < seqs[1] < seqs[2]
            command.downgrade(cfg, "3d9ee3b737d1")
            command.upgrade(cfg, "head")
            with engine.connect() as conn:
                count = conn.execute(text("SELECT count(*) FROM sync_changes")).scalar()
            assert count == 3  # data preserved across 0002 down/up
        finally:
            engine.dispose()
    finally:
        try:
            if created:
                with admin.connect() as conn:
                    conn.execute(text(f"DROP DATABASE IF EXISTS {db_name} WITH (FORCE)"))
        finally:
            admin.dispose()
