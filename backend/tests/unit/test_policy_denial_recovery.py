"""Phase 5.6: conversational recovery for safe permission/capability denials.

Real repository + real orchestrator + real policy engine over SQLite; the
provider is the deterministic MockProvider and the device protocol is the
existing polling contract. These tests prove:

- safe permission/capability denials never dispatch a tool or create a device
  action, yet the Central Agent can explain the denial to the user;
- hard security denials keep the previous terminal behavior;
- a repeated denied tool call cannot loop through the recovery path;
- confirmation semantics are unchanged.
"""
from __future__ import annotations

import asyncio
import uuid

from fastapi.testclient import TestClient
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.agent.orchestrator import build_central_agent
from app.agent.tool_dispatcher import PollingDeviceDelivery
from app.agent.tool_registry import ToolManifest, ToolRegistry
from app.core.config import Settings
from app.core.security import require_authenticated_identity
from app.db.base import Base
from app.db.models import agent as _models  # noqa: F401
from app.db.models.agent import Device
from app.db.repositories.agent_repository import SqlAlchemyAgentRepository
from app.main import create_app
from app.providers.base import ProviderResponse, ToolCallProposal
from app.providers.mock import MockProvider

USER = str(uuid.uuid4())
DEVICE = str(uuid.uuid4())
READ_SMS = "android.permission.READ_SMS"

INPUT_SCHEMA = {
    "type": "object",
    "properties": {"text": {"type": "string", "minLength": 1}},
    "required": ["text"],
    "additionalProperties": False,
}
OUTPUT_SCHEMA = {
    "type": "object",
    "properties": {"echoed": {"type": "string"}},
    "required": ["echoed"],
    "additionalProperties": False,
}


def _manifest(*, confirmation_policy: str = "never") -> ToolManifest:
    return ToolManifest(
        tool_name="device_echo",
        tool_version="1",
        description="Deterministic read-only device echo",
        input_schema=INPUT_SCHEMA,
        output_schema=OUTPUT_SCHEMA,
        execution_target="android",
        risk_level="low",
        confirmation_policy=confirmation_policy,
        required_permissions=[READ_SMS],
        idempotent=True,
    )


async def _build_components(tmp_path, script, *, manifest: ToolManifest | None = None):
    engine = create_async_engine(f"sqlite+aiosqlite:///{tmp_path}/denial.db", poolclass=NullPool)
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    repository = SqlAlchemyAgentRepository(factory)
    await repository.ensure_user(USER)
    async with factory() as session:
        session.add(Device(id=uuid.UUID(DEVICE), user_id=uuid.UUID(USER),
                           installation_id=uuid.uuid4(), platform="android", status="active"))
        await session.commit()

    registry = ToolRegistry()
    registry.register(manifest or _manifest())
    components = build_central_agent(
        repository=repository,
        provider=MockProvider(script),
        registry=registry,
        backend_executors={},
        device_delivery=PollingDeviceDelivery(repository),
    )
    components["engine"] = engine
    return components


def _client(components, *, user_id: str = USER, device_id: str | None = DEVICE,
            capability_states=None):
    async def identity():
        # Mirror IdentityService.authenticate_access_token: granted_permissions
        # is derived from the capability report and stays None (unknown) when
        # the device never reported.
        payload = {"user_id": user_id, "device_id": device_id}
        if capability_states is None:
            payload["granted_permissions"] = None
        else:
            payload["granted_permissions"] = frozenset(
                key for key, state in capability_states.items() if state == "granted")
            payload["capability_states"] = capability_states
        return payload

    app = create_app(Settings(environment="test", database_url=None), agent_components=components)
    app.dependency_overrides[require_authenticated_identity] = identity
    return TestClient(app)


def _start(client, key: str) -> str:
    response = client.post(
        "/api/v1/agent/runs",
        json={"message": "read my messages"},
        headers={"Idempotency-Key": key},
    )
    assert response.status_code == 202, response.text
    return response.json()["id"]


def _poll_actions(client) -> list:
    response = client.get(f"/api/v1/agent/devices/{DEVICE}/actions")
    assert response.status_code == 200, response.text
    return response.json()["items"]


def _invocations(components, run_id: str) -> list:
    return asyncio.run(components["repository"].list_invocations_for_run(
        user_id=USER, run_id=run_id))


def _events(components, run_id: str) -> list:
    return asyncio.run(components["repository"].list_events(user_id=USER, run_id=run_id))


def _tool_failed_events(components, run_id: str) -> list:
    return [e for e in _events(components, run_id) if e["event_type"] == "tool.failed"]


def test_a_permission_denied_is_explained_without_dispatch(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [
                ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "a"})]),
                ProviderResponse(text="SMS access is unavailable because the permission was denied."),
            ],
        )

    components = asyncio.run(build())
    try:
        with _client(components, capability_states={READ_SMS: "denied"}) as client:
            run_id = _start(client, "denial-a")

            snapshot = client.get(f"/api/v1/agent/runs/{run_id}").json()
            assert snapshot["status"] == "completed", snapshot
            # No tool was dispatched and no device action exists.
            assert _poll_actions(client) == []
            invocation = _invocations(components, run_id)[0]
            assert invocation["status"] == "denied"
            assert invocation["error_code"] == "PERMISSION_DENIED"
            failures = _tool_failed_events(components, run_id)
            assert failures[-1]["payload"]["reasons"] == [f"capability_denied:{READ_SMS}"]
    finally:
        asyncio.run(components["engine"].dispose())


def test_b_unsupported_capability_is_explained(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [
                ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "b"})]),
                ProviderResponse(text="This device does not support the required capability."),
            ],
        )

    components = asyncio.run(build())
    try:
        with _client(components, capability_states={READ_SMS: "unsupported"}) as client:
            run_id = _start(client, "denial-b")
            assert client.get(f"/api/v1/agent/runs/{run_id}").json()["status"] == "completed"
            assert _poll_actions(client) == []
            invocation = _invocations(components, run_id)[0]
            assert invocation["status"] == "denied"
            assert invocation["error_code"] == "UNSUPPORTED_CAPABILITY"
    finally:
        asyncio.run(components["engine"].dispose())


def test_c_unknown_permission_state_is_not_reported_as_user_denial(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [
                ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "c"})]),
                ProviderResponse(text="Permission status could not be verified."),
            ],
        )

    components = asyncio.run(build())
    try:
        # No capability report at all -> identity resolves capability_states=None.
        with _client(components) as client:
            run_id = _start(client, "denial-c")
            assert client.get(f"/api/v1/agent/runs/{run_id}").json()["status"] == "completed"
            assert _poll_actions(client) == []
            invocation = _invocations(components, run_id)[0]
            assert invocation["status"] == "denied"
            # Not a user denial: the state simply could not be verified.
            assert invocation["error_code"] == "PERMISSION_REQUIRED"
            failures = _tool_failed_events(components, run_id)
            assert failures[-1]["payload"]["reasons"] == ["permissions_unknown"]
    finally:
        asyncio.run(components["engine"].dispose())


def test_d_hard_security_denial_keeps_terminal_behavior(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "d"})])],
        )

    components = asyncio.run(build())
    try:
        # No device on the run: an android tool is a hard denial
        # (device_required_for_android_tool), never conversationally recovered.
        with _client(components, device_id=None,
                     capability_states={READ_SMS: "granted"}) as client:
            run_id = _start(client, "denial-d")
            snapshot = client.get(f"/api/v1/agent/runs/{run_id}").json()
            assert snapshot["status"] == "blocked", snapshot
            assert snapshot["error_code"] == "POLICY_DENIED"
            failures = _tool_failed_events(components, run_id)
            assert failures[-1]["payload"]["error_code"] == "POLICY_DENIED"
            assert failures[-1]["payload"]["reasons"] == ["device_required_for_android_tool"]
    finally:
        asyncio.run(components["engine"].dispose())


def test_e_repeated_denied_tool_call_cannot_loop_through_recovery(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [
                ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "e"})]),
                # Identical retry after the denial was already explained.
                ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "e"})]),
                ProviderResponse(text="The operation remains unavailable."),
            ],
        )

    components = asyncio.run(build())
    try:
        with _client(components, capability_states={READ_SMS: "denied"}) as client:
            run_id = _start(client, "denial-e")
            snapshot = client.get(f"/api/v1/agent/runs/{run_id}").json()
            # The second identical call falls back to the hard deny.
            assert snapshot["status"] == "blocked", snapshot
            assert snapshot["error_code"] == "POLICY_DENIED"
            assert _poll_actions(client) == []
            codes = [e["payload"]["error_code"] for e in _tool_failed_events(components, run_id)]
            assert codes == ["PERMISSION_DENIED", "POLICY_DENIED"], codes
            invocations = _invocations(components, run_id)
            assert len(invocations) == 1  # the same durable invocation, still denied
            assert invocations[0]["status"] == "denied"
    finally:
        asyncio.run(components["engine"].dispose())


def test_f_confirmation_required_semantics_are_unchanged(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "f"})])],
            manifest=_manifest(confirmation_policy="always"),
        )

    components = asyncio.run(build())
    try:
        with _client(components, capability_states={READ_SMS: "granted"}) as client:
            run_id = _start(client, "denial-f")
            assert client.get(f"/api/v1/agent/runs/{run_id}").json()["status"] == "awaiting_confirmation"
            assert _poll_actions(client) == []
            invocation = _invocations(components, run_id)[0]
            assert invocation["status"] == "awaiting_confirmation"
    finally:
        asyncio.run(components["engine"].dispose())
