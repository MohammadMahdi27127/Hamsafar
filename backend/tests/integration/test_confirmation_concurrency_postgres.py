"""Real PostgreSQL concurrency & invocation-binding tests for confirmations.

Skipped unless ``HAMSAFAR_TEST_POSTGRES_URL`` points at a disposable
PostgreSQL server (e.g. ``postgresql://postgres@127.0.0.1:5432/postgres``).
Each test creates a unique database, runs Alembic migrations to head, executes
genuinely overlapping transactions across separate connections, and drops the
database afterwards.

For race tests, row-level lock contention is verified deterministically via
``pg_stat_activity`` (``wait_event_type = 'Lock'``) before the lock holder
commits — never inferred from ``asyncio.gather`` result ordering.
"""
from __future__ import annotations

import asyncio
import hashlib
import os
import secrets
import uuid

import httpx
import pytest
from alembic import command
from alembic.config import Config
from sqlalchemy import create_engine, text, update
from sqlalchemy.engine import make_url
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

from app.agent.confirmation_service import ConfirmationError, ConfirmationManager
from app.agent.orchestrator import build_central_agent
from app.agent.tool_registry import ToolManifest, ToolRegistry, hash_tool_input
from app.core.config import Settings
from app.core.errors import ForbiddenError
from app.core.security import require_authenticated_identity
from app.db.models.agent import PendingConfirmation, _now
from app.db.repositories.agent_repository import SqlAlchemyAgentRepository
from app.main import create_app
from app.providers.base import ProviderResponse, ToolCallProposal
from app.providers.mock import MockProvider

USER = str(uuid.uuid4())
OTHER_USER = str(uuid.uuid4())
PERMS = frozenset({"guarded.use"})


def _sha256(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def _guarded_manifest() -> ToolManifest:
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


@pytest.fixture
def pg_urls(monkeypatch):
    raw = os.environ.get("HAMSAFAR_TEST_POSTGRES_URL")
    if not raw:
        pytest.skip("set HAMSAFAR_TEST_POSTGRES_URL to a throwaway PostgreSQL server")
    base = make_url(raw)
    sync_base = base.set(drivername="postgresql+psycopg2")
    db_name = "hamsafar_conf_" + os.urandom(5).hex()
    admin = create_engine(sync_base, isolation_level="AUTOCOMMIT")
    with admin.connect() as conn:
        conn.execute(text(f'CREATE DATABASE "{db_name}"'))
    sync_url = sync_base.set(database=db_name)
    async_url = sync_base.set(drivername="postgresql+asyncpg", database=db_name)
    monkeypatch.setenv(
        "ALEMBIC_DATABASE_URL", async_url.render_as_string(hide_password=False)
    )
    cfg = Config("alembic.ini")
    cfg.set_main_option("script_location", "migrations")
    try:
        command.upgrade(cfg, "head")
        yield sync_url, async_url
    finally:
        with admin.connect() as conn:
            conn.execute(text(f'DROP DATABASE IF EXISTS "{db_name}" WITH (FORCE)'))
        admin.dispose()


async def _build(async_url, script=None):
    engine = create_async_engine(async_url, pool_size=12, max_overflow=12)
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
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "pg-secret"})]),
                ProviderResponse(text="done"),
            ]
        ),
        registry=registry,
        backend_executors={("guarded", "1"): guarded_exec},
    )
    components.update({"engine": engine, "factory": factory})
    return components


async def _create_pending(
    c, *, user_id: str = USER, text: str = "pg-secret"
) -> tuple[str, str, str, str, str]:
    repo = c["repository"]
    orch = c["orchestrator"]
    manager: ConfirmationManager = c["confirmations"]
    run, _ = await orch.accept_run(
        user_id=user_id,
        user_text=f"guard {text}",
        idempotency_key=str(uuid.uuid4()),
    )
    await orch.execute(run["id"], user_id=user_id, granted_permissions=PERMS)
    invs = await repo.list_invocations_for_run(user_id=user_id, run_id=run["id"])
    inv = [i for i in invs if i["status"] == "awaiting_confirmation"][-1]
    conf = await repo.get_confirmation_by_invocation(inv["id"], user_id=user_id)
    assert conf is not None
    recovered = await manager.recover_pending(
        user_id=user_id, confirmation_id=conf["id"], invocation_id=inv["id"]
    )
    assert recovered.status == "pending" and recovered.token is not None
    return run["id"], recovered.confirmation_id, inv["id"], recovered.token, inv["input_hash"]


async def _wait_for_lock_waiter(engine, *, table_substring: str = "pending_confirmations", timeout: float = 5.0):
    """Wait until PostgreSQL reports a backend genuinely blocked on a row lock."""
    loop = asyncio.get_running_loop()
    deadline = loop.time() + timeout
    query = text(
        "SELECT count(*) FROM pg_stat_activity "
        "WHERE datname = current_database() "
        "AND wait_event_type = 'Lock' "
        "AND query ILIKE :pat "
        "AND pid <> pg_backend_pid()"
    )
    while loop.time() < deadline:
        async with engine.connect() as conn:
            count = int((await conn.execute(query, {"pat": f"%{table_substring}%"})).scalar_one())
            if count >= 1:
                return
        await asyncio.sleep(0.02)
    raise TimeoutError(f"No backend observed waiting on lock for {table_substring!r} within {timeout}s")


# ---------------------------------------------------------------------------
# 1. Approval vs. token rotation (both serialization orders)
# ---------------------------------------------------------------------------

def test_postgres_rotation_wins_over_concurrent_approval(pg_urls):
    """Lock holder rotates H1 -> H2; concurrent approve(T1) blocks on the PG
    row lock, then re-evaluates its WHERE clause and fails with ForbiddenError."""
    _, async_url = pg_urls

    async def scenario():
        c = await _build(async_url)
        try:
            _, conf_id, inv_id, token1, input_hash = await _create_pending(c)
            token2 = secrets.token_urlsafe(32)
            hash2 = _sha256(token2)

            async with c["factory"]() as lock_session:
                res = await lock_session.execute(
                    update(PendingConfirmation)
                    .where(
                        PendingConfirmation.id == uuid.UUID(conf_id),
                        PendingConfirmation.status == "pending",
                        PendingConfirmation.expires_at > _now(),
                    )
                    .values(confirmation_token_hash=hash2)
                )
                assert res.rowcount == 1

                # Launch concurrent approval holding stale token1.
                approve_task = asyncio.create_task(
                    c["confirmations"].approve(
                        user_id=USER,
                        confirmation_id=conf_id,
                        invocation_id=inv_id,
                        presented_token=token1,
                        presented_input_hash=input_hash,
                    )
                )
                await _wait_for_lock_waiter(c["engine"])
                await lock_session.commit()

            with pytest.raises(ForbiddenError):
                await approve_task

            row = await c["repository"].get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "pending"
            assert row["confirmation_token_hash"] == hash2

            # Fresh token2 still authorizes approval.
            approved = await c["confirmations"].approve(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=token2,
                presented_input_hash=input_hash,
            )
            assert approved["status"] == "approved"
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


def test_postgres_approval_wins_over_concurrent_rotation(pg_urls):
    """Lock holder approves (pending -> approved); concurrent recover_pending()
    blocks on the PG row lock, then sees status != pending and returns token=None."""
    _, async_url = pg_urls

    async def scenario():
        c = await _build(async_url)
        try:
            _, conf_id, inv_id, token1, input_hash = await _create_pending(c)
            hash1 = _sha256(token1)

            async with c["factory"]() as lock_session:
                res = await lock_session.execute(
                    update(PendingConfirmation)
                    .where(
                        PendingConfirmation.id == uuid.UUID(conf_id),
                        PendingConfirmation.user_id == uuid.UUID(USER),
                        PendingConfirmation.invocation_id == uuid.UUID(inv_id),
                        PendingConfirmation.status == "pending",
                        PendingConfirmation.confirmation_token_hash == hash1,
                        PendingConfirmation.bound_input_hash == input_hash,
                        PendingConfirmation.expires_at > _now(),
                    )
                    .values(status="approved", responded_at=_now())
                )
                assert res.rowcount == 1

                rotate_task = asyncio.create_task(
                    c["confirmations"].recover_pending(
                        user_id=USER, confirmation_id=conf_id, invocation_id=inv_id
                    )
                )
                await _wait_for_lock_waiter(c["engine"])
                await lock_session.commit()

            recovered = await rotate_task
            assert recovered.status == "approved"
            assert recovered.token is None

            row = await c["repository"].get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "approved"
            assert row["confirmation_token_hash"] == hash1
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 2. Rejection vs. token rotation (both serialization orders)
# ---------------------------------------------------------------------------

def test_postgres_rotation_wins_over_concurrent_rejection(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        c = await _build(async_url)
        try:
            _, conf_id, inv_id, token1, input_hash = await _create_pending(c)
            token2 = secrets.token_urlsafe(32)
            hash2 = _sha256(token2)

            async with c["factory"]() as lock_session:
                res = await lock_session.execute(
                    update(PendingConfirmation)
                    .where(
                        PendingConfirmation.id == uuid.UUID(conf_id),
                        PendingConfirmation.status == "pending",
                        PendingConfirmation.expires_at > _now(),
                    )
                    .values(confirmation_token_hash=hash2)
                )
                assert res.rowcount == 1

                reject_task = asyncio.create_task(
                    c["confirmations"].reject(
                        user_id=USER,
                        confirmation_id=conf_id,
                        invocation_id=inv_id,
                        presented_token=token1,
                        presented_input_hash=input_hash,
                    )
                )
                await _wait_for_lock_waiter(c["engine"])
                await lock_session.commit()

            with pytest.raises(ForbiddenError):
                await reject_task

            row = await c["repository"].get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "pending"
            assert row["confirmation_token_hash"] == hash2

            # Stale token1 cannot approve either; fresh token2 can reject.
            with pytest.raises(ForbiddenError):
                await c["confirmations"].approve(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    presented_token=token1,
                    presented_input_hash=input_hash,
                )
            rejected = await c["confirmations"].reject(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=token2,
                presented_input_hash=input_hash,
            )
            assert rejected["status"] == "rejected"
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


def test_postgres_rejection_wins_over_concurrent_rotation(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        c = await _build(async_url)
        try:
            _, conf_id, inv_id, token1, input_hash = await _create_pending(c)
            hash1 = _sha256(token1)

            async with c["factory"]() as lock_session:
                res = await lock_session.execute(
                    update(PendingConfirmation)
                    .where(
                        PendingConfirmation.id == uuid.UUID(conf_id),
                        PendingConfirmation.user_id == uuid.UUID(USER),
                        PendingConfirmation.invocation_id == uuid.UUID(inv_id),
                        PendingConfirmation.status == "pending",
                        PendingConfirmation.confirmation_token_hash == hash1,
                        PendingConfirmation.bound_input_hash == input_hash,
                        PendingConfirmation.expires_at > _now(),
                    )
                    .values(status="rejected", responded_at=_now())
                )
                assert res.rowcount == 1

                rotate_task = asyncio.create_task(
                    c["confirmations"].recover_pending(
                        user_id=USER, confirmation_id=conf_id, invocation_id=inv_id
                    )
                )
                await _wait_for_lock_waiter(c["engine"])
                await lock_session.commit()

            recovered = await rotate_task
            assert recovered.status == "rejected"
            assert recovered.token is None

            row = await c["repository"].get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "rejected"
            assert row["confirmation_token_hash"] == hash1
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 3. Two (and six) concurrent approvals
# ---------------------------------------------------------------------------

def test_postgres_concurrent_approvals_consume_exactly_once(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        c = await _build(
            async_url,
            script=[
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "pg-secret-1"})]),
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "pg-secret-2"})]),
            ],
        )
        try:
            # First: deterministic row-lock test (2 overlapping approvals).
            _, conf_id, inv_id, token1, input_hash = await _create_pending(c)
            hash1 = _sha256(token1)

            async with c["factory"]() as lock_session:
                res = await lock_session.execute(
                    update(PendingConfirmation)
                    .where(
                        PendingConfirmation.id == uuid.UUID(conf_id),
                        PendingConfirmation.user_id == uuid.UUID(USER),
                        PendingConfirmation.invocation_id == uuid.UUID(inv_id),
                        PendingConfirmation.status == "pending",
                        PendingConfirmation.confirmation_token_hash == hash1,
                        PendingConfirmation.bound_input_hash == input_hash,
                        PendingConfirmation.expires_at > _now(),
                    )
                    .values(status="approved", responded_at=_now())
                )
                assert res.rowcount == 1

                second_approve = asyncio.create_task(
                    c["confirmations"].approve(
                        user_id=USER,
                        confirmation_id=conf_id,
                        invocation_id=inv_id,
                        presented_token=token1,
                        presented_input_hash=input_hash,
                    )
                )
                await _wait_for_lock_waiter(c["engine"])
                await lock_session.commit()

            with pytest.raises(ConfirmationError) as exc:
                await second_approve
            assert exc.value.code == "CONFIRMATION_REPLAYED"

            row = await c["repository"].get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "approved"
            assert row["responded_at"] is not None

            # Second: un-staged 6-way overlapping gather.
            _, conf2, inv2, tok2, hash2 = await _create_pending(c)

            async def attempt():
                try:
                    out = await c["confirmations"].approve(
                        user_id=USER,
                        confirmation_id=conf2,
                        invocation_id=inv2,
                        presented_token=tok2,
                        presented_input_hash=hash2,
                    )
                    return ("ok", out["status"])
                except ConfirmationError as err:
                    return ("conflict", err.code)

            results = await asyncio.wait_for(
                asyncio.gather(*[attempt() for _ in range(6)]), timeout=20
            )
            assert sum(1 for k, _ in results if k == "ok") == 1
            replayed = [code for k, code in results if k == "conflict"]
            assert replayed == ["CONFIRMATION_REPLAYED"] * 5
            assert (await c["repository"].get_confirmation(conf2, user_id=USER))["status"] == "approved"
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 4. Concurrent token rotations — assert winner from DB state only
# ---------------------------------------------------------------------------

def test_postgres_concurrent_rotations_single_active_token_hash(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        c = await _build(
            async_url,
            script=[
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "pg-rot-1"})]),
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "pg-rot-2"})]),
            ],
        )
        try:
            # Deterministic 2-way rotation lock wait.
            _, conf_id, inv_id, _tok0, input_hash = await _create_pending(c)
            token_holder = secrets.token_urlsafe(32)
            hash_holder = _sha256(token_holder)

            async with c["factory"]() as lock_session:
                res = await lock_session.execute(
                    update(PendingConfirmation)
                    .where(
                        PendingConfirmation.id == uuid.UUID(conf_id),
                        PendingConfirmation.status == "pending",
                        PendingConfirmation.expires_at > _now(),
                    )
                    .values(confirmation_token_hash=hash_holder)
                )
                assert res.rowcount == 1

                waiter_task = asyncio.create_task(
                    c["confirmations"].recover_pending(
                        user_id=USER, confirmation_id=conf_id, invocation_id=inv_id
                    )
                )
                await _wait_for_lock_waiter(c["engine"])
                await lock_session.commit()

            waiter = await waiter_task
            assert waiter.status == "pending" and waiter.token is not None

            # Verify from DB which token actually owns the single active hash.
            row = await c["repository"].get_confirmation(conf_id, user_id=USER)
            assert row["status"] == "pending"
            active_hash = row["confirmation_token_hash"]
            candidates = [token_holder, waiter.token]
            winners = [t for t in candidates if _sha256(t) == active_hash]
            losers = [t for t in candidates if _sha256(t) != active_hash]
            assert len(winners) == 1
            assert len(losers) == 1

            # Losing token MUST fail closed without consuming the confirmation.
            with pytest.raises(ForbiddenError):
                await c["confirmations"].approve(
                    user_id=USER,
                    confirmation_id=conf_id,
                    invocation_id=inv_id,
                    presented_token=losers[0],
                    presented_input_hash=input_hash,
                )
            assert (await c["repository"].get_confirmation(conf_id, user_id=USER))["status"] == "pending"

            # Winning token succeeds.
            approved = await c["confirmations"].approve(
                user_id=USER,
                confirmation_id=conf_id,
                invocation_id=inv_id,
                presented_token=winners[0],
                presented_input_hash=input_hash,
            )
            assert approved["status"] == "approved"

            # Also verify 4-way overlapping un-staged rotations.
            _, conf2, inv2, _t0, hash2 = await _create_pending(c)
            rotations = await asyncio.wait_for(
                asyncio.gather(*[
                    c["confirmations"].recover_pending(
                        user_id=USER, confirmation_id=conf2, invocation_id=inv2
                    )
                    for _ in range(4)
                ]),
                timeout=20,
            )
            all_tokens = [r.token for r in rotations if r.token is not None]
            assert len(all_tokens) == 4
            row2 = await c["repository"].get_confirmation(conf2, user_id=USER)
            active2 = row2["confirmation_token_hash"]
            winners2 = [t for t in all_tokens if _sha256(t) == active2]
            losers2 = [t for t in all_tokens if _sha256(t) != active2]
            assert len(winners2) == 1
            assert len(losers2) == 3

            for stale_token in losers2:
                with pytest.raises(ForbiddenError):
                    await c["confirmations"].approve(
                        user_id=USER,
                        confirmation_id=conf2,
                        invocation_id=inv2,
                        presented_token=stale_token,
                        presented_input_hash=hash2,
                    )
            assert (await c["repository"].get_confirmation(conf2, user_id=USER))["status"] == "pending"
            assert (
                await c["confirmations"].approve(
                    user_id=USER,
                    confirmation_id=conf2,
                    invocation_id=inv2,
                    presented_token=winners2[0],
                    presented_input_hash=hash2,
                )
            )["status"] == "approved"
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 5. End-to-end PostgreSQL HTTP invocation binding & isolation
# ---------------------------------------------------------------------------

def test_postgres_api_invocation_binding_and_isolation(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        c = await _build(
            async_url,
            script=[
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "a"})]),
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "b"})]),
                ProviderResponse(text="completed a"),
            ],
        )
        try:
            run_a, conf_a, inv_a, token_a, hash_a = await _create_pending(c, user_id=USER, text="a")
            run_b, conf_b, inv_b, _token_b, _hash_b = await _create_pending(c, user_id=USER, text="b")

            app = create_app(Settings(environment="test", database_url=None), agent_components=c)
            app.dependency_overrides[require_authenticated_identity] = (
                lambda: {"user_id": USER, "granted_permissions": set(PERMS)}
            )
            transport = httpx.ASGITransport(app=app)
            async with httpx.AsyncClient(transport=transport, base_url="http://testserver") as client:
                # Cross-invocation confirm and reject fail closed.
                r1 = await client.post(
                    f"/api/v1/agent/invocations/{inv_b}/confirm",
                    json={"confirmation_id": conf_a, "input_hash": hash_a, "token": token_a},
                )
                assert r1.status_code == 409, r1.text
                assert r1.json()["error"]["code"] == "CONFIRMATION_INVOCATION_MISMATCH"

                r2 = await client.post(
                    f"/api/v1/agent/invocations/{inv_b}/reject",
                    json={"confirmation_id": conf_a, "input_hash": hash_a, "token": token_a},
                )
                assert r2.status_code == 409, r2.text
                assert r2.json()["error"]["code"] == "CONFIRMATION_INVOCATION_MISMATCH"

                # Neither conf_A nor inv_B was mutated.
                assert (await c["repository"].get_confirmation(conf_a, user_id=USER))["status"] == "pending"
                assert (await c["repository"].get_confirmation(conf_b, user_id=USER))["status"] == "pending"
                assert (await c["repository"].get_invocation(inv_b, user_id=USER))["status"] == "awaiting_confirmation"

                # Cross-user attempt fails closed (404).
                app.dependency_overrides[require_authenticated_identity] = (
                    lambda: {"user_id": OTHER_USER, "granted_permissions": set(PERMS)}
                )
                for target_inv in (inv_a, inv_b):
                    r_cross = await client.post(
                        f"/api/v1/agent/invocations/{target_inv}/confirm",
                        json={"confirmation_id": conf_a, "input_hash": hash_a, "token": token_a},
                    )
                    assert r_cross.status_code == 404, r_cross.text
                assert (await c["repository"].get_confirmation(conf_a, user_id=USER))["status"] == "pending"

                # Legitimate owner + matching invocation succeeds.
                app.dependency_overrides[require_authenticated_identity] = (
                    lambda: {"user_id": USER, "granted_permissions": set(PERMS)}
                )
                r_ok = await client.post(
                    f"/api/v1/agent/invocations/{inv_a}/confirm",
                    json={"confirmation_id": conf_a, "input_hash": hash_a, "token": token_a},
                )
                assert r_ok.status_code == 200, r_ok.text
                assert (await c["repository"].get_run(run_a, user_id=USER))["status"] == "completed"
                assert (await c["repository"].get_run(run_b, user_id=USER))["status"] == "awaiting_confirmation"

                # Raw token never appears in DB confirmation row or durable events.
                conf_row = await c["repository"].get_confirmation(conf_a, user_id=USER)
                assert token_a not in str(conf_row)
                events = await c["repository"].list_events(user_id=USER, run_id=run_a)
                assert token_a not in str(events)
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# 6. Approval -> execution boundary & crash recovery on real PostgreSQL
# ---------------------------------------------------------------------------

def test_postgres_approved_boundary_and_recovery_closure(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        from datetime import timedelta

        c = await _build(
            async_url,
            script=[
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "boundary"})]),
                ProviderResponse(text="completed boundary"),
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "stale"})]),
                ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "recover"})]),
                ProviderResponse(text="completed recover"),
            ],
        )
        try:
            # A) Atomic pre-expiry approve survives a wall-clock tick past expires_at.
            run1, conf1, inv1, tok1, hash1 = await _create_pending(c, text="boundary")
            approved1 = await c["confirmations"].approve(
                user_id=USER,
                confirmation_id=conf1,
                invocation_id=inv1,
                presented_token=tok1,
                presented_input_hash=hash1,
            )
            responded1 = approved1["responded_at"]
            async with c["factory"]() as session:
                await session.execute(
                    update(PendingConfirmation)
                    .where(PendingConfirmation.id == uuid.UUID(conf1))
                    .values(expires_at=responded1 + timedelta(milliseconds=1))
                )
                await session.commit()
            await asyncio.sleep(0.02)

            done1 = await c["orchestrator"].resume_after_confirmation(
                user_id=USER,
                invocation_id=inv1,
                granted_permissions=PERMS,
                decision_verified_at=responded1,
            )
            assert done1["status"] == "completed"
            assert (await c["repository"].get_run(run1, user_id=USER))["status"] == "completed"

            # B) Spoofed/missing approved_at past expiry fails closed and unsticks run.
            run2, conf2, inv2, tok2, hash2 = await _create_pending(c, text="stale")
            approved2 = await c["confirmations"].approve(
                user_id=USER,
                confirmation_id=conf2,
                invocation_id=inv2,
                presented_token=tok2,
                presented_input_hash=hash2,
            )
            async with c["factory"]() as session:
                await session.execute(
                    update(PendingConfirmation)
                    .where(PendingConfirmation.id == uuid.UUID(conf2))
                    .values(expires_at=approved2["responded_at"] + timedelta(milliseconds=1))
                )
                await session.commit()
            await asyncio.sleep(0.02)

            with pytest.raises(ConfirmationError) as exc:
                await c["orchestrator"].resume_after_confirmation(
                    user_id=USER,
                    invocation_id=inv2,
                    granted_permissions=PERMS,
                )
            assert exc.value.code == "CONFIRMATION_EXPIRED"
            assert (await c["repository"].get_confirmation(conf2, user_id=USER))["status"] == "expired"
            assert (await c["repository"].get_invocation(inv2, user_id=USER))["status"] == "failed"
            assert (await c["repository"].get_run(run2, user_id=USER))["status"] == "failed"

            # C) Unexpired approved confirmation stranded by a crash recovers cleanly once.
            run3, conf3, inv3, tok3, hash3 = await _create_pending(c, text="recover")
            await c["confirmations"].approve(
                user_id=USER,
                confirmation_id=conf3,
                invocation_id=inv3,
                presented_token=tok3,
                presented_input_hash=hash3,
            )
            recovered3 = await c["orchestrator"].recover(run3, user_id=USER, granted_permissions=PERMS)
            assert recovered3["status"] == "completed"
            assert (await c["repository"].get_invocation(inv3, user_id=USER))["status"] == "succeeded"
            attempts = await c["repository"].list_attempts(user_id=USER, invocation_id=inv3)
            assert len(attempts) == 1
        finally:
            await c["engine"].dispose()

    asyncio.run(scenario())
