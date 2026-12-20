"""Durable Agent Run idempotency and atomic acceptance tests."""
from __future__ import annotations

import asyncio
import json
import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import event, func, select
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.agent.orchestrator import build_central_agent
from app.agent.tool_registry import ToolRegistry
from app.core.config import Settings
from app.core.security import require_authenticated_identity
from app.db.base import Base
from app.db.models.agent import AgentRun, AgentRunEvent, Conversation, ConversationMessage
from app.db.models.outbox import OutboxEvent
from app.db.models.planner import IdempotencyRecord
from app.db.repositories.agent_repository import RUN_IDEMPOTENCY_SCOPE, SqlAlchemyAgentRepository
from app.main import create_app
from app.providers.mock import MockProvider


async def _build(tmp_path):
    engine = create_async_engine(
        f"sqlite+aiosqlite:///{tmp_path}/idempotency.db",
        poolclass=NullPool,
    )
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    provider = MockProvider([])
    repository = SqlAlchemyAgentRepository(factory)
    components = build_central_agent(
        repository=repository,
        provider=provider,
        registry=ToolRegistry(),
    )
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
            name: int((await session.execute(select(func.count()).select_from(model))).scalar_one())
            for name, model in tables.items()
        }


def test_atomic_acceptance_inserts_message_run_idempotency_and_outbox(tmp_path):
    async def scenario():
        c = await _build(tmp_path)
        try:
            accepted, created = await c["orchestrator"].accept_run(
                user_id=str(uuid.uuid4()), user_text="atomic", idempotency_key="atomic-1")
            assert created is True
            async with c["factory"]() as session:
                records = (await session.execute(select(IdempotencyRecord))).scalars().all()
                outbox = (await session.execute(select(OutboxEvent))).scalars().all()
                assert len(records) == 1 and len(outbox) == 1
                record, outbox_event = records[0], outbox[0]
                assert record.operation_scope == RUN_IDEMPOTENCY_SCOPE
                assert record.idempotency_key == "atomic-1"
                assert record.status == "completed"
                assert len(record.request_hash) == 64
                assert record.response_reference["run_id"] == accepted["run_id"]
                assert record.response_reference["user_message_id"] == accepted["user_message_id"]
                assert outbox_event.aggregate_type == "agent_run"
                assert str(outbox_event.aggregate_id) == accepted["run_id"]
                assert outbox_event.event_type == "run.accepted"
                assert outbox_event.status == "pending"
                assert "atomic" not in json.dumps(outbox_event.payload)
                assert outbox_event.payload["run_id"] == accepted["run_id"]
                assert outbox_event.payload["user_message_id"] == accepted["user_message_id"]
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


def test_outbox_failure_rolls_back_all_acceptance_rows(tmp_path):
    async def scenario():
        c = await _build(tmp_path)
        user_id = str(uuid.uuid4())

        def fail_outbox(mapper, connection, target):
            raise RuntimeError("outbox unavailable")

        event.listen(OutboxEvent, "before_insert", fail_outbox)
        try:
            with pytest.raises(RuntimeError, match="outbox unavailable"):
                await c["orchestrator"].accept_run(
                    user_id=user_id, user_text="must rollback", idempotency_key="rollback-1")
        finally:
            event.remove(OutboxEvent, "before_insert", fail_outbox)

        assert await _counts(c) == {
            "conversations": 0, "messages": 0, "runs": 0,
            "events": 0, "outbox": 0, "idempotency": 0,
        }
        accepted, created = await c["orchestrator"].accept_run(
            user_id=user_id, user_text="must rollback", idempotency_key="rollback-1")
        assert created and accepted["status"] == "queued"
        assert await _counts(c) == {
            "conversations": 1, "messages": 1, "runs": 1,
            "events": 1, "outbox": 1, "idempotency": 1,
        }
        await c["engine"].dispose()

    asyncio.run(scenario())


def test_replay_is_durable_beyond_last_100_messages_and_cross_user_isolated(tmp_path):
    async def scenario():
        c = await _build(tmp_path)
        user_id = str(uuid.uuid4())
        other_user_id = str(uuid.uuid4())
        first, created = await c["orchestrator"].accept_run(
            user_id=user_id, user_text="old request", idempotency_key="old-key")
        assert created

        async with c["factory"]() as session:
            current = (await session.execute(
                select(func.max(ConversationMessage.sequence_no)).where(
                    ConversationMessage.conversation_id == uuid.UUID(first["conversation_id"]))
            )).scalar_one()
            for offset in range(105):
                session.add(ConversationMessage(
                    user_id=uuid.UUID(user_id),
                    conversation_id=uuid.UUID(first["conversation_id"]),
                    sequence_no=int(current) + 1 + offset,
                    role="user",
                    content=f"newer {offset}",
                ))
            await session.commit()

        replay, created_again = await c["orchestrator"].accept_run(
            user_id=user_id, user_text="old request", idempotency_key="old-key")
        assert created_again is False
        assert replay == first
        assert (await _counts(c))["runs"] == 1
        assert (await _counts(c))["outbox"] == 1
        assert (await _counts(c))["idempotency"] == 1

        other, other_created = await c["orchestrator"].accept_run(
            user_id=other_user_id, user_text="old request", idempotency_key="old-key")
        assert other_created is True and other["run_id"] != first["run_id"]
        assert (await _counts(c))["runs"] == 2
        assert (await _counts(c))["idempotency"] == 2
        await c["engine"].dispose()

    asyncio.run(scenario())


def test_concurrent_same_key_accepts_once_and_replays_to_all_callers(tmp_path):
    async def scenario():
        c = await _build(tmp_path)
        user_id = str(uuid.uuid4())
        await c["repository"].ensure_user(user_id)
        results = await asyncio.gather(*[
            c["orchestrator"].accept_run(
                user_id=user_id, user_text="race", idempotency_key="race-key")
            for _ in range(3)
        ])
        run_ids = {result[0]["run_id"] for result in results}
        assert len(run_ids) == 1
        assert sum(1 for _, created in results if created) == 1
        assert await _counts(c) == {
            "conversations": 1, "messages": 1, "runs": 1,
            "events": 1, "outbox": 1, "idempotency": 1,
        }
        assert len(c["provider"].requests) == 0
        await c["engine"].dispose()

    asyncio.run(scenario())


def test_api_header_replay_conflicts_and_legacy_body_compatibility(tmp_path):
    c = asyncio.run(_build(tmp_path))
    user_id = str(uuid.uuid4())
    other_user_id = str(uuid.uuid4())
    app = create_app(Settings(environment="test", database_url=None), agent_components=c)
    app.dependency_overrides[require_authenticated_identity] = lambda: {"user_id": user_id}
    try:
        with TestClient(app) as client:
            first = client.post(
                "/api/v1/agent/runs",
                json={"message": {"type": "text", "text": "hello"}},
                headers={"Idempotency-Key": "header-key"},
            )
            assert first.status_code == 202, first.text
            assert first.json()["status"] == "queued"
            assert len(c["provider"].requests) == 1

            replay = client.post(
                "/api/v1/agent/runs",
                json={"message": "hello"},
                headers={"Idempotency-Key": "header-key"},
            )
            assert replay.status_code == 202, replay.text
            assert replay.json() == first.json()
            assert len(c["provider"].requests) == 1

            conflict = client.post(
                "/api/v1/agent/runs",
                json={"message": "different"},
                headers={"Idempotency-Key": "header-key"},
            )
            assert conflict.status_code == 409
            assert conflict.json()["error"]["code"] == "IDEMPOTENCY_KEY_REUSED"
            assert len(c["provider"].requests) == 1

            missing = client.post("/api/v1/agent/runs", json={"message": "hello"})
            assert missing.status_code == 422
            assert missing.json()["error"]["code"] == "VALIDATION_ERROR"

            mismatch = client.post(
                "/api/v1/agent/runs",
                json={"message": "hello", "client_message_id": "body-key"},
                headers={"Idempotency-Key": "header-key-2"},
            )
            assert mismatch.status_code == 422

            legacy = client.post(
                "/api/v1/agent/runs",
                json={"message": "legacy", "client_message_id": "body-key"},
            )
            assert legacy.status_code == 202, legacy.text
            matching = client.post(
                "/api/v1/agent/runs",
                json={"message": "legacy", "client_message_id": "body-key"},
                headers={"Idempotency-Key": "body-key"},
            )
            assert matching.status_code == 202, matching.text
            assert matching.json() == legacy.json()

            app.dependency_overrides[require_authenticated_identity] = lambda: {
                "user_id": other_user_id,
            }
            isolated = client.post(
                "/api/v1/agent/runs",
                json={"message": "hello"},
                headers={"Idempotency-Key": "header-key"},
            )
            assert isolated.status_code == 202, isolated.text
            assert isolated.json()["run_id"] != first.json()["run_id"]
    finally:
        asyncio.run(c["engine"].dispose())
