"""Focused SQLite unit tests for atomic confirmation decisions and invocation binding.

These tests run against SQLite (aiosqlite) and cover single-node unit behavior:
- atomic token-hash, input-hash, ownership, expiry, status, and invocation_id
  predicates in ``cas_decision_atomic``;
- stale tokens rejected after rotation (approve & reject);
- fresh tokens accepted after rotation;
- cross-invocation and cross-user isolation (manager and HTTP API levels);
- non-consumption of pending confirmations when the invocation is no longer
  ``awaiting_confirmation``;
- recovery finalizing a rejected confirmation whose invocation remained
  ``awaiting_confirmation``;
- malformed UUIDs failing closed.

NOTE: SQLite does NOT reproduce real multi-connection PostgreSQL row-lock races.
Real overlapping-transaction PostgreSQL concurrency validation lives in
``backend/tests/integration/test_confirmation_concurrency_postgres.py``.
"""
from __future__ import annotations

import asyncio
import hashlib
import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.agent.confirmation_service import ConfirmationError, ConfirmationManager
from app.agent.orchestrator import build_central_agent
from app.agent.tool_registry import ToolManifest, ToolRegistry, hash_tool_input
from app.core.config import Settings
from app.core.errors import ForbiddenError, NotFoundAppError
from app.core.security import require_authenticated_identity
from app.db.base import Base
from app.db.models import agent as _models  # noqa: F401
from app.db.repositories.agent_repository import SqlAlchemyAgentRepository
from app.main import create_app
from app.providers.base import ProviderResponse, ToolCallProposal
from app.providers.mock import MockProvider

USER = str(uuid.uuid4())
OTHER_USER = str(uuid.uuid4())
PERMS = frozenset({"guarded.use"})
INPUT_PAYLOAD = {"text": "atomic-test"}
INPUT_HASH = hash_tool_input(INPUT_PAYLOAD)


def _sha256(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def _guarded_manifest():
    return ToolManifest(
        tool_name="guarded",
        tool_version="1",
        description="Requires confirmation",
        input_schema={
            "type": "object",
            "properties": {"text": {"type": "string", "minLength": 1}},
            "required": ["text"],
            "additionalProperties": False,
        },
        output_schema={
            "type": "object",
            "properties": {"echoed": {"type": "string"}},
            "required": ["echoed"],
        },
        execution_target="backend",
        risk_level="high",
        confirmation_policy="always",
        required_permissions=["guarded.use"],
        idempotent=False,
    )


async def _make_components(tmp_path, script=None, db_name="atomic.db"):
    url = f"sqlite+aiosqlite:///{tmp_path}/{db_name}"
    engine = create_async_engine(url, poolclass=NullPool)
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    repo = SqlAlchemyAgentRepository(factory)
    registry = ToolRegistry()
    registry.register(_guarded_manifest())

    async def guarded_exec(args, ctx):
        return {"echoed": args["text"]}

    components = build_central_agent(
        repository=repo,
        provider=MockProvider(
            script
            or [
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", INPUT_PAYLOAD)]),
                ProviderResponse(text="done"),
            ]
        ),
        registry=registry,
        backend_executors={("guarded", "1"): guarded_exec},
    )
    components["engine"] = engine
    return components


async def _create_pending_confirmation(
    components, *, user_id: str = USER, text: str = "atomic-test"
) -> tuple[str, str, str, str, str]:
    """Create a run, drive it to awaiting_confirmation, and return
    (run_id, confirmation_id, invocation_id, issued_token, input_hash)."""
    manager: ConfirmationManager = components["confirmations"]
    repo = components["repository"]
    orch = components["orchestrator"]
    run, _ = await orch.accept_run(
        user_id=user_id,
        user_text=f"run the guarded tool ({text})",
        idempotency_key=str(uuid.uuid4()),
    )
    await orch.execute(
        run["id"],
        user_id=user_id,
        granted_permissions=PERMS,
    )
    invocations = await repo.list_invocations_for_run(user_id=user_id, run_id=run["id"])
    awaiting = [i for i in invocations if i["status"] == "awaiting_confirmation"]
    assert awaiting, "No awaiting_confirmation invocation found"
    invocation = awaiting[-1]
    conf_row = await repo.get_confirmation_by_invocation(invocation["id"], user_id=user_id)
    assert conf_row is not None
    recovered = await manager.recover_pending(
        user_id=user_id,
        confirmation_id=conf_row["id"],
        invocation_id=invocation["id"],
    )
    assert recovered.status == "pending"
    assert recovered.token is not None
    return (
        run["id"],
        recovered.confirmation_id,
        invocation["id"],
        recovered.token,
        invocation["input_hash"],
    )


def _client(components, user_id: str = USER) -> TestClient:
    async def identity():
        return {"user_id": user_id, "granted_permissions": set(PERMS)}

    app = create_app(
        Settings(environment="test", database_url=None), agent_components=components
    )
    app.dependency_overrides[require_authenticated_identity] = identity
    return TestClient(app)


# ---------------------------------------------------------------------------
# Token rotation & stale-token rejection (SQLite unit checks)
# ---------------------------------------------------------------------------

def test_stale_token_rejected_after_rotation(tmp_path):
    """Old token from before a rotation must not authorize an approval."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            _, conf_id, inv_id, token1, input_hash = await _create_pending_confirmation(components)

            recovered2 = await manager.recover_pending(
                user_id=USER, confirmation_id=conf_id, invocation_id=inv_id
            )
            assert recovered2.token is not None
            assert recovered2.token != token1

            with pytest.raises(ForbiddenError):
                await manager.approve(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    presented_token=token1,
                    presented_input_hash=input_hash,
                )
            row = await repo.get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "pending"
            assert row["confirmation_token_hash"] == _sha256(recovered2.token)
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_fresh_token_accepted_after_rotation(tmp_path):
    """The token returned by the most recent rotation must succeed."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            _, conf_id, inv_id, _token1, input_hash = await _create_pending_confirmation(components)
            recovered2 = await manager.recover_pending(
                user_id=USER, confirmation_id=conf_id, invocation_id=inv_id
            )
            assert recovered2.token is not None

            result = await manager.approve(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=recovered2.token,
                presented_input_hash=input_hash,
            )
            assert result["status"] == "approved"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_stale_token_rejected_on_reject_after_rotation(tmp_path):
    """Old token from before a rotation must not authorize a rejection."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            _, conf_id, inv_id, token1, input_hash = await _create_pending_confirmation(components)

            recovered2 = await manager.recover_pending(
                user_id=USER, confirmation_id=conf_id, invocation_id=inv_id
            )
            assert recovered2.token is not None
            assert recovered2.token != token1

            with pytest.raises(ForbiddenError):
                await manager.reject(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    presented_token=token1,
                    presented_input_hash=input_hash,
                )
            row = await repo.get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "pending"
            assert row["confirmation_token_hash"] == _sha256(recovered2.token)
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_overlapping_approvals_exactly_one_succeeds_sqlite(tmp_path):
    """Two overlapping approve calls in SQLite: one wins, one gets CONFIRMATION_REPLAYED."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            _, conf_id, inv_id, token, input_hash = await _create_pending_confirmation(components)

            async def try_approve():
                try:
                    result = await manager.approve(
                        user_id=USER,
                        confirmation_id=conf_id,
                        invocation_id=inv_id,
                        presented_token=token,
                        presented_input_hash=input_hash,
                    )
                    return ("ok", result["status"])
                except ConfirmationError as exc:
                    return ("conflict", exc.code)

            results = await asyncio.gather(try_approve(), try_approve())
            assert sorted(r[0] for r in results) == ["conflict", "ok"], results
            assert next(r[1] for r in results if r[0] == "conflict") == "CONFIRMATION_REPLAYED"
            row = await repo.get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "approved"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_overlapping_rotations_only_db_active_token_valid_sqlite(tmp_path):
    """Determine winner from persisted DB hash, never from gather result order."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            _, conf_id, inv_id, _token0, input_hash = await _create_pending_confirmation(components)

            async def rotate():
                return await manager.recover_pending(
                    user_id=USER, confirmation_id=conf_id, invocation_id=inv_id
                )

            r1, r2 = await asyncio.gather(rotate(), rotate())
            tokens = [r.token for r in (r1, r2) if r.token is not None]
            assert len(tokens) == 2

            row = await repo.get_confirmation(conf_id, user_id=USER)
            active_hash = row["confirmation_token_hash"]
            matching = [t for t in tokens if _sha256(t) == active_hash]
            stale = [t for t in tokens if _sha256(t) != active_hash]
            assert len(matching) == 1
            assert len(stale) == 1

            with pytest.raises(ForbiddenError):
                await manager.approve(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    presented_token=stale[0],
                    presented_input_hash=input_hash,
                )
            still_pending = await repo.get_confirmation(conf_id, user_id=USER)
            assert still_pending["status"] == "pending"

            result = await manager.approve(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=matching[0],
                presented_input_hash=input_hash,
            )
            assert result["status"] == "approved"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_approval_with_prerotation_token_fails_without_consuming(tmp_path):
    """Sequential simulation: token issued before rotation cannot approve afterward."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            _, conf_id, inv_id, token1, input_hash = await _create_pending_confirmation(components)

            recovered = await manager.recover_pending(
                user_id=USER, confirmation_id=conf_id, invocation_id=inv_id
            )
            assert recovered.token is not None and recovered.token != token1

            with pytest.raises(ForbiddenError):
                await manager.approve(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    presented_token=token1,
                    presented_input_hash=input_hash,
                )
            row = await repo.get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "pending"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# Expiry / replay / hash mismatch
# ---------------------------------------------------------------------------

def test_expired_confirmation_cannot_be_approved(tmp_path):
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            run, _ = await components["orchestrator"].accept_run(
                user_id=USER, user_text="expire me", idempotency_key=str(uuid.uuid4())
            )
            invocation = await repo.create_invocation(
                user_id=USER,
                run_id=run["id"],
                tool_name="guarded",
                tool_version="1",
                execution_target="backend",
                risk_level="high",
                input_schema_version="1",
                input_hash=INPUT_HASH,
                input_payload=INPUT_PAYLOAD,
            )
            issued = await manager.create(
                user_id=USER,
                invocation_id=invocation["id"],
                input_hash=INPUT_HASH,
                display_summary="expire test",
                ttl_seconds=-10,
            )

            with pytest.raises(ConfirmationError) as exc_info:
                await manager.approve(
                    user_id=USER,
                    confirmation_id=issued.confirmation_id,
                    invocation_id=invocation["id"],
                    presented_token=issued.token,
                    presented_input_hash=INPUT_HASH,
                )
            assert exc_info.value.code == "CONFIRMATION_EXPIRED"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_already_approved_cannot_be_reapproved(tmp_path):
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            _, conf_id, inv_id, token, input_hash = await _create_pending_confirmation(components)
            await manager.approve(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=token,
                presented_input_hash=input_hash,
            )
            with pytest.raises(ConfirmationError) as exc_info:
                await manager.approve(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    presented_token=token,
                    presented_input_hash=input_hash,
                )
            assert exc_info.value.code == "CONFIRMATION_REPLAYED"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_already_approved_cannot_be_rejected(tmp_path):
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            _, conf_id, inv_id, token, input_hash = await _create_pending_confirmation(components)
            await manager.approve(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=token,
                presented_input_hash=input_hash,
            )
            with pytest.raises(ConfirmationError) as exc_info:
                await manager.reject(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    presented_token=token,
                    presented_input_hash=input_hash,
                )
            assert exc_info.value.code == "CONFIRMATION_REPLAYED"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_already_rejected_cannot_be_reapproved(tmp_path):
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            _, conf_id, inv_id, token, input_hash = await _create_pending_confirmation(components)
            await manager.reject(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=token,
                presented_input_hash=input_hash,
            )
            with pytest.raises(ConfirmationError) as exc_info:
                await manager.approve(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    presented_token=token,
                    presented_input_hash=input_hash,
                )
            assert exc_info.value.code == "CONFIRMATION_REPLAYED"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_wrong_input_hash_rejected_atomically(tmp_path):
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            _, conf_id, inv_id, token, input_hash = await _create_pending_confirmation(components)

            wrong_hash = hash_tool_input({"text": "wrong-input"})
            assert wrong_hash != input_hash

            with pytest.raises(ConfirmationError) as exc_info:
                await manager.approve(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    presented_token=token,
                    presented_input_hash=wrong_hash,
                )
            assert exc_info.value.code == "CONFIRMATION_HASH_MISMATCH"

            row = await repo.get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "pending"

            result = await manager.approve(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=token,
                presented_input_hash=input_hash,
            )
            assert result["status"] == "approved"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# Invocation binding, cross-user isolation, and API-level checks
# ---------------------------------------------------------------------------

def test_confirmation_a_cannot_approve_or_reject_invocation_b(tmp_path):
    """Submitting conf_A against inv_B must fail closed without consuming conf_A
    or changing inv_B; submitting conf_A against inv_A must still succeed."""
    async def scenario():
        components = await _make_components(
            tmp_path,
            script=[
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "a"})]),
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "b"})]),
            ],
        )
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            _, conf_a, inv_a, token_a, hash_a = await _create_pending_confirmation(components, text="a")
            _, conf_b, inv_b, _token_b, _hash_b = await _create_pending_confirmation(components, text="b")

            # Approve conf_A against inv_B -> must fail.
            with pytest.raises(ConfirmationError) as exc_app:
                await manager.approve(
                    user_id=USER,
                    confirmation_id=conf_a,
                    invocation_id=inv_b,
                    presented_token=token_a,
                    presented_input_hash=hash_a,
                )
            assert exc_app.value.code == "CONFIRMATION_INVOCATION_MISMATCH"

            # Reject conf_A against inv_B -> must fail.
            with pytest.raises(ConfirmationError) as exc_rej:
                await manager.reject(
                    user_id=USER,
                    confirmation_id=conf_a,
                    invocation_id=inv_b,
                    presented_token=token_a,
                    presented_input_hash=hash_a,
                )
            assert exc_rej.value.code == "CONFIRMATION_INVOCATION_MISMATCH"

            # Neither confirmation nor invocation B was altered.
            assert (await repo.get_confirmation(conf_a, user_id=USER))["status"] == "pending"
            assert (await repo.get_confirmation(conf_b, user_id=USER))["status"] == "pending"
            assert (await repo.get_invocation(inv_b, user_id=USER))["status"] == "awaiting_confirmation"

            # Legitimate (conf_A, inv_A) still succeeds.
            approved = await manager.approve(
                user_id=USER,
                confirmation_id=conf_a,
                invocation_id=inv_a,
                presented_token=token_a,
                presented_input_hash=hash_a,
            )
            assert approved["status"] == "approved"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_cross_user_and_cross_invocation_fail_closed(tmp_path):
    async def scenario():
        components = await _make_components(
            tmp_path,
            script=[
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "a"})]),
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "b"})]),
            ],
        )
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            _, conf_a, inv_a, token_a, hash_a = await _create_pending_confirmation(
                components, user_id=USER, text="a"
            )
            _, _conf_b, inv_b, _token_b, _hash_b = await _create_pending_confirmation(
                components, user_id=OTHER_USER, text="b"
            )

            # OTHER_USER cannot approve USER's confirmation on inv_A or inv_B.
            for target_inv in (inv_a, inv_b):
                with pytest.raises(NotFoundAppError):
                    await manager.approve(
                        user_id=OTHER_USER,
                        confirmation_id=conf_a,
                        invocation_id=target_inv,
                        presented_token=token_a,
                        presented_input_hash=hash_a,
                    )
                with pytest.raises(NotFoundAppError):
                    await manager.reject(
                        user_id=OTHER_USER,
                        confirmation_id=conf_a,
                        invocation_id=target_inv,
                        presented_token=token_a,
                        presented_input_hash=hash_a,
                    )

            # Legitimate confirmation remains pending.
            assert (await repo.get_confirmation(conf_a, user_id=USER))["status"] == "pending"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_api_cross_invocation_confirm_and_reject_fail_closed(tmp_path):
    async def setup():
        components = await _make_components(
            tmp_path,
            script=[
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "a"})]),
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "b"})]),
                ProviderResponse(text="done a"),
            ],
        )
        pair_a = await _create_pending_confirmation(components, text="a")
        pair_b = await _create_pending_confirmation(components, text="b")
        return components, pair_a, pair_b

    components, (run_a, conf_a, inv_a, token_a, hash_a), (run_b, conf_b, inv_b, _token_b, _hash_b) = asyncio.run(setup())
    try:
        with _client(components, user_id=USER) as client:
            bad_confirm = client.post(
                f"/api/v1/agent/invocations/{inv_b}/confirm",
                json={"confirmation_id": conf_a, "input_hash": hash_a, "token": token_a},
            )
            assert bad_confirm.status_code == 409, bad_confirm.text
            assert bad_confirm.json()["error"]["code"] == "CONFIRMATION_INVOCATION_MISMATCH"

            bad_reject = client.post(
                f"/api/v1/agent/invocations/{inv_b}/reject",
                json={"confirmation_id": conf_a, "input_hash": hash_a, "token": token_a},
            )
            assert bad_reject.status_code == 409, bad_reject.text
            assert bad_reject.json()["error"]["code"] == "CONFIRMATION_INVOCATION_MISMATCH"

            # run_b and inv_b remain untouched, conf_a still pending.
            assert client.get(f"/api/v1/agent/runs/{run_b}").json()["status"] == "awaiting_confirmation"
            assert asyncio.run(
                components["repository"].get_confirmation(conf_a, user_id=USER)
            )["status"] == "pending"

            # Correct pair succeeds.
            ok = client.post(
                f"/api/v1/agent/invocations/{inv_a}/confirm",
                json={"confirmation_id": conf_a, "input_hash": hash_a, "token": token_a},
            )
            assert ok.status_code == 200, ok.text
            assert client.get(f"/api/v1/agent/runs/{run_a}").json()["status"] == "completed"
            assert client.get(f"/api/v1/agent/runs/{run_b}").json()["status"] == "awaiting_confirmation"
    finally:
        asyncio.run(components["engine"].dispose())


def test_api_does_not_consume_confirmation_if_invocation_not_awaiting(tmp_path):
    async def setup():
        components = await _make_components(tmp_path)
        pair = await _create_pending_confirmation(components)
        run_id, conf_id, inv_id, token, input_hash = pair
        # Move invocation out of awaiting_confirmation while leaving confirmation pending.
        moved = await components["repository"].cas_invocation_status(
            inv_id, expected={"awaiting_confirmation"}, new_status="cancelled"
        )
        assert moved
        return components, pair

    components, (_run_id, conf_id, inv_id, token, input_hash) = asyncio.run(setup())
    try:
        with _client(components, user_id=USER) as client:
            resp = client.post(
                f"/api/v1/agent/invocations/{inv_id}/confirm",
                json={"confirmation_id": conf_id, "input_hash": input_hash, "token": token},
            )
            assert resp.status_code == 409, resp.text
            assert resp.json()["error"]["code"] == "INVOCATION_NOT_AWAITING_CONFIRMATION"
            row = asyncio.run(components["repository"].get_confirmation(conf_id, user_id=USER))
            assert row["status"] == "pending"
    finally:
        asyncio.run(components["engine"].dispose())


def test_malformed_ids_fail_closed(tmp_path):
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            _, conf_id, inv_id, token, input_hash = await _create_pending_confirmation(components)

            with pytest.raises(NotFoundAppError):
                await manager.approve(
                    user_id=USER,
                    confirmation_id="not-a-uuid",
                    invocation_id=inv_id,
                    presented_token=token,
                    presented_input_hash=input_hash,
                )
            with pytest.raises(ConfirmationError) as exc:
                await manager.approve(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id="not-a-uuid",
                    presented_token=token,
                    presented_input_hash=input_hash,
                )
            assert exc.value.code == "CONFIRMATION_INVOCATION_MISMATCH"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_recover_resolves_rejected_confirmation_stuck_invocation(tmp_path):
    """If the process crashed after confirmations.reject() committed but before
    orchestrator.reject_invocation() ran, recover() finishes denying/rejecting."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            orch = components["orchestrator"]
            run_id, conf_id, inv_id, token, input_hash = await _create_pending_confirmation(components)

            await manager.reject(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=token,
                presented_input_hash=input_hash,
            )
            # Invocation/run still awaiting_confirmation (simulated crash).
            assert (await repo.get_invocation(inv_id, user_id=USER))["status"] == "awaiting_confirmation"
            assert (await repo.get_run(run_id, user_id=USER))["status"] == "awaiting_confirmation"

            recovered = await orch.recover(run_id, user_id=USER, granted_permissions=PERMS)
            assert recovered["status"] == "rejected"
            assert (await repo.get_invocation(inv_id, user_id=USER))["status"] == "denied"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_raw_token_never_stored_in_db_or_events(tmp_path):
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            repo = components["repository"]
            run_id, conf_id, _inv_id, token, _input_hash = await _create_pending_confirmation(components)
            row = await repo.get_confirmation(conf_id, user_id=USER)
            assert row["confirmation_token_hash"] == _sha256(token)
            assert token not in str(row)
            events = await repo.list_events(user_id=USER, run_id=run_id)
            assert token not in str(events)
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# Approval -> execution boundary & crash recovery
# ---------------------------------------------------------------------------

def test_millisecond_expiry_after_atomic_approve_still_resumes(tmp_path):
    """If approve() atomically committed before expires_at, a wall-clock tick
    past expires_at before resume_after_confirmation() must not strand the run,
    while direct strict verification without approved_at still rejects expiry."""
    async def scenario():
        from datetime import datetime, timedelta, timezone
        from sqlalchemy import update
        from app.db.models.agent import PendingConfirmation

        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            orch = components["orchestrator"]
            run_id, conf_id, inv_id, token, input_hash = await _create_pending_confirmation(components)

            approved = await manager.approve(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=token,
                presented_input_hash=input_hash,
            )
            responded_at = approved["responded_at"]
            if isinstance(responded_at, str):
                responded_at = datetime.fromisoformat(responded_at)
            if responded_at.tzinfo is None:
                responded_at = responded_at.replace(tzinfo=timezone.utc)

            # Set expires_at just after responded_at, then wait past expires_at.
            async with components["repository"]._factory() as session:
                await session.execute(
                    update(PendingConfirmation)
                    .where(PendingConfirmation.id == uuid.UUID(conf_id))
                    .values(expires_at=responded_at + timedelta(milliseconds=1))
                )
                await session.commit()
            await asyncio.sleep(0.02)

            # Strict check without approved_at still enforces wall-clock expiry.
            with pytest.raises(ConfirmationError) as exc:
                await manager.verify_approved_for_execution(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    input_hash=input_hash,
                )
            assert exc.value.code == "CONFIRMATION_EXPIRED"

            # Mismatched/spoofed approved_at is also rejected.
            with pytest.raises(ConfirmationError) as exc2:
                await manager.verify_approved_for_execution(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    input_hash=input_hash,
                    approved_at=responded_at - timedelta(milliseconds=10),
                )
            assert exc2.value.code == "CONFIRMATION_EXPIRED"

            # Immediate continuation using the exact atomic responded_at succeeds.
            finished = await orch.resume_after_confirmation(
                user_id=USER,
                invocation_id=inv_id,
                granted_permissions=PERMS,
                decision_verified_at=responded_at,
            )
            assert finished["status"] == "completed"
            assert (await components["repository"].get_run(run_id, user_id=USER))["status"] == "completed"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_recover_resumes_unexpired_approved_confirmation_once(tmp_path):
    """If the process crashed after approve() committed but before dispatch,
    recover() resumes the invocation once and completes the run."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            orch = components["orchestrator"]
            run_id, conf_id, inv_id, token, input_hash = await _create_pending_confirmation(components)

            await manager.approve(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=token,
                presented_input_hash=input_hash,
            )
            recovered = await orch.recover(run_id, user_id=USER, granted_permissions=PERMS)
            assert recovered["status"] == "completed"
            inv = await components["repository"].get_invocation(inv_id, user_id=USER)
            assert inv["status"] == "succeeded"

            # Second recover is idempotent and does not re-execute.
            again = await orch.recover(run_id, user_id=USER, granted_permissions=PERMS)
            assert again["status"] == "completed"
            attempts = await components["repository"].list_attempts(user_id=USER, invocation_id=inv_id)
            assert len(attempts) == 1
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_recover_expires_stale_approved_confirmation_cleanly(tmp_path):
    """If an approved confirmation expired before dispatch ever started,
    recover() transitions confirmation/invocation/run out of awaiting_confirmation."""
    async def scenario():
        from datetime import datetime, timedelta, timezone
        from sqlalchemy import update
        from app.db.models.agent import PendingConfirmation

        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            orch = components["orchestrator"]
            run_id, conf_id, inv_id, token, input_hash = await _create_pending_confirmation(components)

            await manager.approve(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=token,
                presented_input_hash=input_hash,
            )
            async with repo._factory() as session:
                await session.execute(
                    update(PendingConfirmation)
                    .where(PendingConfirmation.id == uuid.UUID(conf_id))
                    .values(expires_at=datetime.now(timezone.utc) - timedelta(seconds=5))
                )
                await session.commit()

            recovered = await orch.recover(run_id, user_id=USER, granted_permissions=PERMS)
            assert recovered["status"] == "failed"
            assert recovered["error_code"] == "CONFIRMATION_EXPIRED"
            assert (await repo.get_confirmation(conf_id, user_id=USER))["status"] == "expired"
            inv = await repo.get_invocation(inv_id, user_id=USER)
            assert inv["status"] == "failed"
            assert inv["error_code"] == "CONFIRMATION_EXPIRED"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())


def test_recover_fails_dispatched_invocation_without_reexecuting(tmp_path):
    """If run is awaiting_confirmation but invocation is already dispatched,
    recover() fails closed with EXECUTION_INTERRUPTED and never re-executes."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            repo = components["repository"]
            orch = components["orchestrator"]
            run_id, _conf_id, inv_id, _token, _input_hash = await _create_pending_confirmation(components)

            await repo.cas_invocation_status(
                inv_id, expected={"awaiting_confirmation"}, new_status="dispatched"
            )
            await repo.create_attempt(
                user_id=USER,
                invocation_id=inv_id,
                attempt_no=1,
                executor_id="backend:guarded@1",
                outcome="started",
            )
            recovered = await orch.recover(run_id, user_id=USER, granted_permissions=PERMS)
            assert recovered["status"] == "failed"
            assert recovered["error_code"] == "EXECUTION_INTERRUPTED"
            assert (await repo.get_invocation(inv_id, user_id=USER))["status"] == "failed"
            attempts = await repo.list_attempts(user_id=USER, invocation_id=inv_id)
            assert len(attempts) == 1 and attempts[0]["outcome"] == "failed"
        finally:
            await components["engine"].dispose()

    asyncio.run(scenario())
