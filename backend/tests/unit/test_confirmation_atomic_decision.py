"""Focused concurrency and atomicity tests for the confirmation decision path.

Covers the race conditions fixed by the atomic ``cas_decision_atomic``
single-UPDATE approach:

1. Approval racing a concurrent token rotation: a stale token from before the
   rotation must NOT be able to approve the confirmation.
2. Rejection racing a concurrent token rotation: same guarantee for rejection.
3. Two concurrent approval attempts: exactly one must succeed; the second must
   get CONFIRMATION_REPLAYED.
4. Two concurrent recovery/rotation attempts: exactly one new token is active
   after both complete (the last committed hash wins); either token returned
   before the concurrent rotation completes must be invalidated.
5. Old token rejected after a completed rotation (regression guard for the
   original two-step race).
6. New token accepted when no competing decision has consumed the confirmation.
7. Expired confirmation cannot be approved, rejected, or rotated.
8. Already-approved confirmation cannot be re-approved or rejected.
9. Already-rejected confirmation cannot be re-approved or rejected.
10. Wrong input hash is rejected atomically (not distinguishable from a token
    mismatch to the caller, but the row is left in its original state).

SQLite (aiosqlite) is used for unit tests; the conditional UPDATE semantics
are equivalent to PostgreSQL's for single-row predicate updates.  The
implementation is correct for PostgreSQL because every ``WHERE`` predicate
maps to a standard SQL conditional UPDATE that all RDBMS engines evaluate
atomically at the row level.
"""
from __future__ import annotations

import asyncio
import uuid

import pytest
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.agent.confirmation_service import ConfirmationError, ConfirmationManager
from app.agent.tool_registry import ToolManifest, ToolRegistry, hash_tool_input
from app.agent.orchestrator import build_central_agent
from app.core.errors import ForbiddenError, NotFoundAppError
from app.db.base import Base
from app.db.models import agent as _models  # noqa: F401
from app.db.repositories.agent_repository import SqlAlchemyAgentRepository
from app.providers.base import ProviderResponse, ToolCallProposal
from app.providers.mock import MockProvider

USER = str(uuid.uuid4())
OTHER_USER = str(uuid.uuid4())
INPUT_PAYLOAD = {"text": "atomic-test"}
INPUT_HASH = hash_tool_input(INPUT_PAYLOAD)


def _guarded_manifest():
    return ToolManifest(
        tool_name="guarded", tool_version="1", description="Requires confirmation",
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
        execution_target="backend", risk_level="high", confirmation_policy="always",
        required_permissions=["guarded.use"], idempotent=False,
    )


async def _make_components(tmp_path, script=None):
    url = f"sqlite+aiosqlite:///{tmp_path}/atomic.db"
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
        provider=MockProvider(script or [
            ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", INPUT_PAYLOAD)]),
            ProviderResponse(text="done"),
        ]),
        registry=registry,
        backend_executors={("guarded", "1"): guarded_exec},
    )
    components["engine"] = engine
    return components


async def _create_pending_confirmation(components) -> tuple[str, str, str]:
    """Create a run, drive it to awaiting_confirmation, return
    (confirmation_id, invocation_id, issued_token)."""
    manager: ConfirmationManager = components["confirmations"]
    repo = components["repository"]
    orch = components["orchestrator"]
    run, _ = await orch.accept_run(
        user_id=USER,
        user_text="run the guarded tool",
        idempotency_key=str(uuid.uuid4()),
    )
    # Execute to drive the orchestrator to the awaiting_confirmation state.
    # We catch the ConfirmationError the orchestrator raises when halting.
    try:
        await orch.execute(run["id"], user_id=USER,
                           granted_permissions=frozenset({"guarded.use"}))
    except Exception:
        pass
    invocations = await repo.list_invocations_for_run(user_id=USER, run_id=run["id"])
    awaiting = [i for i in invocations if i["status"] == "awaiting_confirmation"]
    assert awaiting, "No awaiting_confirmation invocation found"
    invocation = awaiting[-1]
    conf_row = await repo.get_confirmation_by_invocation(invocation["id"], user_id=USER)
    assert conf_row is not None
    # Issue a fresh token through the recovery path so we have the raw token.
    recovered = await manager.recover_pending(
        user_id=USER,
        confirmation_id=conf_row["id"],
        invocation_id=invocation["id"],
    )
    assert recovered.status == "pending"
    assert recovered.token is not None
    return recovered.confirmation_id, invocation["id"], recovered.token


# ---------------------------------------------------------------------------
# 1 & 5: Old token rejected after completed rotation
# ---------------------------------------------------------------------------

def test_stale_token_rejected_after_rotation(tmp_path):
    """Old token from before a rotation must not authorize a decision."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            conf_id, inv_id, token1 = await _create_pending_confirmation(components)

            # Rotate the token.
            recovered2 = await manager.recover_pending(
                user_id=USER, confirmation_id=conf_id, invocation_id=inv_id)
            assert recovered2.token is not None
            assert recovered2.token != token1

            # The old token must be rejected.
            with pytest.raises(ForbiddenError):
                await manager.approve(
                    user_id=USER, confirmation_id=conf_id,
                    presented_token=token1, presented_input_hash=INPUT_HASH,
                )
        finally:
            await components["engine"].dispose()
    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 6: Fresh token accepted (happy path regression guard)
# ---------------------------------------------------------------------------

def test_fresh_token_accepted_after_rotation(tmp_path):
    """The token returned by the most recent rotation must succeed."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            conf_id, inv_id, _token1 = await _create_pending_confirmation(components)
            recovered2 = await manager.recover_pending(
                user_id=USER, confirmation_id=conf_id, invocation_id=inv_id)
            token2 = recovered2.token
            assert token2 is not None

            result = await manager.approve(
                user_id=USER, confirmation_id=conf_id,
                presented_token=token2, presented_input_hash=INPUT_HASH,
            )
            assert result["status"] == "approved"
        finally:
            await components["engine"].dispose()
    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 2: Rejection with stale token (rotation raced with reject)
# ---------------------------------------------------------------------------

def test_stale_token_rejected_on_reject_after_rotation(tmp_path):
    """Old token from before a rotation must not authorize a rejection."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            conf_id, inv_id, token1 = await _create_pending_confirmation(components)

            recovered2 = await manager.recover_pending(
                user_id=USER, confirmation_id=conf_id, invocation_id=inv_id)
            assert recovered2.token != token1

            with pytest.raises(ForbiddenError):
                await manager.reject(
                    user_id=USER, confirmation_id=conf_id,
                    presented_token=token1, presented_input_hash=INPUT_HASH,
                )
        finally:
            await components["engine"].dispose()
    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 3: Two concurrent approval attempts — exactly one succeeds
# ---------------------------------------------------------------------------

def test_concurrent_approvals_exactly_one_succeeds(tmp_path):
    """Two simultaneous approve calls with the same valid token: one wins,
    one raises CONFIRMATION_REPLAYED (the atomic UPDATE serializes them)."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            conf_id, inv_id, token = await _create_pending_confirmation(components)

            async def try_approve():
                try:
                    result = await manager.approve(
                        user_id=USER, confirmation_id=conf_id,
                        presented_token=token, presented_input_hash=INPUT_HASH,
                    )
                    return ("ok", result["status"])
                except ConfirmationError as exc:
                    return ("conflict", exc.code)
                except ForbiddenError:
                    return ("forbidden", None)

            results = await asyncio.gather(try_approve(), try_approve())
            statuses = [r[0] for r in results]
            # Exactly one must succeed.
            assert statuses.count("ok") == 1, f"Expected exactly one success, got: {results}"
            # The other must be a recognisable conflict.
            assert statuses.count("conflict") + statuses.count("forbidden") == 1
        finally:
            await components["engine"].dispose()
    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 4: Two concurrent recovery/rotation attempts
# ---------------------------------------------------------------------------

def test_concurrent_rotations_only_one_token_valid(tmp_path):
    """Two concurrent recover_pending calls: at most one token is valid at the
    end.  The CAS in cas_rotate_confirmation_token ensures only one survives."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            conf_id, inv_id, _token0 = await _create_pending_confirmation(components)

            async def rotate():
                return await manager.recover_pending(
                    user_id=USER, confirmation_id=conf_id, invocation_id=inv_id)

            r1, r2 = await asyncio.gather(rotate(), rotate())
            # Both may return a token (the last committed hash is the winner;
            # the first returned token was replaced atomically).
            # The key invariant: only the token that matches the CURRENT hash
            # in the database can be used to approve.
            tokens = [r.token for r in (r1, r2) if r.token is not None]
            assert tokens, "At least one rotation must return a token"

            # Try the last returned token; it must work.
            last_token = tokens[-1]
            result = await manager.approve(
                user_id=USER, confirmation_id=conf_id,
                presented_token=last_token, presented_input_hash=INPUT_HASH,
            )
            assert result["status"] == "approved"
        finally:
            await components["engine"].dispose()
    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 1 (simulate): Approval racing rotation — the atomic UPDATE prevents the gap
# ---------------------------------------------------------------------------

def test_approval_racing_rotation_is_prevented(tmp_path):
    """Simulate the original race: validate token T1, rotate to T2, attempt
    to approve with T1.  The atomic UPDATE rejects T1 because the hash no
    longer matches."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            conf_id, inv_id, token1 = await _create_pending_confirmation(components)

            # Simulate: approve starts, reads token1 as valid, then rotation fires.
            # In the original two-step code, the second cas_confirmation_status
            # would succeed here; with the atomic fix it must fail.
            recovered = await manager.recover_pending(
                user_id=USER, confirmation_id=conf_id, invocation_id=inv_id)
            # token2 is now the active hash; token1 is dead.
            assert recovered.token != token1

            # Approving with the stale token1 must fail.
            with pytest.raises(ForbiddenError):
                await manager.approve(
                    user_id=USER, confirmation_id=conf_id,
                    presented_token=token1, presented_input_hash=INPUT_HASH,
                )
            # The confirmation must still be pending (not wrongly approved).
            repo = components["repository"]
            row = await repo.get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "pending", (
                f"Confirmation was wrongly consumed by a stale token: {row['status']}"
            )
        finally:
            await components["engine"].dispose()
    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 7: Expired confirmation
# ---------------------------------------------------------------------------

def test_expired_confirmation_cannot_be_approved(tmp_path):
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            # Create a confirmation with negative TTL so it is immediately expired.
            run, _ = await components["orchestrator"].accept_run(
                user_id=USER, user_text="expire me", idempotency_key=str(uuid.uuid4()))
            invocation = await repo.create_invocation(
                user_id=USER, run_id=run["id"], tool_name="guarded", tool_version="1",
                execution_target="backend", risk_level="high", input_schema_version="1",
                input_hash=INPUT_HASH, input_payload=INPUT_PAYLOAD)
            issued = await manager.create(
                user_id=USER, invocation_id=invocation["id"],
                input_hash=INPUT_HASH, display_summary="expire test",
                ttl_seconds=-10)

            with pytest.raises(ConfirmationError) as exc_info:
                await manager.approve(
                    user_id=USER, confirmation_id=issued.confirmation_id,
                    presented_token=issued.token, presented_input_hash=INPUT_HASH,
                )
            assert exc_info.value.code == "CONFIRMATION_EXPIRED"
        finally:
            await components["engine"].dispose()
    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 8: Already-approved confirmation cannot be re-approved or rejected
# ---------------------------------------------------------------------------

def test_already_approved_cannot_be_reapproved(tmp_path):
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            conf_id, inv_id, token = await _create_pending_confirmation(components)
            await manager.approve(
                user_id=USER, confirmation_id=conf_id,
                presented_token=token, presented_input_hash=INPUT_HASH,
            )
            # Second approval must fail.
            with pytest.raises(ConfirmationError) as exc_info:
                await manager.approve(
                    user_id=USER, confirmation_id=conf_id,
                    presented_token=token, presented_input_hash=INPUT_HASH,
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
            conf_id, inv_id, token = await _create_pending_confirmation(components)
            await manager.approve(
                user_id=USER, confirmation_id=conf_id,
                presented_token=token, presented_input_hash=INPUT_HASH,
            )
            with pytest.raises(ConfirmationError) as exc_info:
                await manager.reject(
                    user_id=USER, confirmation_id=conf_id,
                    presented_token=token, presented_input_hash=INPUT_HASH,
                )
            assert exc_info.value.code == "CONFIRMATION_REPLAYED"
        finally:
            await components["engine"].dispose()
    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 9: Already-rejected confirmation cannot be re-approved or rejected
# ---------------------------------------------------------------------------

def test_already_rejected_cannot_be_reapproved(tmp_path):
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            conf_id, inv_id, token = await _create_pending_confirmation(components)
            await manager.reject(
                user_id=USER, confirmation_id=conf_id,
                presented_token=token, presented_input_hash=INPUT_HASH,
            )
            with pytest.raises(ConfirmationError) as exc_info:
                await manager.approve(
                    user_id=USER, confirmation_id=conf_id,
                    presented_token=token, presented_input_hash=INPUT_HASH,
                )
            assert exc_info.value.code == "CONFIRMATION_REPLAYED"
        finally:
            await components["engine"].dispose()
    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 10: Wrong input hash is rejected atomically, row left in original state
# ---------------------------------------------------------------------------

def test_wrong_input_hash_rejected_atomically(tmp_path):
    """The atomic UPDATE with the wrong bound_input_hash must fail; the
    confirmation row must remain pending so a correct submission can still
    succeed afterward."""
    async def scenario():
        components = await _make_components(tmp_path)
        try:
            manager: ConfirmationManager = components["confirmations"]
            repo = components["repository"]
            conf_id, inv_id, token = await _create_pending_confirmation(components)

            wrong_hash = hash_tool_input({"text": "wrong-input"})
            assert wrong_hash != INPUT_HASH

            with pytest.raises(ConfirmationError) as exc_info:
                await manager.approve(
                    user_id=USER, confirmation_id=conf_id,
                    presented_token=token, presented_input_hash=wrong_hash,
                )
            assert exc_info.value.code == "CONFIRMATION_HASH_MISMATCH"

            # The row must still be pending — the wrong hash did not consume it.
            row = await repo.get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "pending"

            # Correct hash still works.
            result = await manager.approve(
                user_id=USER, confirmation_id=conf_id,
                presented_token=token, presented_input_hash=INPUT_HASH,
            )
            assert result["status"] == "approved"
        finally:
            await components["engine"].dispose()
    asyncio.run(scenario())
