"""Phase 2 composition, conversation API, and config validation tests."""
from __future__ import annotations

import asyncio
import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.core.config import ConfigurationError, Settings
from app.core.security import require_authenticated_identity
from app.db.base import Base
from app.db.models import agent as _models  # noqa: F401
from app.db.models.agent import Device
from app.main import create_app
from app.providers.base import ProviderResponse
from app.providers.mock import MockProvider


def _sqlite_runtime(tmp_path):
    engine = create_async_engine(f"sqlite+aiosqlite:///{tmp_path}/agent.db", poolclass=NullPool)

    async def create():
        async with engine.begin() as conn:
            await conn.run_sync(Base.metadata.create_all)

    asyncio.run(create())
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)

    class Runtime:
        def __init__(self):
            self.session_factory = factory

        async def dispose(self):
            await engine.dispose()

    return Runtime(), engine


def _settings(**overrides):
    return Settings(
        environment="test",
        database_url="sqlite+aiosqlite:///unused.db",
        ai_base_url="https://api.arvancloudai.ir/v1",
        ai_model="test-model",
        ai_api_key="test-key",
        **overrides,
    )


def test_partial_ai_configuration_is_rejected():
    with pytest.raises(ConfigurationError, match="AI_"):
        Settings(environment="test", database_url=None,
                 ai_base_url="https://api.arvancloudai.ir/v1").validate_for_startup()
    with pytest.raises(ConfigurationError, match="AI_TIMEOUT_SECONDS"):
        Settings(environment="test", database_url=None, ai_timeout_seconds=10).validate_for_startup()


def test_lifespan_composes_agent_and_conversation_api(tmp_path, monkeypatch):
    from app.api.v1.endpoints import conversations
    from app.agent import composition

    runtime, engine = _sqlite_runtime(tmp_path)
    provider = MockProvider([ProviderResponse(text="assistant answer", model_ref="mock-model")])
    monkeypatch.setattr(composition, "provider_from_settings", lambda settings: provider)

    user_id = str(uuid.uuid4())
    conversation_id = str(uuid.uuid4())
    other_user_id = str(uuid.uuid4())

    app = create_app(_settings(), db_runtime=runtime)
    app.dependency_overrides[require_authenticated_identity] = lambda: {"user_id": user_id}
    try:
        with TestClient(app) as client:
            assert app.state.agent_components is not None
            registry = app.state.agent_components["registry"]
            names = {m.tool_name for m in registry.list_tools()}
            assert "planner.create_task_proposal" in names
            assert "scanner.get_device_info" in names
            # Phase 3 device capabilities are registered but Android-executed:
            # no backend executor exists for them, so they can only run through
            # the device-delivery path.
            assert "scanner.open_app" in names
            assert "sms.read_messages" in names
            manifests = {m.tool_name: m for m in registry.list_tools()}
            assert manifests["scanner.open_app"].execution_target == "android"
            assert manifests["sms.read_messages"].execution_target == "android"

            created = client.post("/api/v1/agent/runs", json={
                "message": {"type": "text", "text": "hello"},
                "conversation_id": conversation_id,
                "client_message_id": str(uuid.uuid4()),
            })
            assert created.status_code == 202, created.text
            assert created.json()["run_id"] == created.json()["id"]
            run = client.get(f"/api/v1/agent/runs/{created.json()['run_id']}")
            assert run.status_code == 200
            assert run.json()["status"] == "completed"
            assert run.json()["provider_name"] == "mock"
            assert run.json()["model_name"] == "mock-model"

            messages = client.get(f"/api/v1/conversations/{conversation_id}/messages?limit=100")
            assert messages.status_code == 200
            roles = [m["role"] for m in messages.json()["items"]]
            assert roles == ["user", "assistant"]

            listed = client.get("/api/v1/conversations")
            assert listed.status_code == 200
            assert [c["id"] for c in listed.json()["items"]] == [conversation_id]

            created_conv = client.post("/api/v1/conversations", json={"title": "My chat"})
            assert created_conv.status_code == 201
            assert created_conv.json()["title"] == "My chat"

            app.dependency_overrides[require_authenticated_identity] = lambda: {"user_id": other_user_id}
            foreign = client.get(f"/api/v1/conversations/{conversation_id}/messages")
            assert foreign.status_code == 404
            foreign_run = client.post("/api/v1/agent/runs", json={
                "message": "steal",
                "conversation_id": conversation_id,
                "client_message_id": str(uuid.uuid4()),
            })
            assert foreign_run.status_code == 404
    finally:
        asyncio.run(engine.dispose())


def test_agent_run_uses_identity_device_and_preserves_followup_context(tmp_path, monkeypatch):
    from app.agent import composition

    runtime, engine = _sqlite_runtime(tmp_path)
    provider = MockProvider([
        ProviderResponse(text="first answer"),
        ProviderResponse(text="second answer"),
    ])
    monkeypatch.setattr(composition, "provider_from_settings", lambda settings: provider)

    user_uuid = uuid.uuid4()
    device_uuid = uuid.uuid4()
    other_device_uuid = uuid.uuid4()
    conversation_id = str(uuid.uuid4())

    async def seed_devices():
        async with runtime.session_factory() as session:
            session.add(Device(id=device_uuid, user_id=user_uuid, installation_id=uuid.uuid4()))
            session.add(Device(id=other_device_uuid, user_id=user_uuid, installation_id=uuid.uuid4()))
            await session.commit()

    asyncio.run(seed_devices())

    app = create_app(_settings(), db_runtime=runtime)
    app.dependency_overrides[require_authenticated_identity] = lambda: {
        "user_id": str(user_uuid),
        "device_id": str(device_uuid),
    }
    try:
        with TestClient(app) as client:
            first = client.post("/api/v1/agent/runs", json={
                "message": {"type": "text", "text": "first message"},
                "conversation_id": conversation_id,
                "client_message_id": "client-1",
                "device_id": str(other_device_uuid),
            })
            assert first.status_code == 202, first.text
            assert first.json()["device_id"] == str(device_uuid)
            first_run_id = first.json()["run_id"]

            replay = client.post("/api/v1/agent/runs", json={
                "message": {"type": "text", "text": "first message"},
                "conversation_id": conversation_id,
                "client_message_id": "client-1",
            })
            assert replay.status_code == 202, replay.text
            assert replay.json()["run_id"] == first_run_id
            assert len(provider.requests) == 1

            conflict_text = client.post("/api/v1/agent/runs", json={
                "message": "different message",
                "conversation_id": conversation_id,
                "client_message_id": "client-1",
            })
            assert conflict_text.status_code == 409, conflict_text.text
            assert conflict_text.json()["error"]["code"] == "IDEMPOTENCY_KEY_REUSED"

            conflict_conversation = client.post("/api/v1/agent/runs", json={
                "message": "first message",
                "conversation_id": str(uuid.uuid4()),
                "client_message_id": "client-1",
            })
            assert conflict_conversation.status_code == 409, conflict_conversation.text
            assert conflict_conversation.json()["error"]["code"] == "IDEMPOTENCY_KEY_REUSED"
            assert len(provider.requests) == 1

            second = client.post("/api/v1/agent/runs", json={
                "message": {"type": "text", "text": "second message"},
                "conversation_id": conversation_id,
                "client_message_id": "client-2",
            })
            assert second.status_code == 202, second.text
            assert len(provider.requests) == 2

            messages = client.get(f"/api/v1/conversations/{conversation_id}/messages?limit=100").json()["items"]
            assert [(m["role"], m["content"]) for m in messages] == [
                ("user", "first message"),
                ("assistant", "first answer"),
                ("user", "second message"),
                ("assistant", "second answer"),
            ]
            second_request = provider.requests[1].messages
            non_system = [(m["role"], m["content"]) for m in second_request if m["role"] != "system"]
            assert non_system == [
                ("user", "first message"),
                ("assistant", "first answer"),
                ("user", "second message"),
            ]
    finally:
        asyncio.run(engine.dispose())


@pytest.mark.parametrize("message", ["   ", {"type": "text", "text": "  "}])
def test_agent_run_rejects_blank_messages(message, tmp_path):
    runtime, engine = _sqlite_runtime(tmp_path)
    app = create_app(_settings(), db_runtime=runtime)
    app.dependency_overrides[require_authenticated_identity] = lambda: {"user_id": str(uuid.uuid4())}
    try:
        with TestClient(app) as client:
            response = client.post(
                "/api/v1/agent/runs",
                json={"message": message},
                headers={"Idempotency-Key": str(uuid.uuid4())},
            )
            assert response.status_code == 422
    finally:
        asyncio.run(engine.dispose())


def test_conversation_id_is_preserved_and_foreign_conversation_is_missing(tmp_path):
    from app.db.repositories.agent_repository import SqlAlchemyAgentRepository

    _runtime, engine = _sqlite_runtime(tmp_path)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    repo = SqlAlchemyAgentRepository(factory)
    user_id = str(uuid.uuid4())
    other = str(uuid.uuid4())
    supplied = str(uuid.uuid4())

    async def scenario():
        conv = await repo.ensure_conversation(user_id, supplied)
        assert conv["id"] == supplied
        assert await repo.get_conversation(user_id=user_id, conversation_id=supplied) is not None
        assert await repo.get_conversation(user_id=other, conversation_id=supplied) is None
        with pytest.raises(Exception):
            await repo.ensure_conversation(other, supplied)
        await engine.dispose()

    asyncio.run(scenario())
