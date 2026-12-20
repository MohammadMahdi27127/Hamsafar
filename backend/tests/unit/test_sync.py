"""Phase 5 Sync tests (SYNC_CONTRACT C-06).

Push idempotency/replay, per-operation isolation, disjoint-field
auto-merge, same-field conflict + resolution, delete-vs-edit,
pull cursor pagination + expiry, bootstrap, device/entity ownership.
SQLite (test-only create_all); no network.
"""
import asyncio
import uuid

import pytest
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.core.errors import ConflictAppError
from app.db.base import Base
from app.db.models import agent as _agent_models  # noqa: F401
from app.db.models import planner as _planner_models  # noqa: F401
from app.db.models.agent import Device, User
from app.domains.planner.service import PlannerService
from app.domains.planner.sync_service import SyncService, decode_cursor, encode_cursor

USER = str(uuid.uuid4())
OTHER = str(uuid.uuid4())
DEVICE = str(uuid.uuid4())
OTHER_DEVICE = str(uuid.uuid4())


async def _setup(tmp_path):
    url = f"sqlite+aiosqlite:///{tmp_path}/sync.db"
    engine = create_async_engine(url, poolclass=NullPool, connect_args={"timeout": 30})
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    async with factory() as session:
        session.add(User(id=uuid.UUID(USER), timezone="UTC", status="active"))
        session.add(User(id=uuid.UUID(OTHER), timezone="UTC", status="active"))
        session.add(Device(id=uuid.UUID(DEVICE), user_id=uuid.UUID(USER),
                           installation_id=uuid.uuid4(), platform="android", status="active"))
        session.add(Device(id=uuid.UUID(OTHER_DEVICE), user_id=uuid.UUID(OTHER),
                           installation_id=uuid.uuid4(), platform="android", status="active"))
        await session.commit()
    return engine, factory


def _run(coro_fn, tmp_path):
    async def scenario():
        engine, factory = await _setup(tmp_path)
        try:
            await coro_fn(factory)
        finally:
            await engine.dispose()
    asyncio.run(scenario())


def _op(entity_type, entity_id, operation, payload, *, base_version=None, operation_id=None):
    return {
        "operation_id": operation_id or str(uuid.uuid4()),
        "entity_type": entity_type, "entity_id": str(entity_id), "operation": operation,
        "base_version": base_version, "payload": payload, "payload_schema_version": "1.0",
    }


def test_push_create_replay_and_key_reuse(tmp_path):
    async def scenario(factory):
        sync = SyncService(factory)
        planner = PlannerService(factory)
        task_id = uuid.uuid4()
        create = _op("task", task_id, "create", {
            "title": "Offline task", "timezone": "Europe/Berlin",
            "due_at": "2026-12-20T10:00:00Z"})
        out = await sync.push(USER, device_id=DEVICE, operations=[create])
        assert out["results"][0]["status"] == "applied"
        assert out["results"][0]["entity_version"] == 1
        # Replay: recorded outcome, no duplicate.
        replay = await sync.push(USER, device_id=DEVICE, operations=[create])
        assert replay["results"][0]["status"] == "applied"
        assert replay["results"][0]["entity_version"] == 1
        assert len((await planner.list_tasks(USER))["items"]) == 1
        # Same operation_id, different payload -> rejected reuse.
        tampered = dict(create, payload={"title": "Other", "timezone": "UTC"})
        out = await sync.push(USER, device_id=DEVICE, operations=[tampered])
        assert out["results"][0]["status"] == "rejected"
        assert out["results"][0]["error_code"] == "IDEMPOTENCY_KEY_REUSED"
        assert len((await planner.list_tasks(USER))["items"]) == 1
    _run(scenario, tmp_path)


def test_push_update_disjoint_merge_and_conflict_resolution(tmp_path):
    async def scenario(factory):
        sync = SyncService(factory)
        planner = PlannerService(factory)
        task = await planner.create_task(USER, {
            "title": "Original", "timezone": "UTC", "due_at": "2026-12-20T10:00:00Z"})
        # Server-side edit (title) after the client's base_version=1.
        await planner.patch_task(USER, task["id"], {"title": "Server title", "expected_version": 1})

        # Offline client edits due_at only (disjoint) -> auto-merge applied.
        disjoint = _op("task", task["id"], "update",
                       {"due_at": "2026-12-21T10:00:00Z"}, base_version=1)
        out = await sync.push(USER, device_id=DEVICE, operations=[disjoint])
        assert out["results"][0]["status"] == "applied", out
        merged = await planner.get_task(USER, task["id"])
        assert merged["title"] == "Server title"
        assert merged["due_at"] == "2026-12-21T10:00:00Z"
        assert merged["version"] == 3

        # Offline client edits title too (same-field) -> conflict.
        stale = _op("task", task["id"], "update", {"title": "Client title"}, base_version=1)
        out = await sync.push(USER, device_id=DEVICE, operations=[stale])
        result = out["results"][0]
        assert result["status"] == "conflict" and result["conflict_id"]
        assert result["conflicting_fields"] == ["title"]
        assert result["server_version"] == 3
        assert result["server_payload"]["title"] == "Server title"
        # Replay of the conflicted op returns conflict again, no new write.
        replay = await sync.push(USER, device_id=DEVICE, operations=[stale])
        assert replay["results"][0]["status"] == "conflict"
        assert (await planner.get_task(USER, task["id"]))["version"] == 3

        resolved = await sync.resolve_conflict(
            USER, result["conflict_id"], resolution="keep_client",
            merged_payload=None, expected_server_version=3)
        assert resolved["payload"]["title"] == "Client title"
        assert resolved["entity_version"] == 4
        # Resolving a non-open conflict -> 409.
        with pytest.raises(ConflictAppError):
            await sync.resolve_conflict(
                USER, result["conflict_id"], resolution="keep_server",
                merged_payload=None, expected_server_version=4)
    _run(scenario, tmp_path)


def test_push_delete_vs_edit_conflict(tmp_path):
    async def scenario(factory):
        sync = SyncService(factory)
        planner = PlannerService(factory)
        task = await planner.create_task(USER, {"title": "T", "timezone": "UTC"})
        await planner.patch_task(USER, task["id"], {"title": "T2", "expected_version": 1})
        delete = _op("task", task["id"], "delete", {}, base_version=1)
        out = await sync.push(USER, device_id=DEVICE, operations=[delete])
        assert out["results"][0]["status"] == "conflict"
        resolved = await sync.resolve_conflict(
            USER, out["results"][0]["conflict_id"], resolution="keep_server",
            merged_payload=None, expected_server_version=2)
        assert resolved["payload"]["title"] == "T2"
        assert (await planner.get_task(USER, task["id"]))["title"] == "T2"
    _run(scenario, tmp_path)


def test_push_delete_applies_and_propagates(tmp_path):
    async def scenario(factory):
        sync = SyncService(factory)
        planner = PlannerService(factory)
        task = await planner.create_task(USER, {"title": "T", "timezone": "UTC"})
        delete = _op("task", task["id"], "delete", {}, base_version=1)
        out = await sync.push(USER, device_id=DEVICE, operations=[delete])
        assert out["results"][0]["status"] == "applied"
        with pytest.raises(Exception):
            await planner.get_task(USER, task["id"])
        page = await sync.pull(USER, cursor=None, limit=10)
        deletes = [c for c in page["changes"] if c["operation"] == "delete"]
        assert deletes and deletes[-1]["entity_id"] == task["id"]
    _run(scenario, tmp_path)


def test_pull_cursor_pagination_and_expiry(tmp_path):
    async def scenario(factory):
        sync = SyncService(factory)
        planner = PlannerService(factory)
        for i in range(3):
            await planner.create_task(USER, {"title": f"T{i}", "timezone": "UTC"})
        seen = []
        cursor = None
        for _ in range(10):
            page = await sync.pull(USER, cursor=cursor, limit=2)
            seen.extend(c["entity_id"] for c in page["changes"])
            cursor = page["next_cursor"]
            if not page["has_more"]:
                break
        assert len(seen) == 3 and len(set(seen)) == 3
        seqs = [decode_cursor(cursor)]
        assert seqs[0] == 3
        empty = await sync.pull(USER, cursor=cursor, limit=2)
        assert empty["changes"] == [] and empty["has_more"] is False
        with pytest.raises(ConflictAppError) as excinfo:
            await sync.pull(USER, cursor="not-a-cursor", limit=2)
        assert excinfo.value.code == "CURSOR_EXPIRED"
        boot = await sync.bootstrap(USER, last_cursor="garbage")
        assert boot["snapshot_required"] is True
        boot_ok = await sync.bootstrap(USER, last_cursor=encode_cursor(2))
        assert boot_ok == {"cursor": encode_cursor(2), "snapshot_required": False}
    _run(scenario, tmp_path)


def test_push_ownership_and_device_checks(tmp_path):
    async def scenario(factory):
        sync = SyncService(factory)
        planner = PlannerService(factory)
        task = await planner.create_task(USER, {"title": "Mine", "timezone": "UTC"})
        # Another user's device cannot push at all.
        hostile = _op("task", task["id"], "update", {"title": "Pwned"}, base_version=1)
        out = await sync.push(USER, device_id=OTHER_DEVICE, operations=[hostile])
        assert out["results"][0]["status"] == "rejected"
        assert out["results"][0]["error_code"] == "FORBIDDEN"
        # Another user cannot update USER's entity with their own device.
        out = await sync.push(OTHER, device_id=OTHER_DEVICE, operations=[hostile])
        assert out["results"][0]["status"] == "rejected"
        assert out["results"][0]["error_code"] == "FORBIDDEN"
        assert (await planner.get_task(USER, task["id"]))["title"] == "Mine"
        # Poison op does not block neighbours in the same batch.
        good_id = uuid.uuid4()
        good = _op("task", good_id, "create", {"title": "Good", "timezone": "UTC"})
        poison = _op("task", uuid.uuid4(), "update", {"title": "x"}, base_version=1)
        out = await sync.push(USER, device_id=DEVICE, operations=[poison, good])
        statuses = {r["operation_id"]: r["status"] for r in out["results"]}
        assert statuses[poison["operation_id"]] == "rejected"
        assert statuses[good["operation_id"]] == "applied"
    _run(scenario, tmp_path)


def test_push_delete_requires_base_version_and_cancels_reminders(tmp_path):
    async def scenario(factory):
        sync = SyncService(factory)
        planner = PlannerService(factory)
        task = await planner.create_task(USER, {
            "title": "T", "timezone": "UTC", "due_at": "2026-12-20T10:00:00Z"})
        reminder = await planner.create_reminder(USER, {
            "task_id": task["id"], "remind_at": "2026-12-20T09:00:00Z", "timezone": "UTC"})
        missing = _op("task", task["id"], "delete", {}, base_version=None)
        out = await sync.push(USER, device_id=DEVICE, operations=[missing])
        assert out["results"][0]["status"] == "rejected"
        assert out["results"][0]["error_code"] == "BASE_VERSION_REQUIRED"
        delete = _op("task", task["id"], "delete", {}, base_version=task["version"])
        out = await sync.push(USER, device_id=DEVICE, operations=[delete])
        assert out["results"][0]["status"] == "applied"
        page = await sync.pull(USER, cursor=None, limit=50)
        types = [(c["entity_type"], c["operation"]) for c in page["changes"]]
        assert ("task_reminder", "upsert") in types
        reminder_changes = [c for c in page["changes"]
                            if c["entity_type"] == "task_reminder"]
        assert reminder_changes[-1]["payload"]["status"] == "cancelled"
        assert reminder_changes[-1]["payload"]["id"] == reminder["id"]
    _run(scenario, tmp_path)


def test_push_rejects_invalid_reminder_payloads(tmp_path):
    async def scenario(factory):
        sync = SyncService(factory)
        planner = PlannerService(factory)
        task = await planner.create_task(USER, {"title": "T", "timezone": "UTC"})
        bad_channel = _op("task_reminder", uuid.uuid4(), "create", {
            "task_id": task["id"], "remind_at": "2026-12-20T09:00:00Z",
            "timezone": "UTC", "delivery_channel": "carrier_pigeon"})
        out = await sync.push(USER, device_id=DEVICE, operations=[bad_channel])
        assert out["results"][0]["status"] == "rejected"
        cancelled = await planner.patch_task(
            USER, task["id"], {"status": "cancelled", "expected_version": 1})
        assert cancelled["status"] == "cancelled"
        bad_parent = _op("task_reminder", uuid.uuid4(), "create", {
            "task_id": task["id"], "remind_at": "2026-12-20T09:00:00Z", "timezone": "UTC"})
        out = await sync.push(USER, device_id=DEVICE, operations=[bad_parent])
        assert out["results"][0]["status"] == "rejected"
        bad_all_day = _op("task", uuid.uuid4(), "create", {
            "title": "T", "timezone": "UTC", "all_day": "yes"})
        out = await sync.push(USER, device_id=DEVICE, operations=[bad_all_day])
        assert out["results"][0]["status"] == "rejected"
    _run(scenario, tmp_path)


def test_http_sync_bootstrap_pull_and_conflict_resolve(tmp_path):
    from fastapi.testclient import TestClient

    from app.api.v1.deps import get_sync_service
    from app.core.security import require_authenticated_identity
    from app.main import create_app

    engine, factory = asyncio.run(_setup(tmp_path))
    app = create_app()
    app.dependency_overrides[require_authenticated_identity] = lambda: {"user_id": USER}
    app.dependency_overrides[get_sync_service] = lambda: SyncService(factory)
    client = TestClient(app, raise_server_exceptions=False)
    try:
        assert client.post("/api/v1/sync/bootstrap", headers={"Idempotency-Key": "b-1"},
                           json={}).status_code == 422
        boot = client.post("/api/v1/sync/bootstrap", headers={"Idempotency-Key": "b-1"},
                           json={"device_id": DEVICE, "last_cursor": None})
        assert boot.status_code == 200, boot.text
        assert client.post("/api/v1/sync/pull", json={"cursor": 5}).status_code == 422
        assert client.post("/api/v1/sync/pull", json={"limit": True}).status_code == 422
        assert client.post("/api/v1/sync/pull", json={}).status_code == 200

        planner = PlannerService(factory)
        task = asyncio.run(planner.create_task(USER, {"title": "Server", "timezone": "UTC"}))
        asyncio.run(planner.patch_task(USER, task["id"],
                                       {"title": "Server 2", "expected_version": 1}))
        conflict_op = _op("task", task["id"], "update", {"title": "Client"},
                          base_version=1)
        pushed = client.post("/api/v1/sync/push",
                             json={"device_id": DEVICE, "operations": [conflict_op]})
        assert pushed.status_code == 200, pushed.text
        result = pushed.json()["results"][0]
        assert result["status"] == "conflict"
        conflict_id = result["conflict_id"]
        assert client.post(f"/api/v1/sync/conflicts/{conflict_id}/resolve",
                           headers={"Idempotency-Key": "r-1"},
                           json={"resolution": "keep_client"}).status_code == 422
        body = {"resolution": "keep_client", "expected_server_version": 2}
        resolved = client.post(f"/api/v1/sync/conflicts/{conflict_id}/resolve",
                               headers={"Idempotency-Key": "r-1"}, json=body)
        assert resolved.status_code == 200, resolved.text
        assert resolved.json()["payload"]["title"] == "Client"
        replay = client.post(f"/api/v1/sync/conflicts/{conflict_id}/resolve",
                             headers={"Idempotency-Key": "r-1"}, json=body)
        assert replay.status_code == 200
        assert replay.json() == resolved.json()
    finally:
        asyncio.run(engine.dispose())


def test_pull_includes_proposal_and_approval_changes(tmp_path):
    async def scenario(factory):
        sync = SyncService(factory)
        planner = PlannerService(factory)
        proposal = await planner.create_proposal(USER, summary="plan", items=[{
            "item_type": "task",
            "payload": {"title": "T", "timezone": "UTC", "due_at": "2026-12-20T10:00:00Z"}}])
        await planner.approve_proposal(USER, proposal["id"], expected_version=1)
        page = await sync.pull(USER, cursor=None, limit=10)
        types = [(c["entity_type"], c["operation"]) for c in page["changes"]]
        assert ("planning_proposal", "upsert") in types
        assert ("task", "upsert") in types
        seqs = [c["change_seq"] for c in page["changes"]]
        assert seqs == sorted(seqs)
    _run(scenario, tmp_path)
