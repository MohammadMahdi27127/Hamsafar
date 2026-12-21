"""Real PostgreSQL verification for Planner recurrence/approval and Sync claims.

Skipped unless HAMSAFAR_TEST_POSTGRES_URL points at a disposable
PostgreSQL server (a sync SQLAlchemy URL, e.g.
``postgresql://postgres@127.0.0.1:55432/postgres``). Each test creates a
unique database, runs Alembic to head, and drops it afterwards. Nothing
here is validated on SQLite.
"""
from __future__ import annotations

import asyncio
import base64
import os
import uuid
from datetime import datetime, timezone

import pytest
from alembic import command
from alembic.config import Config
from sqlalchemy import create_engine, func, select, text
from sqlalchemy.engine import make_url
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

from app.core.config import Settings
from app.core.errors import (
    ConflictAppError,
    NotFoundAppError,
    PreconditionFailedError,
)
from app.core.token_crypto import EnvelopeEncryptor
from app.db.models.agent import User
from app.db.models.calendar import CalendarConnection, CalendarSyncState
from app.db.models.planner import Task, TaskReminder
from app.db.models.task_recurrence_rules import TaskRecurrenceRule
from app.domains.calendar.service import CalendarService
from app.domains.planner.service import PlannerService

USER = str(uuid.uuid4())
OTHER = str(uuid.uuid4())
KEK = base64.b64encode(bytes(range(32))).decode()

TASK_ITEM = {
    "item_type": "task",
    "payload": {
        "title": "Dentist", "start_at": "2026-12-20T08:00:00Z",
        "due_at": "2026-12-20T09:00:00Z", "timezone": "Europe/Berlin",
    },
    "schema_version": "1.0", "position": 0,
}
REMINDER_ITEM = {
    "item_type": "reminder",
    "payload": {
        "task_item_position": 0, "remind_at": "2026-12-20T08:00:00Z",
        "timezone": "Europe/Berlin",
    },
    "schema_version": "1.0", "position": 1,
}


@pytest.fixture
def pg_urls(monkeypatch):
    raw = os.environ.get("HAMSAFAR_TEST_POSTGRES_URL")
    if not raw:
        if os.environ.get("HAMSAFAR_REQUIRE_POSTGRES"):
            pytest.fail("HAMSAFAR_TEST_POSTGRES_URL is required in this CI job")
        pytest.skip("set HAMSAFAR_TEST_POSTGRES_URL to a throwaway PostgreSQL server")
    base = make_url(raw)
    sync_base = base.set(drivername="postgresql+psycopg2")
    db_name = "hamsafar_plan_" + os.urandom(5).hex()
    admin = create_engine(sync_base, isolation_level="AUTOCOMMIT")
    with admin.connect() as conn:
        conn.execute(text(f'CREATE DATABASE "{db_name}"'))
    sync_url = sync_base.set(database=db_name)
    async_url = sync_base.set(drivername="postgresql+asyncpg", database=db_name)
    monkeypatch.setenv(
        "ALEMBIC_DATABASE_URL", async_url.render_as_string(hide_password=False))
    cfg = Config("alembic.ini")
    cfg.set_main_option("script_location", "migrations")
    try:
        command.upgrade(cfg, "head")
        yield sync_url, async_url
    finally:
        with admin.connect() as conn:
            conn.execute(text(f'DROP DATABASE IF EXISTS "{db_name}" WITH (FORCE)'))
        admin.dispose()


def _run(scenario, async_url):
    asyncio.run(scenario(async_url))


async def _engine(async_url, *, pool_size: int = 8):
    engine = create_async_engine(async_url, pool_size=pool_size, max_overflow=pool_size)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    async with factory() as session:
        session.add(User(id=uuid.UUID(USER), timezone="Europe/Berlin", status="active"))
        session.add(User(id=uuid.UUID(OTHER), timezone="UTC", status="active"))
        await session.commit()
    return engine, factory


async def _task(factory, user=USER):
    return await PlannerService(factory).create_task(user, {
        "title": "Standup", "timezone": "Europe/Berlin",
        "start_at": "2026-03-28T01:30:00Z", "due_at": "2026-03-28T02:00:00Z",
    })


def test_postgres_version_and_migration_head(pg_urls):
    sync_url, async_url = pg_urls

    async def scenario(url):
        engine, factory = await _engine(url)
        try:
            async with factory() as session:
                version = (await session.execute(text("SHOW server_version"))).scalar_one()
                head = (await session.execute(text("SELECT version_num FROM alembic_version"))).scalar_one()
                columns = set((await session.execute(text(
                    "SELECT column_name FROM information_schema.columns "
                    "WHERE table_name = 'task_recurrence_rules'"))).scalars())
            print(f"PostgreSQL server_version={version}, alembic head={head}")
            assert head
            assert {"version", "updated_at", "exceptions"}.issubset(columns)
        finally:
            await engine.dispose()

    _run(scenario, async_url)


def test_postgres_concurrent_proposal_approval_is_atomic(pg_urls):
    _, async_url = pg_urls

    async def scenario(url):
        engine, factory = await _engine(url)
        try:
            service = PlannerService(factory)
            proposal = await service.create_proposal(
                USER, summary="plan", items=[dict(TASK_ITEM), dict(REMINDER_ITEM)])
            results = await asyncio.gather(
                PlannerService(factory).approve_proposal(
                    USER, proposal["id"], expected_version=proposal["version"]),
                PlannerService(factory).approve_proposal(
                    USER, proposal["id"], expected_version=proposal["version"]),
                return_exceptions=True,
            )
            successes = [r for r in results if isinstance(r, dict)]
            assert successes, results
            async with factory() as session:
                tasks = (await session.execute(
                    select(func.count()).select_from(Task))).scalar_one()
                reminders = (await session.execute(
                    select(func.count()).select_from(TaskReminder))).scalar_one()
            assert (tasks, reminders) == (1, 1)
        finally:
            await engine.dispose()

    _run(scenario, async_url)


def test_postgres_concurrent_recurrence_create_one_rule(pg_urls):
    _, async_url = pg_urls

    async def scenario(url):
        engine, factory = await _engine(url)
        try:
            task = await _task(factory)
            data = {"rrule": "FREQ=DAILY", "timezone": "Europe/Berlin",
                    "starts_at": "2026-03-28T01:30:00Z"}
            results = await asyncio.gather(
                PlannerService(factory).create_recurrence(USER, task["id"], dict(data)),
                PlannerService(factory).create_recurrence(USER, task["id"], dict(data)),
                return_exceptions=True,
            )
            successes = [r for r in results if isinstance(r, dict)]
            failures = [r for r in results if isinstance(r, BaseException)]
            print(f"recurrence-create failures={[type(f).__name__ for f in failures]}")
            assert len(successes) == 1
            assert len(failures) == 1
            async with factory() as session:
                count = (await session.execute(
                    select(func.count()).select_from(TaskRecurrenceRule))).scalar_one()
            assert count == 1
        finally:
            await engine.dispose()

    _run(scenario, async_url)


def test_postgres_concurrent_recurrence_update_version_conflict(pg_urls):
    _, async_url = pg_urls

    async def scenario(url):
        engine, factory = await _engine(url)
        try:
            service = PlannerService(factory)
            task = await _task(factory)
            rule = await service.create_recurrence(USER, task["id"], {
                "rrule": "FREQ=DAILY", "timezone": "Europe/Berlin",
                "starts_at": "2026-03-28T01:30:00Z"})
            results = await asyncio.gather(
                PlannerService(factory).update_recurrence(
                    USER, task["id"], {"rrule": "FREQ=WEEKLY"},
                    expected_version=rule["version"]),
                PlannerService(factory).update_recurrence(
                    USER, task["id"], {"rrule": "FREQ=MONTHLY"},
                    expected_version=rule["version"]),
                return_exceptions=True,
            )
            assert sum(isinstance(r, dict) for r in results) == 1
            assert sum(isinstance(r, PreconditionFailedError) for r in results) == 1
            current = await service.get_recurrence(USER, task["id"])
            assert current["version"] == rule["version"] + 1
        finally:
            await engine.dispose()

    _run(scenario, async_url)


def test_postgres_recurrence_delete_and_user_isolation(pg_urls):
    _, async_url = pg_urls

    async def scenario(url):
        engine, factory = await _engine(url)
        try:
            service = PlannerService(factory)
            task = await _task(factory)
            created = await service.create_recurrence(USER, task["id"], {
                "rrule": "FREQ=DAILY;COUNT=5", "timezone": "Europe/Berlin",
                "starts_at": "2026-03-28T01:30:00Z"})
            with pytest.raises(NotFoundAppError):
                await service.get_recurrence(OTHER, task["id"])
            with pytest.raises(NotFoundAppError):
                await service.create_recurrence(OTHER, task["id"], {
                    "rrule": "FREQ=WEEKLY", "timezone": "UTC",
                    "starts_at": "2026-03-28T01:30:00Z"})
            with pytest.raises(PreconditionFailedError):
                await service.delete_recurrence(USER, task["id"], expected_version=99)
            await service.delete_recurrence(
                USER, task["id"], expected_version=created["version"])
            with pytest.raises(NotFoundAppError):
                await service.get_recurrence(USER, task["id"])
        finally:
            await engine.dispose()

    _run(scenario, async_url)


def test_postgres_recurrence_idempotent_create_replay_and_conflict(pg_urls):
    _, async_url = pg_urls

    async def scenario(url):
        engine, factory = await _engine(url)
        try:
            service = PlannerService(factory)
            task = await _task(factory)
            calls = {"n": 0}

            async def producer(session):
                calls["n"] += 1
                return 201, await service.create_recurrence(USER, task["id"], {
                    "rrule": "FREQ=DAILY", "timezone": "Europe/Berlin",
                    "starts_at": "2026-03-28T01:30:00Z"})

            scope = f"planner.recurrence.create:{task['id']}"
            _, first = await service.run_idempotent(
                USER, scope=scope, key="pg-key-1",
                request_obj={"rrule": "FREQ=DAILY"}, producer=producer)
            _, replay = await service.run_idempotent(
                USER, scope=scope, key="pg-key-1",
                request_obj={"rrule": "FREQ=DAILY"}, producer=producer)
            assert replay == first
            assert calls["n"] == 1
            with pytest.raises(ConflictAppError):
                await service.run_idempotent(
                    USER, scope=scope, key="pg-key-1",
                    request_obj={"rrule": "FREQ=WEEKLY"}, producer=producer)
        finally:
            await engine.dispose()

    _run(scenario, async_url)


def test_postgres_sync_claim_concurrency_and_stale_recovery(pg_urls):
    _, async_url = pg_urls

    async def scenario(url):
        engine, factory = await _engine(url)
        try:
            conn_id = uuid.uuid4()
            async with factory() as session:
                session.add(CalendarConnection(
                    id=conn_id, user_id=uuid.UUID(USER), provider="google",
                    status="connected", granted_scopes=[], calendar_id="cal-1"))
                await session.commit()
            settings = Settings(
                environment="test", token_kek=KEK, token_kek_version="test-v1")
            encryptor = EnvelopeEncryptor(KEK, version="test-v1")
            results = await asyncio.gather(
                CalendarService(factory, settings, encryptor, lambda: None)
                ._claim_sync(USER, conn_id, "cal-1"),
                CalendarService(factory, settings, encryptor, lambda: None)
                ._claim_sync(USER, conn_id, "cal-1"),
                return_exceptions=True,
            )
            successes = [r for r in results if not isinstance(r, BaseException)]
            failures = [r for r in results if isinstance(r, ConflictAppError)]
            assert len(successes) == 1 and len(failures) == 1
            assert failures[0].code == "SYNC_IN_PROGRESS"
            # Stale claim recovery: an old running claim may be re-claimed.
            async with factory() as session:
                await session.execute(
                    CalendarSyncState.__table__.update().values(
                        status="running",
                        updated_at=datetime(2000, 1, 1, tzinfo=timezone.utc),
                    )
                )
                await session.commit()
            await CalendarService(factory, settings, encryptor, lambda: None) \
                ._claim_sync(USER, conn_id, "cal-1")
        finally:
            await engine.dispose()

    _run(scenario, async_url)
