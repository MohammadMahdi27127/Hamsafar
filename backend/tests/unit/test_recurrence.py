"""Recurrence validation, DST expansion, exceptions, CRUD and read tools."""
import asyncio
import uuid
from datetime import datetime, timezone

import pytest
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.core.errors import ConflictAppError, NotFoundAppError, PreconditionFailedError, ValidationAppError
from app.db.base import Base
from app.db.models.agent import User
from app.db.models.planner import Task
from app.domains.planner.recurrence import parse_rrule
from app.domains.planner.service import PlannerService

USER = str(uuid.uuid4())
OTHER = str(uuid.uuid4())


async def _setup(tmp_path):
    engine = create_async_engine(
        f"sqlite+aiosqlite:///{tmp_path}/recurrence.db", poolclass=NullPool)
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    async with factory() as session:
        session.add(User(id=uuid.UUID(USER), timezone="Europe/Berlin", status="active"))
        session.add(User(id=uuid.UUID(OTHER), timezone="UTC", status="active"))
        await session.commit()
    return engine, factory


def _run(fn, tmp_path):
    async def scenario():
        engine, factory = await _setup(tmp_path)
        try:
            await fn(factory)
        finally:
            await engine.dispose()
    asyncio.run(scenario())


def _dt(value: str) -> datetime:
    return datetime.fromisoformat(value.replace("Z", "+00:00")).astimezone(timezone.utc)


def test_rrule_validation_and_canonicalization():
    rule = parse_rrule("freq=weekly;byday=we,mo;interval=2;count=5", "Europe/Berlin")
    assert rule.canonical == "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE;COUNT=5"
    with pytest.raises(ValidationAppError):
        parse_rrule("FREQ=HOURLY", "UTC")
    with pytest.raises(ValidationAppError):
        parse_rrule("FREQ=DAILY;COUNT=2;UNTIL=20260101", "UTC")
    with pytest.raises(ValidationAppError):
        parse_rrule("FREQ=WEEKLY;BYMONTHDAY=1", "UTC")
    with pytest.raises(ValidationAppError):
        parse_rrule("FREQ=DAILY;BYDAY=XX", "UTC")
    with pytest.raises(ValidationAppError):
        parse_rrule("FREQ=DAILY", "Mars/Olympus")


def test_daily_dst_wallclock_and_stable_identity(tmp_path):
    async def scenario(factory):
        service = PlannerService(factory)
        task = await service.create_task(USER, {
            "title": "Standup", "timezone": "Europe/Berlin",
            "start_at": "2026-03-28T01:30:00Z", "due_at": "2026-03-28T02:00:00Z",
        })
        rule = await service.create_recurrence(USER, task["id"], {
            "rrule": "FREQ=DAILY;COUNT=3", "timezone": "Europe/Berlin",
            "starts_at": "2026-03-28T01:30:00Z",
        })
        first = await service.occurrences(
            USER, task["id"], _dt("2026-03-28T00:00:00Z"), _dt("2026-04-01T00:00:00Z"))
        again = await service.occurrences(
            USER, task["id"], _dt("2026-03-28T00:00:00Z"), _dt("2026-04-01T00:00:00Z"))
        assert [i["starts_at"] for i in first["items"]] == [
            "2026-03-28T01:30:00Z", "2026-03-29T01:30:00Z", "2026-03-30T00:30:00Z"]
        assert [i["occurrence_id"] for i in first["items"]] == [
            i["occurrence_id"] for i in again["items"]]
        assert first["items"][0]["ends_at"] == "2026-03-28T02:00:00Z"
        assert rule["version"] == 1
    _run(scenario, tmp_path)


def test_monthly_yearly_and_exceptions(tmp_path):
    async def scenario(factory):
        service = PlannerService(factory)
        task = await service.create_task(USER, {
            "title": "Rent", "timezone": "UTC", "start_at": "2026-01-31T09:00:00Z"})
        await service.create_recurrence(USER, task["id"], {
            "rrule": "FREQ=MONTHLY;COUNT=3", "timezone": "UTC",
            "starts_at": "2026-01-31T09:00:00Z",
        })
        monthly = await service.occurrences(
            USER, task["id"], _dt("2026-01-01T00:00:00Z"), _dt("2026-12-31T00:00:00Z"))
        assert [i["starts_at"] for i in monthly["items"]] == [
            "2026-01-31T09:00:00Z", "2026-03-31T09:00:00Z", "2026-05-31T09:00:00Z"]

        task2 = await service.create_task(USER, {
            "title": "Leap", "timezone": "UTC", "start_at": "2024-02-29T10:00:00Z"})
        await service.create_recurrence(USER, task2["id"], {
            "rrule": "FREQ=YEARLY;COUNT=2", "timezone": "UTC",
            "starts_at": "2024-02-29T10:00:00Z",
        })
        yearly = await service.occurrences(
            USER, task2["id"], _dt("2024-01-01T00:00:00Z"), _dt("2032-12-31T00:00:00Z"))
        assert [i["starts_at"] for i in yearly["items"]] == [
            "2024-02-29T10:00:00Z", "2028-02-29T10:00:00Z"]

        task3 = await service.create_task(USER, {
            "title": "Gym", "timezone": "UTC", "start_at": "2026-01-01T08:00:00Z",
            "due_at": "2026-01-01T09:00:00Z"})
        rule = await service.create_recurrence(USER, task3["id"], {
            "rrule": "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=4", "timezone": "UTC",
            "starts_at": "2026-01-01T08:00:00Z",
        })
        # 2026-01-01 is Thursday: BYDAY starts Monday 2026-01-05.
        base = await service.occurrences(
            USER, task3["id"], _dt("2026-01-01T00:00:00Z"), _dt("2026-02-01T00:00:00Z"))
        starts = [i["starts_at"] for i in base["items"]]
        assert starts == ["2026-01-05T08:00:00Z", "2026-01-07T08:00:00Z",
                          "2026-01-12T08:00:00Z", "2026-01-14T08:00:00Z"]
        cancel = {"action": "cancel", "starts_at": starts[1]}
        reschedule = {"action": "reschedule", "starts_at": starts[2],
                      "new_start_at": "2026-01-13T10:00:00Z",
                      "new_due_at": "2026-01-13T11:00:00Z"}
        updated = await service.update_recurrence(USER, task3["id"], {
            "exceptions": [cancel, reschedule]}, expected_version=rule["version"])
        assert updated["version"] == 2
        after = await service.occurrences(
            USER, task3["id"], _dt("2026-01-01T00:00:00Z"), _dt("2026-02-01T00:00:00Z"))
        by_status = {i["status"]: i for i in after["items"]}
        assert by_status["cancelled"]["starts_at"] == starts[1]
        assert by_status["rescheduled"]["starts_at"] == "2026-01-13T10:00:00Z"
        assert by_status["rescheduled"]["ends_at"] == "2026-01-13T11:00:00Z"
        assert by_status["rescheduled"]["occurrence_id"] == base["items"][2]["occurrence_id"]
    _run(scenario, tmp_path)


def test_recurrence_crud_ownership_and_versioning(tmp_path):
    async def scenario(factory):
        service = PlannerService(factory)
        task = await service.create_task(USER, {
            "title": "Series", "timezone": "UTC", "start_at": "2026-01-01T08:00:00Z"})
        created = await service.create_recurrence(USER, task["id"], {
            "rrule": "FREQ=DAILY;COUNT=5", "timezone": "UTC",
            "starts_at": "2026-01-01T08:00:00Z"})
        with pytest.raises(ConflictAppError):
            await service.create_recurrence(USER, task["id"], {
                "rrule": "FREQ=DAILY", "timezone": "UTC",
                "starts_at": "2026-01-01T08:00:00Z"})
        with pytest.raises(NotFoundAppError):
            await service.get_recurrence(OTHER, task["id"])
        with pytest.raises(NotFoundAppError):
            await service.create_recurrence(OTHER, task["id"], {
                "rrule": "FREQ=DAILY", "timezone": "UTC",
                "starts_at": "2026-01-01T08:00:00Z"})
        with pytest.raises(PreconditionFailedError):
            await service.update_recurrence(USER, task["id"], {
                "rrule": "FREQ=WEEKLY"}, expected_version=99)
        updated = await service.update_recurrence(USER, task["id"], {
            "rrule": "FREQ=WEEKLY;COUNT=2"}, expected_version=created["version"])
        assert updated["rrule"] == "FREQ=WEEKLY;COUNT=2"
        agenda = await service.agenda(
            USER, _dt("2026-01-01T00:00:00Z"), _dt("2026-02-01T00:00:00Z"))
        assert len(agenda["occurrences"]) == 2
        with pytest.raises(PreconditionFailedError):
            await service.delete_recurrence(USER, task["id"], expected_version=1)
        await service.delete_recurrence(USER, task["id"], expected_version=2)
        with pytest.raises(NotFoundAppError):
            await service.get_recurrence(USER, task["id"])
    _run(scenario, tmp_path)


def test_read_only_agent_tools_are_registered_and_scoped(tmp_path):
    async def scenario(factory):
        from app.agent.planner_read_tools import (
            make_planner_tool_executors, planner_read_manifests)
        from app.agent.tool_registry import ToolRegistry

        registry = ToolRegistry()
        for manifest in planner_read_manifests():
            registry.register(manifest)
        service = PlannerService(factory)
        task = await service.create_task(USER, {
            "title": "Mine", "timezone": "UTC", "start_at": "2026-01-01T08:00:00Z"})
        executors = make_planner_tool_executors(service)
        out = await executors["planner.list_tasks"]({}, {"user_id": USER})
        assert [t["id"] for t in out["items"]] == [task["id"]]
        other = await executors["planner.list_tasks"]({}, {"user_id": OTHER})
        assert other["items"] == []
        agenda = await executors["planner.get_agenda"](
            {"from": "2026-01-01T00:00:00Z", "to": "2026-01-02T00:00:00Z"},
            {"user_id": USER})
        assert agenda["tasks"][0]["id"] == task["id"]
    _run(scenario, tmp_path)
