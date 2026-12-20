"""Real PostgreSQL verification for durable Agent Run acceptance.

Skipped unless HAMSAFAR_TEST_POSTGRES_URL points at a disposable
PostgreSQL server (a sync SQLAlchemy URL, e.g.
``postgresql://postgres@127.0.0.1:55432/postgres``). Each test creates a
unique database, runs Alembic to head, and drops it afterwards.
"""
from __future__ import annotations

import asyncio
import json
import os
import uuid

import httpx
import pytest
from alembic import command
from alembic.config import Config
from sqlalchemy import create_engine, event, func, select, text
from sqlalchemy.engine import make_url
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

from app.agent.orchestrator import build_central_agent
from app.agent.tool_registry import ToolRegistry
from app.core.config import Settings
from app.core.errors import ConflictAppError
from app.core.security import require_authenticated_identity
from app.db.models.agent import AgentRun, AgentRunEvent, Conversation, ConversationMessage
from app.db.models.outbox import OutboxEvent
from app.db.models.planner import IdempotencyRecord
from app.db.repositories.agent_repository import RUN_IDEMPOTENCY_SCOPE, SqlAlchemyAgentRepository
from app.main import create_app
from app.providers.mock import MockProvider


@pytest.fixture
def pg_urls(monkeypatch):
    raw = os.environ.get("HAMSAFAR_TEST_POSTGRES_URL")
    if not raw:
        pytest.skip("set HAMSAFAR_TEST_POSTGRES_URL to a throwaway PostgreSQL server")
    base = make_url(raw)
    sync_base = base.set(drivername="postgresql+psycopg2")
    db_name = "hamsafar_idem_" + os.urandom(5).hex()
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


async def _build(async_url):
    engine = create_async_engine(async_url, pool_size=12, max_overflow=12)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    provider = MockProvider([])
    repository = SqlAlchemyAgentRepository(factory)
    components = build_central_agent(
        repository=repository, provider=provider, registry=ToolRegistry())
    components.update({"engine": engine, "factory": factory, "provider": provider})
    return components


async def _counts(components):
    async with components["factory"]() as session:
        tables = {
            "conversations": Conversation,
            "messages": ConversationMessage,
            "runs": AgentRun,
            "events": AgentRunEvent,
            "outbox": OutboxEvent,
            "idempotency": IdempotencyRecord,
        }
        return {
            name: int((await session.execute(
                select(func.count()).select_from(model))).scalar_one())
            for name, model in tables.items()
        }


def test_postgres_schema_atomic_acceptance_and_rollback(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        c = await _build(async_url)
        try:
            async with c["engine"].connect() as conn:
                constraint = (await conn.execute(text(
                    "SELECT conname FROM pg_constraint "
                    "WHERE conname = 'uq_idempotency_user_scope_key'"))).scalar()
                assert constraint == "uq_idempotency_user_scope_key"
                response_type = (await conn.execute(text(
                    "SELECT data_type FROM information_schema.columns "
                    "WHERE table_name = 'idempotency_records' "
                    "AND column_name = 'response_reference'"))).scalar()
                assert response_type == "jsonb"

            user_id = str(uuid.uuid4())

            def fail_outbox(mapper, connection, target):
                raise RuntimeError("outbox unavailable")

            event.listen(OutboxEvent, "before_insert", fail_outbox)
            try:
                with pytest.raises(RuntimeError, match="outbox unavailable"):
                    await c["orchestrator"].accept_run(
                        user_id=user_id, user_text="must rollback",
                        idempotency_key="pg-rollback")
            finally:
                event.remove(OutboxEvent, "before_insert", fail_outbox)
            assert await _counts(c) == {
                "conversations": 0, "messages": 0, "runs": 0,
                "events": 0, "outbox": 0, "idempotency": 0,
            }

            accepted, created = await c["orchestrator"].accept_run(
                user_id=user_id, user_text="atomic", idempotency_key="pg-atomic")
            assert created is True
            assert accepted["status"] == "queued"
            assert await _counts(c) == {
                "conversations": 1, "messages": 1, "runs": 1,
                "events": 1, "outbox": 1, "idempotency": 1,
            }
            async with c["factory"]() as session:
                record = (await session.execute(select(IdempotencyRecord))).scalars().one()
                outbox = (await session.execute(select(OutboxEvent))).scalars().one()
                assert record.operation_scope == RUN_IDEMPOTENCY_SCOPE
                assert record.status == "completed"
                assert record.response_reference["run_id"] == accepted["run_id"]
                assert outbox.aggregate_type == "agent_run"
                assert str(outbox.aggregate_id) == accepted["run_id"]
                assert outbox.event_type == "run.accepted"
                assert "atomic" not in json.dumps(outbox.payload)
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


def test_postgres_concurrent_same_key_accepts_once(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        c = await _build(async_url)
        try:
            user_id = str(uuid.uuid4())
            await c["repository"].ensure_user(user_id)
            results = await asyncio.wait_for(asyncio.gather(*[
                c["orchestrator"].accept_run(
                    user_id=user_id, user_text="race", idempotency_key="pg-race")
                for _ in range(8)
            ]), timeout=30)
            assert len({result[0]["run_id"] for result in results}) == 1
            assert sum(1 for _, created in results if created) == 1
            assert await _counts(c) == {
                "conversations": 1, "messages": 1, "runs": 1,
                "events": 1, "outbox": 1, "idempotency": 1,
            }
            assert len(c["provider"].requests) == 0
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


def test_postgres_concurrent_same_key_different_payload_conflicts(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        c = await _build(async_url)
        try:
            user_id = str(uuid.uuid4())
            await c["repository"].ensure_user(user_id)
            results = await asyncio.wait_for(asyncio.gather(
                c["orchestrator"].accept_run(
                    user_id=user_id, user_text="first", idempotency_key="pg-conflict"),
                c["orchestrator"].accept_run(
                    user_id=user_id, user_text="second", idempotency_key="pg-conflict"),
                return_exceptions=True,
            ), timeout=30)
            accepted = [r for r in results if isinstance(r, tuple)]
            errors = [r for r in results if isinstance(r, ConflictAppError)]
            assert len(accepted) == 1 and accepted[0][1] is True
            assert len(errors) == 1
            assert errors[0].code == "IDEMPOTENCY_KEY_REUSED"
            assert await _counts(c) == {
                "conversations": 1, "messages": 1, "runs": 1,
                "events": 1, "outbox": 1, "idempotency": 1,
            }
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


def test_postgres_concurrent_distinct_keys_same_conversation(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        c = await _build(async_url)
        try:
            user_id = str(uuid.uuid4())
            conversation_id = str(uuid.uuid4())
            await c["repository"].ensure_user(user_id)
            results = await asyncio.wait_for(asyncio.gather(*[
                c["orchestrator"].accept_run(
                    user_id=user_id, user_text=f"message-{index}",
                    conversation_id=conversation_id,
                    idempotency_key=f"pg-distinct-{index}")
                for index in range(4)
            ]), timeout=30)
            assert all(created for _, created in results)
            assert len({accepted["run_id"] for accepted, _ in results}) == 4
            assert await _counts(c) == {
                "conversations": 1, "messages": 4, "runs": 4,
                "events": 4, "outbox": 4, "idempotency": 4,
            }
            async with c["factory"]() as session:
                seqs = (await session.execute(
                    select(ConversationMessage.sequence_no).order_by(
                        ConversationMessage.sequence_no))).scalars().all()
                assert list(seqs) == [1, 2, 3, 4]
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


def test_postgres_api_replay_conflict_isolation_and_provider_once(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        c = await _build(async_url)
        try:
            user_id = str(uuid.uuid4())
            other_user_id = str(uuid.uuid4())
            app = create_app(
                Settings(environment="test", database_url=None),
                agent_components=c,
            )
            app.dependency_overrides[require_authenticated_identity] = (
                lambda: {"user_id": user_id})
            transport = httpx.ASGITransport(app=app)
            async with httpx.AsyncClient(
                    transport=transport, base_url="http://testserver") as client:
                first = await client.post(
                    "/api/v1/agent/runs",
                    json={"message": {"type": "text", "text": "hello"}},
                    headers={"Idempotency-Key": "pg-api-key"},
                )
                assert first.status_code == 202, first.text
                replay = await client.post(
                    "/api/v1/agent/runs",
                    json={"message": "hello"},
                    headers={"Idempotency-Key": "pg-api-key"},
                )
                assert replay.status_code == 202, replay.text
                assert replay.json() == first.json()
                conflict = await client.post(
                    "/api/v1/agent/runs",
                    json={"message": "different"},
                    headers={"Idempotency-Key": "pg-api-key"},
                )
                assert conflict.status_code == 409
                assert conflict.json()["error"]["code"] == "IDEMPOTENCY_KEY_REUSED"
                assert len(c["provider"].requests) == 1

                run = await c["repository"].get_run(
                    first.json()["run_id"], user_id=user_id)
                assert run["status"] == "completed"

                app.dependency_overrides[require_authenticated_identity] = (
                    lambda: {"user_id": other_user_id})
                isolated = await client.post(
                    "/api/v1/agent/runs",
                    json={"message": "hello"},
                    headers={"Idempotency-Key": "pg-api-key"},
                )
                assert isolated.status_code == 202, isolated.text
                assert isolated.json()["run_id"] != first.json()["run_id"]
                assert len(c["provider"].requests) == 2
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())
