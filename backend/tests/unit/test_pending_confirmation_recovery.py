"""Pending-confirmation recovery contract tests (Phase D).

Covers the secure recovery endpoint
``GET /api/v1/agent/runs/{run_id}/pending-confirmation``:

* a pending confirmation returns the invocation/confirmation ids, the bound
  input hash, the summary and a freshly rotated one-time token;
* rotation invalidates the previously issued token (old token can no longer
  approve; the new one can);
* the raw token never appears in durable run events;
* another user cannot read the confirmation (404);
* terminal/expired confirmations are returned without a token.

SQLite (aiosqlite, test-only create_all) stands in for PostgreSQL; no network,
no real provider.
"""
from __future__ import annotations

import asyncio
import uuid

from fastapi.testclient import TestClient
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.agent.confirmation_service import ConfirmationManager
from app.agent.orchestrator import build_central_agent
from app.agent.tool_registry import ToolManifest, ToolRegistry, hash_tool_input
from app.core.config import Settings
from app.core.errors import NotFoundAppError
from app.core.security import require_authenticated_identity
from app.db.base import Base
from app.db.models import agent as _models  # noqa: F401  (registers tables)
from app.db.repositories.agent_repository import SqlAlchemyAgentRepository
from app.main import create_app
from app.providers.base import ProviderResponse, ToolCallProposal
from app.providers.mock import MockProvider

USER = str(uuid.uuid4())
OTHER_USER = str(uuid.uuid4())
PERMS = frozenset({"guarded.use"})

GUARDED_INPUT = {
    "type": "object",
    "properties": {"text": {"type": "string", "minLength": 1}},
    "required": ["text"],
    "additionalProperties": False,
}
GUARDED_OUTPUT = {
    "type": "object",
    "properties": {"echoed": {"type": "string"}},
    "required": ["echoed"],
    "additionalProperties": False,
}


def guarded_manifest(**over) -> ToolManifest:
    base = dict(
        tool_name="guarded", tool_version="1", description="Requires confirmation",
        input_schema=GUARDED_INPUT, output_schema=GUARDED_OUTPUT,
        execution_target="backend", risk_level="high", confirmation_policy="always",
        required_permissions=["guarded.use"], idempotent=False)
    base.update(over)
    return ToolManifest(**base)


async def _make_runtime(tmp_path, script):
    url = f"sqlite+aiosqlite:///{tmp_path}/pending.db"
    engine = create_async_engine(url, poolclass=NullPool)
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    repo = SqlAlchemyAgentRepository(factory)
    registry = ToolRegistry()
    registry.register(guarded_manifest())

    async def guarded_exec(args, ctx):
        return {"echoed": args["text"]}

    components = build_central_agent(
        repository=repo, provider=MockProvider(script), registry=registry,
        backend_executors={("guarded", "1"): guarded_exec},
    )
    components["engine"] = engine
    return components


def _client(components, identity_user=USER):
    async def identity():
        return {"user_id": identity_user, "granted_permissions": set(PERMS)}

    app = create_app(Settings(environment="test", database_url=None), agent_components=components)
    app.dependency_overrides[require_authenticated_identity] = identity
    return TestClient(app)


def _start_awaiting_confirmation(client) -> str:
    created = client.post(
        "/api/v1/agent/runs",
        json={"message": "guard it"},
        headers={"Idempotency-Key": "pc-run-1"},
    )
    assert created.status_code == 202, created.text
    run_id = created.json()["id"]
    snapshot = client.get(f"/api/v1/agent/runs/{run_id}")
    assert snapshot.status_code == 200
    assert snapshot.json()["status"] == "awaiting_confirmation"
    return run_id


# ---------------------------------------------------------------------------
# Endpoint: pending recovery + token rotation
# ---------------------------------------------------------------------------

def test_pending_confirmation_recovers_and_rotates_token(tmp_path):
    async def build():
        return await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "secret"})]),
            ProviderResponse(text="done after guard"),
        ])

    components = asyncio.run(build())
    try:
        with _client(components) as client:
            run_id = _start_awaiting_confirmation(client)

            first = client.get(f"/api/v1/agent/runs/{run_id}/pending-confirmation")
            assert first.status_code == 200, first.text
            body = first.json()
            assert body["status"] == "pending"
            assert body["run_id"] == run_id
            assert body["requested_action_summary"]
            # The confirmation card must expose the exact operation identity
            # and the redacted parameters (plain text args stay visible).
            summary = body["requested_action_summary"]
            assert "guarded@1" in summary
            assert "text=secret" in summary
            assert body["bound_input_hash"] == hash_tool_input({"text": "secret"})
            token1 = body["token"]
            invocation_id = body["invocation_id"]
            confirmation_id = body["confirmation_id"]
            assert token1

            # A second recovery rotates the token; the first is invalidated.
            second = client.get(f"/api/v1/agent/runs/{run_id}/pending-confirmation")
            assert second.status_code == 200
            token2 = second.json()["token"]
            assert token2 and token2 != token1

            # The stale token is rejected (403), the fresh one succeeds.
            stale = client.post(
                f"/api/v1/agent/invocations/{invocation_id}/confirm",
                json={"confirmation_id": confirmation_id, "input_hash": body["bound_input_hash"],
                      "token": token1},
            )
            assert stale.status_code == 403, stale.text
            fresh = client.post(
                f"/api/v1/agent/invocations/{invocation_id}/confirm",
                json={"confirmation_id": confirmation_id, "input_hash": body["bound_input_hash"],
                      "token": token2},
            )
            assert fresh.status_code == 200, fresh.text

            # After approval the run is no longer awaiting confirmation.
            after = client.get(f"/api/v1/agent/runs/{run_id}/pending-confirmation")
            assert after.status_code == 404
            snapshot = client.get(f"/api/v1/agent/runs/{run_id}")
            assert snapshot.json()["status"] == "completed"
    finally:
        asyncio.run(components["engine"].dispose())


def test_raw_token_is_never_persisted_in_run_events(tmp_path):
    async def build():
        return await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "secret"})]),
            ProviderResponse(text="done"),
        ])

    components = asyncio.run(build())
    try:
        with _client(components) as client:
            run_id = _start_awaiting_confirmation(client)
            recovered = client.get(f"/api/v1/agent/runs/{run_id}/pending-confirmation")
            token = recovered.json()["token"]
            assert token

            events = client.get(f"/api/v1/agent/runs/{run_id}/events")
            assert events.status_code == 200
            assert token not in events.text
            # The awaiting event carries only non-secret metadata.
            assert "tool.awaiting_confirmation" in events.text
    finally:
        asyncio.run(components["engine"].dispose())


def test_other_user_cannot_read_pending_confirmation(tmp_path):
    async def build():
        return await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "secret"})]),
            ProviderResponse(text="done"),
        ])

    components = asyncio.run(build())
    try:
        with _client(components) as client:
            run_id = _start_awaiting_confirmation(client)
        # A different authenticated user must not see it.
        with _client(components, identity_user=OTHER_USER) as other:
            resp = other.get(f"/api/v1/agent/runs/{run_id}/pending-confirmation")
            assert resp.status_code == 404
    finally:
        asyncio.run(components["engine"].dispose())


def test_no_pending_confirmation_returns_404(tmp_path):
    async def build():
        return await _make_runtime(tmp_path, [ProviderResponse(text="just text")])

    components = asyncio.run(build())
    try:
        with _client(components) as client:
            created = client.post(
                "/api/v1/agent/runs", json={"message": "hi"},
                headers={"Idempotency-Key": "pc-run-2"})
            run_id = created.json()["id"]
            resp = client.get(f"/api/v1/agent/runs/{run_id}/pending-confirmation")
            assert resp.status_code == 404
    finally:
        asyncio.run(components["engine"].dispose())


# ---------------------------------------------------------------------------
# Manager-level: expiry / consumption / ownership / invocation binding
# ---------------------------------------------------------------------------

def test_recover_pending_expired_returns_status_without_token(tmp_path):
    async def scenario():
        components = await _make_runtime(tmp_path, [])
        try:
            repo = components["repository"]
            manager: ConfirmationManager = components["confirmations"]
            run = await components["orchestrator"].start_run(user_id=USER, user_text="setup")
            invocation = await repo.create_invocation(
                user_id=USER, run_id=run["id"], tool_name="guarded", tool_version="1",
                execution_target="backend", risk_level="high", input_schema_version="1",
                input_hash=hash_tool_input({"text": "x"}), input_payload={"text": "x"})
            issued = await manager.create(
                user_id=USER, invocation_id=invocation["id"],
                input_hash=invocation["input_hash"], display_summary="X", ttl_seconds=-10)

            recovered = await manager.recover_pending(
                user_id=USER, confirmation_id=issued.confirmation_id,
                invocation_id=invocation["id"])
            assert recovered.status == "expired"
            assert recovered.token is None
            assert recovered.bound_input_hash == invocation["input_hash"]
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_recover_pending_other_user_is_not_found(tmp_path):
    async def scenario():
        components = await _make_runtime(tmp_path, [])
        try:
            repo = components["repository"]
            manager: ConfirmationManager = components["confirmations"]
            run = await components["orchestrator"].start_run(user_id=USER, user_text="setup")
            invocation = await repo.create_invocation(
                user_id=USER, run_id=run["id"], tool_name="guarded", tool_version="1",
                execution_target="backend", risk_level="high", input_schema_version="1",
                input_hash=hash_tool_input({"text": "x"}), input_payload={"text": "x"})
            issued = await manager.create(
                user_id=USER, invocation_id=invocation["id"],
                input_hash=invocation["input_hash"], display_summary="X")

            try:
                await manager.recover_pending(
                    user_id=OTHER_USER, confirmation_id=issued.confirmation_id,
                    invocation_id=invocation["id"])
                assert False, "expected NotFoundAppError"
            except NotFoundAppError:
                pass
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_recover_pending_invocation_mismatch_rejected(tmp_path):
    async def scenario():
        components = await _make_runtime(tmp_path, [])
        try:
            repo = components["repository"]
            manager: ConfirmationManager = components["confirmations"]
            run = await components["orchestrator"].start_run(user_id=USER, user_text="setup")
            inv_a = await repo.create_invocation(
                user_id=USER, run_id=run["id"], tool_name="guarded", tool_version="1",
                execution_target="backend", risk_level="high", input_schema_version="1",
                input_hash=hash_tool_input({"text": "a"}), input_payload={"text": "a"})
            inv_b = await repo.create_invocation(
                user_id=USER, run_id=run["id"], tool_name="guarded", tool_version="1",
                execution_target="backend", risk_level="high", input_schema_version="1",
                input_hash=hash_tool_input({"text": "b"}), input_payload={"text": "b"})
            issued = await manager.create(
                user_id=USER, invocation_id=inv_a["id"],
                input_hash=inv_a["input_hash"], display_summary="A")

            from app.agent.confirmation_service import ConfirmationError
            try:
                await manager.recover_pending(
                    user_id=USER, confirmation_id=issued.confirmation_id,
                    invocation_id=inv_b["id"])
                assert False, "expected ConfirmationError"
            except ConfirmationError as exc:
                assert exc.code == "CONFIRMATION_INVOCATION_MISMATCH"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())
