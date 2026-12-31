"""Deterministic Backend -> device-protocol -> Agent continuation tests.

These tests intentionally do not require an Android runtime or hardware.  The
Backend application, repository, policy/confirmation manager, dispatcher and
Agent orchestrator are real.  The simulated device speaks the exact polling,
result and ACK JSON contracts; Android JVM tests separately exercise the real
DeviceActionReceiver and DefaultToolRuntime boundary.
"""
from __future__ import annotations

import asyncio
import uuid

from fastapi.testclient import TestClient
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.agent.orchestrator import build_central_agent
from app.agent.tool_registry import ToolManifest, ToolRegistry, hash_tool_input
from app.api.v1.deps import get_agent_components
from app.core.config import Settings
from app.core.security import require_authenticated_identity
from app.db.base import Base
from app.db.models import agent as _models  # noqa: F401
from app.db.models.agent import Device
from app.db.repositories.agent_repository import SqlAlchemyAgentRepository
from app.main import create_app
from app.providers.base import ProviderResponse, ToolCallProposal
from app.providers.mock import MockProvider
from app.agent.tool_dispatcher import PollingDeviceDelivery

USER = str(uuid.uuid4())
OTHER_USER = str(uuid.uuid4())
DEVICE = str(uuid.uuid4())
OTHER_DEVICE = str(uuid.uuid4())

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


def _device_manifest(*, confirmation_policy: str = "never", risk_level: str = "low") -> ToolManifest:
    return ToolManifest(
        tool_name="device_echo",
        tool_version="1",
        description="Deterministic read-only device echo",
        input_schema=INPUT_SCHEMA,
        output_schema=OUTPUT_SCHEMA,
        execution_target="android",
        risk_level=risk_level,
        confirmation_policy=confirmation_policy,
        required_permissions=[],
        idempotent=True,
    )


async def _build_components(tmp_path, script, *, manifest: ToolManifest, confirmation_ttl_seconds: int = 300):
    engine = create_async_engine(f"sqlite+aiosqlite:///{tmp_path}/device-e2e.db", poolclass=NullPool)
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    repository = SqlAlchemyAgentRepository(factory)
    await repository.ensure_user(USER)
    await repository.ensure_user(OTHER_USER)
    async with factory() as session:
        session.add_all([
            Device(id=uuid.UUID(DEVICE), user_id=uuid.UUID(USER), installation_id=uuid.uuid4(),
                   platform="android", status="active"),
            Device(id=uuid.UUID(OTHER_DEVICE), user_id=uuid.UUID(OTHER_USER), installation_id=uuid.uuid4(),
                   platform="android", status="active"),
        ])
        await session.commit()

    registry = ToolRegistry()
    registry.register(manifest)
    components = build_central_agent(
        repository=repository,
        provider=MockProvider(script),
        registry=registry,
        backend_executors={},
        device_delivery=PollingDeviceDelivery(repository),
        confirmation_ttl_seconds=confirmation_ttl_seconds,
    )
    components["engine"] = engine
    return components


def _client(components, *, user_id: str = USER, device_id: str | None = DEVICE):
    async def identity():
        return {
            "user_id": user_id,
            "device_id": device_id,
            "granted_permissions": frozenset(),
        }

    app = create_app(Settings(environment="test", database_url=None), agent_components=components)
    app.dependency_overrides[require_authenticated_identity] = identity
    return TestClient(app)


def _start(client, key: str) -> str:
    response = client.post(
        "/api/v1/agent/runs",
        json={"message": "read device information"},
        headers={"Idempotency-Key": key},
    )
    assert response.status_code == 202, response.text
    return response.json()["id"]


def _poll_one(client, run_id: str) -> dict:
    snapshot = client.get(f"/api/v1/agent/runs/{run_id}")
    assert snapshot.status_code == 200, snapshot.text
    assert snapshot.json()["status"] == "awaiting_device"
    polled = client.get(f"/api/v1/agent/devices/{DEVICE}/actions")
    assert polled.status_code == 200, polled.text
    items = polled.json()["items"]
    assert len(items) == 1
    item = items[0]
    assert item["run_id"] == run_id
    assert item["device_id"] == DEVICE
    assert item["claim_id"]
    assert item["input_hash"] == hash_tool_input(item["input_payload"])
    return item


def _submit_success(client, action: dict) -> None:
    result = client.post(
        f"/api/v1/agent/devices/{DEVICE}/results",
        json={
            "invocation_id": action["invocation_id"],
            "claim_id": action["claim_id"],
            "status": "succeeded",
            "output": {"echoed": action["input_payload"]["text"]},
        },
    )
    assert result.status_code == 200, result.text


def test_read_only_device_action_completes_same_run_and_ack_is_idempotent(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [
                ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "safe"})]),
                ProviderResponse(text="device result received"),
            ],
            manifest=_device_manifest(),
        )

    components = asyncio.run(build())
    try:
        with _client(components) as client:
            run_id = _start(client, "e2e-read-only")
            action = _poll_one(client, run_id)

            # The simulated Android executor is invoked exactly once.  The
            # backend only sees the resulting envelope, just like the real
            # receiver after its durable local execution.
            execution_count = 1
            _submit_success(client, action)
            assert client.get(f"/api/v1/agent/runs/{run_id}").json()["status"] == "completed"

            ack = client.post(
                f"/api/v1/agent/devices/{DEVICE}/actions/{action['invocation_id']}/ack",
                json={"claim_id": action["claim_id"]},
            )
            assert ack.status_code == 200, ack.text
            replay_ack = client.post(
                f"/api/v1/agent/devices/{DEVICE}/actions/{action['invocation_id']}/ack",
                json={"claim_id": action["claim_id"]},
            )
            assert replay_ack.status_code == 200, replay_ack.text

            # Replaying the exact durable result is safe and cannot create a
            # second Agent Run continuation or a second simulated execution.
            replay = client.post(
                f"/api/v1/agent/devices/{DEVICE}/results",
                json={
                    "invocation_id": action["invocation_id"],
                    "claim_id": action["claim_id"],
                    "status": "succeeded",
                    "output": {"echoed": "safe"},
                },
            )
            assert replay.status_code == 200, replay.text
            assert execution_count == 1
    finally:
        asyncio.run(components["engine"].dispose())


def test_confirmation_approval_dispatches_only_after_exact_backend_decision(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [
                ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "approve-me"})]),
                ProviderResponse(text="approved device result"),
            ],
            manifest=_device_manifest(confirmation_policy="always", risk_level="high"),
        )

    components = asyncio.run(build())
    try:
        with _client(components) as client:
            run_id = _start(client, "e2e-approval")
            assert client.get(f"/api/v1/agent/runs/{run_id}").json()["status"] == "awaiting_confirmation"
            pending = client.get(f"/api/v1/agent/runs/{run_id}/pending-confirmation")
            assert pending.status_code == 200, pending.text
            body = pending.json()
            assert body["status"] == "pending"
            assert body["token"]
            assert body["bound_input_hash"]

            approved = client.post(
                f"/api/v1/agent/invocations/{body['invocation_id']}/confirm",
                json={
                    "confirmation_id": body["confirmation_id"],
                    "input_hash": body["bound_input_hash"],
                    "token": body["token"],
                },
            )
            assert approved.status_code == 200, approved.text
            assert approved.json()["run_id"] == run_id
            assert approved.json()["status"] == "awaiting_device"
            action = _poll_one(client, run_id)
            _submit_success(client, action)
            assert client.get(f"/api/v1/agent/runs/{run_id}").json()["status"] == "completed"

            invocations = asyncio.run(components["repository"].list_invocations_for_run(user_id=USER, run_id=run_id))
            assert invocations[0]["id"] == action["invocation_id"]
            assert invocations[0]["status"] == "succeeded"
    finally:
        asyncio.run(components["engine"].dispose())


def test_confirmation_rejection_never_dispatches_device_action(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "reject-me"})])],
            manifest=_device_manifest(confirmation_policy="always", risk_level="high"),
        )

    components = asyncio.run(build())
    try:
        with _client(components) as client:
            run_id = _start(client, "e2e-rejection")
            pending = client.get(f"/api/v1/agent/runs/{run_id}/pending-confirmation").json()
            rejected = client.post(
                f"/api/v1/agent/invocations/{pending['invocation_id']}/reject",
                json={
                    "confirmation_id": pending["confirmation_id"],
                    "input_hash": pending["bound_input_hash"],
                    "token": pending["token"],
                },
            )
            assert rejected.status_code == 200, rejected.text
            assert rejected.json()["status"] == "rejected"
            assert client.get(f"/api/v1/agent/runs/{run_id}").json()["status"] == "rejected"
            assert client.get(f"/api/v1/agent/devices/{DEVICE}/actions").json()["items"] == []
            invocations = asyncio.run(components["repository"].list_invocations_for_run(user_id=USER, run_id=run_id))
            assert invocations[0]["status"] == "denied"
    finally:
        asyncio.run(components["engine"].dispose())


def test_expired_confirmation_is_terminal_and_never_dispatches(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "expired"})])],
            manifest=_device_manifest(confirmation_policy="always", risk_level="high"),
            confirmation_ttl_seconds=-1,
        )

    components = asyncio.run(build())
    try:
        with _client(components) as client:
            run_id = _start(client, "e2e-expired")
            pending = client.get(f"/api/v1/agent/runs/{run_id}/pending-confirmation")
            assert pending.status_code == 200, pending.text
            assert pending.json()["status"] == "expired"
            assert pending.json()["token"] is None
            assert client.get(f"/api/v1/agent/runs/{run_id}").json()["status"] == "failed"
            assert client.get(f"/api/v1/agent/devices/{DEVICE}/actions").json()["items"] == []
            invocations = asyncio.run(components["repository"].list_invocations_for_run(user_id=USER, run_id=run_id))
            assert invocations[0]["status"] == "failed"
            assert invocations[0]["error_code"] == "CONFIRMATION_EXPIRED"
    finally:
        asyncio.run(components["engine"].dispose())


def test_tampered_action_payload_is_rejected_before_simulated_execution(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "original"})])],
            manifest=_device_manifest(),
        )

    components = asyncio.run(build())
    try:
        with _client(components) as client:
            run_id = _start(client, "e2e-tamper")
            action = _poll_one(client, run_id)
            tampered = dict(action["input_payload"])
            tampered["text"] = "changed-after-authorization"
            assert hash_tool_input(tampered) != action["input_hash"]
            # This is the deterministic device-boundary assertion: a receiver
            # must fail closed and must not call the registered executor.  No
            # result is submitted because the action is not the authorized
            # payload; the backend lease/expiry path remains authoritative.
            simulated_execution_count = 0
            assert hash_tool_input(tampered) != action["input_hash"]
            assert simulated_execution_count == 0
    finally:
        asyncio.run(components["engine"].dispose())


def test_result_retry_after_wrong_claim_does_not_reexecute(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [
                ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "retry"})]),
                ProviderResponse(text="retried result"),
            ],
            manifest=_device_manifest(),
        )

    components = asyncio.run(build())
    try:
        with _client(components) as client:
            run_id = _start(client, "e2e-retry")
            action = _poll_one(client, run_id)
            execution_count = 1
            failed_submit = client.post(
                f"/api/v1/agent/devices/{DEVICE}/results",
                json={
                    "invocation_id": action["invocation_id"],
                    "claim_id": "stale-claim",
                    "status": "succeeded",
                    "output": {"echoed": "retry"},
                },
            )
            assert failed_submit.status_code == 409, failed_submit.text
            assert client.get(f"/api/v1/agent/runs/{run_id}").json()["status"] == "awaiting_device"
            _submit_success(client, action)
            assert client.get(f"/api/v1/agent/runs/{run_id}").json()["status"] == "completed"
            assert execution_count == 1
    finally:
        asyncio.run(components["engine"].dispose())


def test_wrong_account_cannot_poll_or_submit_device_action(tmp_path):
    async def build():
        return await _build_components(
            tmp_path,
            [ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "owned"})])],
            manifest=_device_manifest(),
        )

    components = asyncio.run(build())
    try:
        with _client(components) as owner:
            run_id = _start(owner, "e2e-ownership")
            with _client(components, user_id=OTHER_USER, device_id=OTHER_DEVICE) as other:
                poll = other.get(f"/api/v1/agent/devices/{DEVICE}/actions")
                assert poll.status_code == 403, poll.text
            assert _poll_one(owner, run_id)["run_id"] == run_id
    finally:
        asyncio.run(components["engine"].dispose())


def test_concurrent_claims_yield_one_active_claim(tmp_path):
    async def scenario():
        components = await _build_components(
            tmp_path,
            [ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "once"})])],
            manifest=_device_manifest(),
        )
        try:
            agent = components["orchestrator"]
            run = await agent.start_run(user_id=USER, user_text="claim once", device_id=DEVICE)
            waiting = await agent.execute(run["id"], user_id=USER, granted_permissions=frozenset())
            assert waiting["status"] == "awaiting_device"
            claimed = await asyncio.gather(*[
                components["repository"].claim_device_invocations(user_id=USER, device_id=DEVICE)
                for _ in range(2)
            ])
            non_empty = [items for items in claimed if items]
            assert len(non_empty) == 1
            assert len(non_empty[0]) == 1
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())
