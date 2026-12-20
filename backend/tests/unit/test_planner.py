"""Phase 5 Planner tests (service + agent integration + HTTP).

SQLite (aiosqlite, test-only create_all) stands in for PostgreSQL.
No network, no real provider: MockProvider scripts the Central Agent.
Covered: proposal lifecycle, revise, atomic approval, duplicate/
concurrent approval prevention, reject/expire, no Task before
approval, task/reminder lifecycle + version CAS, ownership isolation,
timezone/DST, incomplete-time clarification blocking, HTTP idempotency.
"""
import asyncio
import uuid
from datetime import datetime, timedelta, timezone

import pytest
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.core.errors import ConflictAppError, NotFoundAppError, PreconditionFailedError, ValidationAppError
from app.db.base import Base
from app.db.models import agent as _agent_models  # noqa: F401
from app.db.models import planner as _planner_models  # noqa: F401
from app.db.models.agent import Device, User
from app.db.models.planner import PlanningProposal, Task, TaskReminder
from app.domains.planner.service import PlannerService
from app.domains.planner.timeutil import wallclock_to_utc

USER = str(uuid.uuid4())
OTHER = str(uuid.uuid4())
DEVICE = str(uuid.uuid4())

TASK_ITEM = {
    "item_type": "task",
    "payload": {
        "title": "Dentist", "priority": 4, "timezone": "Europe/Berlin",
        "start_at": "2026-12-20T09:00:00Z", "due_at": "2026-12-20T10:00:00Z",
    },
}
REMINDER_ITEM = {
    "item_type": "reminder",
    "payload": {
        "task_item_position": 0, "remind_at": "2026-12-20T08:00:00Z",
        "timezone": "Europe/Berlin",
    },
}


async def _setup(tmp_path):
    url = f"sqlite+aiosqlite:///{tmp_path}/planner.db"
    engine = create_async_engine(url, poolclass=NullPool, connect_args={"timeout": 30})
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    async with factory() as session:
        session.add(User(id=uuid.UUID(USER), timezone="Europe/Berlin", status="active"))
        session.add(User(id=uuid.UUID(OTHER), timezone="UTC", status="active"))
        session.add(Device(id=uuid.UUID(DEVICE), user_id=uuid.UUID(USER),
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


def _service(factory):
    return PlannerService(factory)


def _items():
    return [dict(TASK_ITEM), dict(REMINDER_ITEM)]


# ---------------------------------------------------------------- proposals

def test_proposal_lifecycle_and_atomic_approval(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        proposal = await service.create_proposal(USER, summary="plan", items=_items())
        assert proposal["status"] == "pending_approval"
        assert proposal["items"][0]["validation_status"] == "valid"
        # No Task may exist before approval.
        assert await service.list_tasks(USER) == {"items": [], "next_cursor": None}

        revised = await service.revise_proposal(
            USER, proposal["id"], expected_version=proposal["version"],
            items=[dict(TASK_ITEM, payload={**TASK_ITEM["payload"], "title": "Dentist II"}),
                   dict(REMINDER_ITEM)])
        assert revised["version"] == proposal["version"] + 1
        assert revised["items"][0]["payload"]["title"] == "Dentist II"

        result = await service.approve_proposal(USER, proposal["id"],
                                                expected_version=revised["version"])
        assert result["proposal"]["status"] == "approved"
        assert len(result["tasks"]) == 1 and len(result["reminders"]) == 1
        task = result["tasks"][0]
        assert task["title"] == "Dentist II" and task["source_type"] == "agent_proposal"
        reminder = result["reminders"][0]
        assert reminder["task_id"] == task["id"] and reminder["remind_at"] == "2026-12-20T08:00:00Z"

        # Repeated approval is idempotent — same entities, no duplicates.
        again = await service.approve_proposal(USER, proposal["id"],
                                               expected_version=revised["version"])
        assert [t["id"] for t in again["tasks"]] == [task["id"]]
        assert len((await service.list_tasks(USER))["items"]) == 1

        # Approval is terminal for revision.
        with pytest.raises(ConflictAppError):
            await service.revise_proposal(USER, proposal["id"],
                                          expected_version=again["proposal"]["version"],
                                          items=_items())
    _run(scenario, tmp_path)


def test_concurrent_approval_creates_one_set(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        proposal = await service.create_proposal(USER, summary="plan", items=_items())
        results = await asyncio.gather(
            service.approve_proposal(USER, proposal["id"], expected_version=1),
            service.approve_proposal(USER, proposal["id"], expected_version=1),
            return_exceptions=True)
        created = [r for r in results if isinstance(r, dict)]
        assert created, results
        task_ids = {r["tasks"][0]["id"] for r in created if r["tasks"]}
        assert len(task_ids) == 1
        assert len((await service.list_tasks(USER))["items"]) == 1
    _run(scenario, tmp_path)


def test_reject_and_terminal_guards(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        proposal = await service.create_proposal(USER, summary="plan", items=_items())
        rejected = await service.reject_proposal(USER, proposal["id"], expected_version=1)
        assert rejected["status"] == "rejected" and rejected["rejected_at"]
        # Idempotent reject replay.
        assert (await service.reject_proposal(USER, proposal["id"], expected_version=1))["status"] == "rejected"
        # Approve after reject -> 409, and still no Task.
        with pytest.raises(ConflictAppError):
            await service.approve_proposal(USER, proposal["id"], expected_version=2)
        assert (await service.list_tasks(USER))["items"] == []
        # Stale-version reject on a fresh proposal -> 412.
        other = await service.create_proposal(USER, summary="x", items=_items())
        with pytest.raises(PreconditionFailedError):
            await service.reject_proposal(USER, other["id"], expected_version=99)
    _run(scenario, tmp_path)


def test_expired_proposal_cannot_be_approved(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        proposal = await service.create_proposal(
            USER, summary="plan", items=_items(),
            expires_at=datetime.now(timezone.utc) - timedelta(minutes=5))
        seen = await service.get_proposal(USER, proposal["id"])
        assert seen["status"] == "expired"
        with pytest.raises(ConflictAppError):
            await service.approve_proposal(USER, proposal["id"], expected_version=seen["version"])
        assert (await service.list_tasks(USER))["items"] == []
    _run(scenario, tmp_path)


def test_clarification_item_blocks_approval(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        timeless = {"item_type": "task",
                    "payload": {"title": "Someday", "timezone": "UTC"}}
        proposal = await service.create_proposal(USER, summary="plan", items=[timeless])
        assert proposal["items"][0]["validation_status"] == "needs_clarification"
        with pytest.raises(ValidationAppError):
            await service.approve_proposal(USER, proposal["id"], expected_version=1)
        assert (await service.list_tasks(USER))["items"] == []
    _run(scenario, tmp_path)


def test_proposal_ownership_isolation(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        proposal = await service.create_proposal(USER, summary="plan", items=_items())
        with pytest.raises(NotFoundAppError):
            await service.get_proposal(OTHER, proposal["id"])
        with pytest.raises(NotFoundAppError):
            await service.approve_proposal(OTHER, proposal["id"], expected_version=1)
    _run(scenario, tmp_path)


# ---------------------------------------------------------------- tasks/reminders

def test_task_crud_transitions_and_versioning(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        task = await service.create_task(USER, {
            "title": "Write report", "timezone": "Asia/Tehran",
            "due_at": "2026-12-25T12:00:00Z", "priority": 2})
        assert task["version"] == 1 and task["status"] == "pending"

        moved = await service.patch_task(USER, task["id"], {
            "status": "in_progress", "expected_version": 1})
        assert moved["version"] == 2
        with pytest.raises(PreconditionFailedError):
            await service.patch_task(USER, task["id"], {"title": "stale", "expected_version": 1})
        # Illegal transition pending-set check: completed -> pending-allowed only via reopen from completed.
        done = await service.complete_task(USER, task["id"], expected_version=2)
        assert done["status"] == "completed" and done["completed_at"]
        # Idempotent completion.
        assert (await service.complete_task(USER, task["id"], expected_version=2))["id"] == task["id"]

        moved_task = await service.reschedule_task(USER, task["id"], {
            "expected_version": done["version"], "due_at": "2026-12-26T12:00:00Z",
            "timezone": "Europe/Berlin"})
        assert moved_task["due_at"] == "2026-12-26T12:00:00Z"
        assert moved_task["timezone"] == "Europe/Berlin"

        with pytest.raises(PreconditionFailedError):
            await service.delete_task(USER, task["id"], expected_version=1)
        await service.delete_task(USER, task["id"], expected_version=moved_task["version"])
        with pytest.raises(NotFoundAppError):
            await service.get_task(USER, task["id"])
        assert (await service.list_tasks(USER))["items"] == []
    _run(scenario, tmp_path)


def test_task_illegal_transition_and_validation(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        task = await service.create_task(USER, {"title": "T", "timezone": "UTC"})
        with pytest.raises(ConflictAppError):
            await service.patch_task(USER, task["id"],
                                     {"status": "archived", "expected_version": 1})
        with pytest.raises(ValidationAppError):
            await service.create_task(USER, {"title": "T", "timezone": "Mars/Olympus"})
        with pytest.raises(ValidationAppError):
            await service.create_task(USER, {
                "title": "T", "timezone": "UTC",
                "start_at": "2026-12-25T00:00:00Z", "due_at": "2026-12-24T00:00:00Z"})
        with pytest.raises(NotFoundAppError):
            await service.get_task(OTHER, task["id"])
    _run(scenario, tmp_path)


def test_reminder_lifecycle(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        task = await service.create_task(USER, {"title": "T", "timezone": "UTC"})
        reminder = await service.create_reminder(USER, {
            "task_id": task["id"], "remind_at": "2026-12-20T08:00:00Z",
            "timezone": "Europe/Berlin"})
        assert reminder["status"] == "scheduled" and reminder["version"] == 1
        with pytest.raises(NotFoundAppError):
            await service.create_reminder(OTHER, {
                "task_id": task["id"], "remind_at": "2026-12-20T08:00:00Z", "timezone": "UTC"})
        dismissed = await service.patch_reminder(USER, reminder["id"], {
            "status": "dismissed", "expected_version": 1})
        assert dismissed["status"] == "dismissed"
        with pytest.raises(ConflictAppError):
            await service.patch_reminder(USER, reminder["id"], {
                "status": "scheduled", "expected_version": dismissed["version"]})

        second = await service.create_reminder(USER, {
            "task_id": task["id"], "remind_at": "2026-12-21T08:00:00Z", "timezone": "UTC"})
        await service.delete_reminder(USER, second["id"], expected_version=1)
        # Idempotent delete replay.
        await service.delete_reminder(USER, second["id"], expected_version=1)
    _run(scenario, tmp_path)


def test_agenda_window(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        await service.create_task(USER, {
            "title": "In", "timezone": "UTC",
            "start_at": "2026-12-20T09:00:00Z", "due_at": "2026-12-20T10:00:00Z"})
        await service.create_task(USER, {
            "title": "Out", "timezone": "UTC",
            "start_at": "2027-01-05T09:00:00Z", "due_at": "2027-01-05T10:00:00Z"})
        agenda = await service.agenda(
            USER, datetime(2026, 12, 20, tzinfo=timezone.utc),
            datetime(2026, 12, 21, tzinfo=timezone.utc))
        assert [t["title"] for t in agenda["tasks"]] == ["In"]
    _run(scenario, tmp_path)


# ---------------------------------------------------------------- timezone/DST

def test_dst_wallclock_rules():
    # Spring-forward gap (America/New_York 2026-03-08 02:00->03:00):
    # fold=0 interprets 02:30 with the pre-transition offset (-05:00).
    gap = wallclock_to_utc(datetime(2026, 3, 8, 2, 30), "America/New_York")
    assert gap == datetime(2026, 3, 8, 7, 30, tzinfo=timezone.utc)
    # Fall-back ambiguity (2026-11-01 01:30 occurs twice): folds differ by 1h.
    ambiguous_first = wallclock_to_utc(datetime(2026, 11, 1, 1, 30), "America/New_York")
    ambiguous_second = datetime(2026, 11, 1, 1, 30).replace(fold=1)
    from zoneinfo import ZoneInfo
    ambiguous_second_utc = ambiguous_second.replace(
        tzinfo=ZoneInfo("America/New_York")).astimezone(timezone.utc)
    assert ambiguous_first == datetime(2026, 11, 1, 5, 30, tzinfo=timezone.utc)
    assert ambiguous_second_utc == datetime(2026, 11, 1, 6, 30, tzinfo=timezone.utc)
    with pytest.raises(ValidationAppError):
        wallclock_to_utc(datetime(2026, 1, 1), "Not/AZone")


def test_task_timestamps_stored_as_utc_instants(tmp_path):
    async def scenario(factory):
        service = _service(factory)
        task = await service.create_task(USER, {
            "title": "Berlin 09:00 CEST", "timezone": "Europe/Berlin",
            "start_at": "2026-06-15T07:00:00Z"})  # 09:00 in Berlin (CEST, UTC+2)
        async with factory() as session:
            row = await session.get(Task, uuid.UUID(task["id"]))
            stored = row.start_at
            if stored.tzinfo is None:
                stored = stored.replace(tzinfo=timezone.utc)  # SQLite drops tzinfo; stored as UTC
            assert stored.astimezone(timezone.utc) == datetime(2026, 6, 15, 7, 0, tzinfo=timezone.utc)
            assert row.timezone == "Europe/Berlin"
    _run(scenario, tmp_path)


# ---------------------------------------------------------------- agent integration

def test_central_agent_creates_proposal_not_task(tmp_path):
    async def scenario(factory):
        from app.agent.orchestrator import build_central_agent
        from app.agent.planner_tools import TOOL_NAME, TOOL_VERSION, make_planner_executor, register_planner_tools
        from app.agent.tool_registry import ToolRegistry
        from app.db.repositories.agent_repository import SqlAlchemyAgentRepository
        from app.providers.base import ProviderResponse, ToolCallProposal
        from app.providers.mock import MockProvider

        service = PlannerService(factory)
        repo = SqlAlchemyAgentRepository(factory)
        registry = ToolRegistry()
        register_planner_tools(registry, make_planner_executor(service))
        calls = {"n": 0}

        def first_response():
            return ProviderResponse(
                model_ref="mock",
                tool_calls=[ToolCallProposal(TOOL_NAME, TOOL_VERSION, {
                    "summary": "Plan dentist visit",
                    "items": _items(),
                })])

        provider = MockProvider([first_response()])
        components = build_central_agent(
            repository=repo, provider=provider, registry=registry,
            backend_executors={(TOOL_NAME, TOOL_VERSION): make_planner_executor(service)},
            provider_timeout_seconds=5)
        orchestrator = components["orchestrator"]
        run = await orchestrator.start_run(
            user_id=USER, user_text="plan my dentist visit", device_id=DEVICE,
            client_message_id=str(uuid.uuid4()))
        await orchestrator.execute(run["id"], user_id=USER, granted_permissions=frozenset())
        final = await repo.get_run(run["id"], user_id=USER)
        assert final["status"] == "completed", final

        async with factory() as session:
            from sqlalchemy import func, select
            proposals = list((await session.execute(select(PlanningProposal))).scalars().all())
            task_count = (await session.execute(
                select(func.count()).select_from(Task))).scalar_one()
        assert len(proposals) == 1
        assert proposals[0].status == "pending_approval"
        assert proposals[0].agent_run_id == uuid.UUID(run["id"])
        assert task_count == 0  # agent tool must never create a Task directly

        # User approval then materializes exactly one Task+Reminder.
        result = await service.approve_proposal(USER, str(proposals[0].id), expected_version=1)
        assert len(result["tasks"]) == 1 and len(result["reminders"]) == 1
    _run(scenario, tmp_path)


# ---------------------------------------------------------------- HTTP surface

def _http_client(tmp_path):
    from fastapi.testclient import TestClient

    from app.api.v1.deps import get_planner_service, get_sync_service
    from app.core.security import require_authenticated_identity
    from app.domains.planner.sync_service import SyncService
    from app.main import create_app

    async def setup():
        return await _setup(tmp_path)

    engine, factory = asyncio.run(setup())

    def identity():
        return {"user_id": USER}

    planner = PlannerService(factory)
    sync = SyncService(factory)
    app = create_app()
    app.dependency_overrides[require_authenticated_identity] = identity
    app.dependency_overrides[get_planner_service] = lambda: planner
    app.dependency_overrides[get_sync_service] = lambda: sync
    return TestClient(app, raise_server_exceptions=False), engine, factory


def test_http_task_create_idempotency(tmp_path):
    client, engine, _factory = _http_client(tmp_path)
    try:
        body = {"title": "HTTP task", "timezone": "UTC"}
        missing = client.post("/api/v1/planner/tasks", json=body)
        assert missing.status_code == 422
        headers = {"Idempotency-Key": "k-1"}
        created = client.post("/api/v1/planner/tasks", json=body, headers=headers)
        assert created.status_code == 201, created.text
        replay = client.post("/api/v1/planner/tasks", json=body, headers=headers)
        assert replay.status_code == 201
        assert replay.json()["id"] == created.json()["id"]
        reused = client.post("/api/v1/planner/tasks",
                             json={"title": "Different", "timezone": "UTC"}, headers=headers)
        assert reused.status_code == 409
        assert reused.json()["error"]["code"] == "IDEMPOTENCY_KEY_REUSED"
    finally:
        asyncio.run(engine.dispose())


def test_http_mutations_require_expected_version_and_strict_all_day(tmp_path):
    client, engine, _factory = _http_client(tmp_path)
    try:
        headers = {"Idempotency-Key": "create-validation"}
        bad = client.post("/api/v1/planner/tasks", headers=headers,
                          json={"title": "T", "timezone": "UTC", "all_day": "yes"})
        assert bad.status_code == 422
        created = client.post("/api/v1/planner/tasks", headers=headers,
                              json={"title": "T", "timezone": "UTC"})
        assert created.status_code == 201, created.text
        task_id = created.json()["id"]
        assert client.patch(f"/api/v1/planner/tasks/{task_id}",
                            json={"title": "No version"}).status_code == 422
        assert client.post(f"/api/v1/planner/tasks/{task_id}/reschedule",
                           headers={"Idempotency-Key": "res-1"},
                           json={"due_at": "2026-12-21T10:00:00Z"}).status_code == 422
        assert client.delete(f"/api/v1/planner/tasks/{task_id}").status_code == 422
        reminder = client.post("/api/v1/planner/reminders",
                               headers={"Idempotency-Key": "rem-1"},
                               json={"task_id": task_id,
                                     "remind_at": "2026-12-20T09:00:00Z", "timezone": "UTC"})
        assert reminder.status_code == 201, reminder.text
        reminder_id = reminder.json()["id"]
        assert client.patch(f"/api/v1/planner/reminders/{reminder_id}",
                            json={"status": "dismissed"}).status_code == 422
        assert client.delete(f"/api/v1/planner/reminders/{reminder_id}").status_code == 422
        assert client.delete(
            f"/api/v1/planner/reminders/{reminder_id}?expected_version=1").status_code == 204
    finally:
        asyncio.run(engine.dispose())


def test_http_approve_flow(tmp_path):
    client, engine, factory = _http_client(tmp_path)
    try:
        async def make_proposal():
            service = PlannerService(factory)
            return await service.create_proposal(USER, summary="plan", items=_items())
        proposal = asyncio.run(make_proposal())
        headers = {"Idempotency-Key": "approve-1"}
        resp = client.post(f"/api/v1/planner/proposals/{proposal['id']}/approve",
                           json={"expected_version": 1}, headers=headers)
        assert resp.status_code == 200, resp.text
        payload = resp.json()
        assert payload["proposal"]["status"] == "approved"
        assert len(payload["tasks"]) == 1 and len(payload["reminders"]) == 1
        replay = client.post(f"/api/v1/planner/proposals/{proposal['id']}/approve",
                             json={"expected_version": 1}, headers=headers)
        assert replay.status_code == 200
        assert replay.json()["tasks"][0]["id"] == payload["tasks"][0]["id"]
    finally:
        asyncio.run(engine.dispose())
