"""Real PostgreSQL 18 + Redis integration tests for Phase 5 worker infrastructure.

Skipped unless HAMSAFAR_TEST_POSTGRES_URL points at a disposable PostgreSQL
server. Redis tests additionally require HAMSAFAR_TEST_REDIS_URL; when
HAMSAFAR_REQUIRE_REDIS=1 a missing URL fails instead of skipping.
"""
from __future__ import annotations

import asyncio
import base64
import json
import os
import subprocess
import sys
import time
import uuid
from datetime import datetime, timedelta, timezone
from urllib.parse import urlparse

import pytest
from alembic import command
from alembic.config import Config
from sqlalchemy import create_engine, event, func, select, text
from sqlalchemy.engine import make_url
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

from app.core.config import Settings
from app.db.models.outbox import OutboxEvent
from app.db.models.worker import (
    BackgroundJob,
    JobAttempt,
    JobDeadLetter,
    PeriodicScheduleState,
)
from app.workers.celery_app import create_celery_app
from app.workers.dead_letters import DeadLetterService
from app.workers.errors import (
    DeadLetterStateError,
    IdempotencyConflictError,
    RetryableJobError,
    TerminalJobError,
)
from app.workers.health import collect_operational_health
from app.workers.infrastructure import build_default_registry
from app.workers.jobs import JobService
from app.workers.outbox import CeleryPublisher, OutboxDispatcher
from app.workers.redis_health import ping_redis
from app.workers.registry import JobRegistry
from app.workers.routes import INFRASTRUCTURE_QUEUE, TASK_EXECUTE_JOB
from app.workers.scheduler import PeriodicJobDefinition, SchedulerService
from app.workers.tasks.jobs import execute_job, run_job_task

UTC = timezone.utc
T0 = datetime(2026, 1, 1, 12, 0, tzinfo=UTC)


def _pg_base() -> str:
    raw = os.environ.get("HAMSAFAR_TEST_POSTGRES_URL")
    if not raw:
        if os.environ.get("HAMSAFAR_REQUIRE_POSTGRES") == "1":
            pytest.fail("HAMSAFAR_TEST_POSTGRES_URL is required in this job")
        pytest.skip("set HAMSAFAR_TEST_POSTGRES_URL to a throwaway PostgreSQL server")
    return raw


@pytest.fixture
def pg_env(monkeypatch):
    base = make_url(_pg_base()).set(drivername="postgresql+psycopg2")
    db_name = "hamsafar_worker_" + os.urandom(5).hex()
    admin = create_engine(base, isolation_level="AUTOCOMMIT")
    with admin.connect() as conn:
        conn.execute(text(f'CREATE DATABASE "{db_name}"'))
    sync_url = base.set(database=db_name)
    async_url = base.set(drivername="postgresql+asyncpg", database=db_name)
    previous = os.environ.get("ALEMBIC_DATABASE_URL")
    monkeypatch.setenv(
        "ALEMBIC_DATABASE_URL", async_url.render_as_string(hide_password=False),
    )
    cfg = Config("alembic.ini")
    cfg.set_main_option("script_location", "migrations")
    try:
        command.upgrade(cfg, "head")
        yield {"sync_url": sync_url, "async_url": async_url, "cfg": cfg}
    finally:
        if previous is None:
            os.environ.pop("ALEMBIC_DATABASE_URL", None)
        else:
            os.environ["ALEMBIC_DATABASE_URL"] = previous
        with admin.connect() as conn:
            conn.execute(text(f'DROP DATABASE IF EXISTS "{db_name}" WITH (FORCE)'))
        admin.dispose()


def _settings(async_url, **overrides) -> Settings:
    values = dict(
        environment="test",
        database_url=async_url.render_as_string(hide_password=False),
        worker_lease_seconds=120,
        worker_max_attempts=3,
        worker_retry_base_seconds=10,
        worker_retry_max_seconds=60,
        outbox_lease_seconds=30,
        outbox_max_attempts=3,
        outbox_retry_base_seconds=5,
        outbox_retry_max_seconds=60,
        outbox_batch_size=10,
        scheduler_interval_seconds=1800,
        scheduler_lease_seconds=60,
    )
    values.update(overrides)
    return Settings(**values)


class FakePublisher:
    def __init__(self) -> None:
        self.events: list[dict] = []
        self.fail_remaining = 0

    async def publish(self, outbound: dict) -> str:
        if self.fail_remaining > 0:
            self.fail_remaining -= 1
            raise ConnectionError("broker unavailable")
        self.events.append(outbound)
        return f"task-{outbound['id']}"


class Clock:
    def __init__(self, current: datetime = T0) -> None:
        self.current = current

    def __call__(self) -> datetime:
        return self.current

    def advance(self, seconds: float) -> None:
        self.current = self.current + timedelta(seconds=seconds)


async def _runtime(async_url):
    engine = create_async_engine(async_url, pool_size=10, max_overflow=10)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    return engine, factory


async def _all(factory, model):
    async with factory() as session:
        return list((await session.execute(select(model))).scalars())


def test_phase5_migration_downgrade_and_upgrade(pg_env):
    engine = create_engine(pg_env["sync_url"])
    try:
        with engine.connect() as conn:
            tables = set(conn.execute(text(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public'"
            )).scalars())
            assert {
                "periodic_schedules", "background_jobs", "job_attempts", "job_dead_letters",
            } <= tables
            columns = set(conn.execute(text(
                "SELECT column_name FROM information_schema.columns "
                "WHERE table_name = 'outbox_events'"
            )).scalars())
            assert {"locked_by", "lease_expires_at"} <= columns

        command.downgrade(pg_env["cfg"], "0008_contract_parity")
        with engine.connect() as conn:
            tables = set(conn.execute(text(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public'"
            )).scalars())
            assert "periodic_schedules" not in tables
            assert "background_jobs" not in tables
            assert "job_attempts" not in tables
            assert "job_dead_letters" not in tables
            columns = set(conn.execute(text(
                "SELECT column_name FROM information_schema.columns "
                "WHERE table_name = 'outbox_events'"
            )).scalars())
            assert "locked_by" not in columns
            assert "lease_expires_at" not in columns
            assert "status" in columns and "payload" in columns

        command.upgrade(pg_env["cfg"], "head")
        with engine.connect() as conn:
            assert conn.execute(text(
                "SELECT count(*) FROM information_schema.tables "
                "WHERE table_name IN ('periodic_schedules','background_jobs',"
                "'job_attempts','job_dead_letters')"
            )).scalar_one() == 4
    finally:
        engine.dispose()


def test_job_idempotency_atomicity_and_outbox_isolation(pg_env):
    async def scenario():
        engine, factory = await _runtime(pg_env["async_url"])
        clock = Clock()
        settings = _settings(pg_env["async_url"])
        try:
            service = JobService(factory, settings, now_fn=clock, rng=__import__("random").Random(1))

            job, created = await service.create_job(
                job_type="infrastructure.health_check",
                payload={"source": "test"},
                idempotency_key="same-key",
            )
            assert created is True
            assert job["status"] == "pending"
            assert job["queue"] == INFRASTRUCTURE_QUEUE

            duplicate, created_again = await service.create_job(
                job_type="infrastructure.health_check",
                payload={"source": "test"},
                idempotency_key="same-key",
            )
            assert created_again is False and duplicate["id"] == job["id"]
            with pytest.raises(IdempotencyConflictError):
                await service.create_job(
                    job_type="infrastructure.health_check",
                    payload={"source": "different"},
                    idempotency_key="same-key",
                )
            assert len(await _all(factory, BackgroundJob)) == 1
            assert len(await _all(factory, OutboxEvent)) == 1

            def fail_outbox(mapper, connection, target):
                raise RuntimeError("outbox insert failed")

            event.listen(OutboxEvent, "before_insert", fail_outbox)
            try:
                with pytest.raises(RuntimeError, match="outbox insert failed"):
                    await service.create_job(
                        job_type="infrastructure.health_check",
                        payload={"source": "rollback"},
                        idempotency_key="rollback-key",
                    )
            finally:
                event.remove(OutboxEvent, "before_insert", fail_outbox)
            assert len(await _all(factory, BackgroundJob)) == 1
            assert len(await _all(factory, OutboxEvent)) == 1

            async with factory() as session:
                async with session.begin():
                    session.add(OutboxEvent(
                        id=uuid.uuid4(),
                        aggregate_type="agent_run",
                        aggregate_id=uuid.uuid4(),
                        event_type="run.accepted",
                        payload={"run_id": str(uuid.uuid4())},
                        status="pending",
                        attempts=0,
                        available_at=clock.current,
                        created_at=clock.current,
                    ))

            publisher = FakePublisher()
            dispatcher = OutboxDispatcher(
                factory, settings, publisher, worker_id="dispatcher-1",
                now_fn=clock, rng=__import__("random").Random(2),
            )
            result = await dispatcher.dispatch_once(limit=10)
            dispatched = [item for item in result["dispatched"] if item["outcome"] == "published"]
            assert len(dispatched) == 1
            assert len(publisher.events) == 1
            assert publisher.events[0]["event_type"] == "job.requested"
            assert publisher.events[0]["payload"]["job_id"] == job["id"]

            outbox_rows = {row.event_type: row for row in await _all(factory, OutboxEvent)}
            assert outbox_rows["job.requested"].status == "published"
            assert outbox_rows["job.requested"].attempts == 1
            assert outbox_rows["job.requested"].locked_by is None
            assert outbox_rows["job.requested"].lease_expires_at is None
            assert outbox_rows["run.accepted"].status == "pending"
            assert outbox_rows["run.accepted"].attempts == 0
            assert (await service.get_job(job["id"]))["status"] == "queued"

            outcome = await service.execute_job(
                job["id"], registry=build_default_registry(factory), worker_id="worker-1",
            )
            assert outcome["outcome"] == "succeeded"
            loaded = await service.get_job(job["id"])
            assert loaded["status"] == "succeeded"
            assert loaded["result"] == {"database": "ok"}
            attempts = await _all(factory, JobAttempt)
            assert len(attempts) == 1 and attempts[0].outcome == "succeeded"
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_concurrent_job_and_outbox_claims_are_exclusive(pg_env):
    async def scenario():
        engine, factory = await _runtime(pg_env["async_url"])
        clock = Clock()
        settings = _settings(pg_env["async_url"])
        try:
            service = JobService(factory, settings, now_fn=clock)
            results = await asyncio.gather(
                service.create_job(
                    job_type="infrastructure.health_check",
                    payload={"source": "race"},
                    idempotency_key="concurrent-key",
                ),
                service.create_job(
                    job_type="infrastructure.health_check",
                    payload={"source": "race"},
                    idempotency_key="concurrent-key",
                ),
            )
            assert sorted(created for _, created in results) == [False, True]
            assert len({snapshot["id"] for snapshot, _ in results}) == 1
            assert len(await _all(factory, BackgroundJob)) == 1
            assert len(await _all(factory, OutboxEvent)) == 1

            job_id = results[0][0]["id"]
            claims = await asyncio.gather(
                service.claim_job(job_id, "worker-a"),
                service.claim_job(job_id, "worker-b"),
            )
            assert sum(claim is not None for claim in claims) == 1
            winner = next(claim for claim in claims if claim is not None)

            dispatchers = [
                OutboxDispatcher(
                    factory, settings, FakePublisher(), worker_id=f"dispatcher-{index}",
                    now_fn=clock,
                )
                for index in range(2)
            ]
            batches = await asyncio.gather(*[d.claim_batch(limit=10) for d in dispatchers])
            assert sum(len(batch) for batch in batches) == 1
            assert len(await _all(factory, JobAttempt)) == 1
            assert winner["attempt_count"] == 1
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_execution_retry_terminal_unknown_and_stale_recovery(pg_env):
    async def scenario():
        engine, factory = await _runtime(pg_env["async_url"])
        clock = Clock()
        settings = _settings(pg_env["async_url"])
        rng = __import__("random").Random(3)
        try:
            service = JobService(factory, settings, now_fn=clock, rng=rng)

            retry_job, _ = await service.create_job(
                job_type="test.retryable", payload={"x": 1}, idempotency_key="retry-1",
                max_attempts=2,
            )
            failures = {"remaining": 1}

            async def flaky(context):
                if failures["remaining"] > 0:
                    failures["remaining"] -= 1
                    raise RetryableJobError(safe_text="temporary failure")
                return {"ok": True, "attempt": context.attempt_no}

            registry = JobRegistry()
            registry.register("test.retryable", flaky)
            first = await service.execute_job(retry_job["id"], registry=registry, worker_id="w1")
            assert first["outcome"] == "retry_wait"
            waiting = await service.get_job(retry_job["id"])
            assert waiting["status"] == "retry_wait"
            assert waiting["attempt_count"] == 1
            assert waiting["last_error_code"] == "JOB_RETRYABLE_ERROR"
            retry_outbox = [
                row for row in await _all(factory, OutboxEvent)
                if row.aggregate_id == uuid.UUID(retry_job["id"])
            ]
            assert len(retry_outbox) == 2
            assert any(
                row.status == "pending" and row.available_at == clock.current + timedelta(seconds=10)
                for row in retry_outbox
            ) or any(
                row.status == "pending" and row.available_at > clock.current
                for row in retry_outbox
            )

            clock.advance(int(settings.worker_retry_max_seconds))
            second = await service.execute_job(retry_job["id"], registry=registry, worker_id="w1")
            assert second["outcome"] == "succeeded"
            finished = await service.get_job(retry_job["id"])
            assert finished["status"] == "succeeded"
            assert finished["result"] == {"ok": True, "attempt": 2}
            retry_attempts = [
                attempt for attempt in await _all(factory, JobAttempt)
                if attempt.job_id == uuid.UUID(retry_job["id"])
            ]
            assert [(a.attempt_no, a.outcome) for a in sorted(retry_attempts, key=lambda a: a.attempt_no)] == [
                (1, "failed"), (2, "succeeded"),
            ]

            terminal_job, _ = await service.create_job(
                job_type="test.terminal", payload={}, idempotency_key="terminal-1",
            )
            terminal_registry = JobRegistry()

            async def terminal_handler(context):
                raise TerminalJobError(safe_text="cannot continue")

            terminal_registry.register("test.terminal", terminal_handler)
            terminal_result = await service.execute_job(
                terminal_job["id"], registry=terminal_registry, worker_id="w1",
            )
            assert terminal_result["outcome"] == "dead_letter"
            assert (await service.get_job(terminal_job["id"]))["status"] == "dead_letter"
            letters = await _all(factory, JobDeadLetter)
            assert any(
                letter.job_id == uuid.UUID(terminal_job["id"])
                and letter.failure_code == "JOB_TERMINAL_ERROR"
                for letter in letters
            )

            unknown_job, _ = await service.create_job(
                job_type="unknown.type", payload={}, idempotency_key="unknown-1",
            )
            unknown_result = await service.execute_job(
                unknown_job["id"], registry=JobRegistry(), worker_id="w1",
            )
            assert unknown_result["outcome"] == "dead_letter"
            assert (await service.get_job(unknown_job["id"]))["last_error_code"] == "UNKNOWN_JOB_TYPE"

            key_err_job, _ = await service.create_job(
                job_type="test.keyerror", payload={}, idempotency_key="keyerror-1",
                max_attempts=2,
            )
            key_registry = JobRegistry()

            async def key_handler(context):
                raise KeyError("business key missing")

            key_registry.register("test.keyerror", key_handler)
            key_result = await service.execute_job(
                key_err_job["id"], registry=key_registry, worker_id="w1",
            )
            assert key_result["outcome"] == "retry_wait"
            assert (await service.get_job(key_err_job["id"]))["last_error_code"] == "JOB_EXECUTION_FAILED"

            stale_job, _ = await service.create_job(
                job_type="test.stale", payload={}, idempotency_key="stale-1", max_attempts=2,
            )
            claimed = await service.claim_job(stale_job["id"], "w-stale")
            assert claimed is not None and claimed["status"] == "running"
            clock.advance(settings.worker_lease_seconds + 1)
            recovered = await service.recover_stale_jobs()
            assert len(recovered["stale_jobs"]) == 1
            assert recovered["stale_jobs"][0]["outcome"] == "retry_wait"
            after_recovery = await service.get_job(stale_job["id"])
            assert after_recovery["status"] == "retry_wait"
            assert after_recovery["last_error_code"] == "WORKER_LEASE_EXPIRED"
            assert await service.complete_job(
                stale_job["id"], worker_id="w-stale", attempt_no=1, result={},
            ) is False

            assert await service.claim_job(stale_job["id"], "w-new") is not None
            clock.advance(settings.worker_lease_seconds + 1)
            exhausted = await service.recover_stale_jobs()
            assert exhausted["stale_jobs"][0]["outcome"] == "dead_letter"
            assert (await service.get_job(stale_job["id"]))["status"] == "dead_letter"
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_outbox_backoff_exhaustion_lease_recovery_dead_letter_ops(pg_env):
    async def scenario():
        engine, factory = await _runtime(pg_env["async_url"])
        clock = Clock()
        settings = _settings(pg_env["async_url"], outbox_max_attempts=2, worker_max_attempts=2)
        rng = __import__("random").Random(4)
        try:
            service = JobService(factory, settings, now_fn=clock, rng=rng)

            failing_job, _ = await service.create_job(
                job_type="infrastructure.health_check",
                payload={"source": "outage"},
                idempotency_key="outage-1",
            )
            publisher = FakePublisher()
            publisher.fail_remaining = 5
            dispatcher = OutboxDispatcher(
                factory, settings, publisher, worker_id="dispatcher-fail",
                now_fn=clock, rng=rng,
            )
            first = await dispatcher.dispatch_once()
            assert first["dispatched"][0]["outcome"] == "pending"
            rows = await _all(factory, OutboxEvent)
            assert rows[0].status == "pending" and rows[0].attempts == 1
            assert rows[0].last_error_code == "OUTBOX_PUBLISH_FAILED"
            assert rows[0].available_at > clock.current
            assert (await service.get_job(failing_job["id"]))["status"] == "pending"

            clock.advance(settings.outbox_retry_max_seconds + 1)
            second = await dispatcher.dispatch_once()
            assert second["dispatched"][0]["outcome"] == "failed"
            rows = await _all(factory, OutboxEvent)
            assert rows[0].status == "failed" and rows[0].attempts == 2
            assert (await service.get_job(failing_job["id"]))["status"] == "dead_letter"
            letters = await _all(factory, JobDeadLetter)
            assert len(letters) == 1
            assert letters[0].failure_code == "OUTBOX_RETRY_EXHAUSTED"
            assert letters[0].outbox_event_id == rows[0].id

            dead_letters = DeadLetterService(factory, settings, now_fn=clock)
            listed = await dead_letters.list_dead_letters()
            assert len(listed) == 1 and listed[0]["status"] == "open"
            reprocessed = await dead_letters.reprocess(letters[0].id, actor="operator-1")
            assert reprocessed["id"] == failing_job["id"]
            assert reprocessed["idempotency_key"] == "outage-1"
            assert reprocessed["status"] == "pending"
            assert reprocessed["max_attempts"] > reprocessed["attempt_count"]
            with pytest.raises(DeadLetterStateError):
                await dead_letters.reprocess(letters[0].id, actor="operator-2")
            all_letters = await _all(factory, JobDeadLetter)
            assert all_letters[0].status == "reprocessed"
            assert all_letters[0].reprocess_count == 1
            pending_events = [
                row for row in await _all(factory, OutboxEvent)
                if row.aggregate_id == uuid.UUID(failing_job["id"]) and row.status == "pending"
            ]
            assert len(pending_events) == 1

            lease_job, _ = await service.create_job(
                job_type="infrastructure.health_check", payload={"source": "lease"},
                idempotency_key="lease-1",
            )
            event_row = next(
                row for row in await _all(factory, OutboxEvent)
                if row.aggregate_id == uuid.UUID(lease_job["id"])
            )
            d1 = OutboxDispatcher(
                factory, settings, FakePublisher(), worker_id="dispatcher-1",
                now_fn=clock, rng=rng,
            )
            claims = await d1.claim_batch(limit=10)
            claim = next(c for c in claims if c.id == event_row.id)
            persisted = next(
                row for row in await _all(factory, OutboxEvent) if row.id == claim.id
            )
            assert persisted.status == "processing"
            assert persisted.locked_by == "dispatcher-1"
            assert persisted.lease_expires_at == clock.current + timedelta(
                seconds=settings.outbox_lease_seconds,
            )
            clock.advance(settings.outbox_lease_seconds + 1)
            d2_publisher = FakePublisher()
            d2 = OutboxDispatcher(
                factory, settings, d2_publisher, worker_id="dispatcher-2",
                now_fn=clock, rng=rng,
            )
            recovered_seen = await d2.recover_expired()
            assert any(
                item["event_id"] == str(claim.id) and item["outcome"] == "pending"
                for item in recovered_seen
            )
            assert await d1.record_success(claim.id) is False
            reclaim = await d2.claim_batch(limit=10)
            reclaimed = next(c for c in reclaim if c.id == claim.id)
            assert reclaimed.attempts == 2
            assert await d2.record_success(claim.id) is True
            assert (await service.get_job(lease_job["id"]))["status"] == "queued"

            discard_job, _ = await service.create_job(
                job_type="infrastructure.health_check", payload={"source": "discard"},
                idempotency_key="discard-1",
            )
            discard_result = await service.execute_job(
                discard_job["id"], registry=JobRegistry(), worker_id="w1",
            )
            assert discard_result["outcome"] == "dead_letter"
            discard_letter = next(
                letter for letter in await _all(factory, JobDeadLetter)
                if letter.job_id == uuid.UUID(discard_job["id"])
            )
            discarded = await dead_letters.discard(discard_letter.id, actor="operator-3")
            assert discarded["status"] == "discarded"
            with pytest.raises(DeadLetterStateError):
                await dead_letters.reprocess(discard_letter.id, actor="operator-4")
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_scheduler_fixed_interval_overlap_missed_slots_and_health(pg_env):
    async def scenario():
        engine, factory = await _runtime(pg_env["async_url"])
        clock = Clock()
        settings = _settings(pg_env["async_url"])
        try:
            scheduler = SchedulerService(
                factory, settings, owner="scheduler-1", now_fn=clock,
            )
            service = JobService(factory, settings, now_fn=clock)
            first_tick = await scheduler.tick(now=clock.current)
            assert len(first_tick["scheduled_jobs"]) == 1
            schedules = await _all(factory, PeriodicScheduleState)
            assert len(schedules) == 1
            schedule = schedules[0]
            assert schedule.name == "infrastructure.health_check"
            assert schedule.interval_seconds == 1800
            assert schedule.timezone == "UTC"
            assert schedule.next_run_at == T0 + timedelta(seconds=1800)
            assert schedule.last_status == "scheduled"
            jobs = await _all(factory, BackgroundJob)
            assert len(jobs) == 1
            job = jobs[0]
            assert job.schedule_name == schedule.name
            assert job.scheduled_for == T0
            assert job.idempotency_key.startswith("schedule:infrastructure.health_check:")
            assert job.queue == INFRASTRUCTURE_QUEUE
            outbox = await _all(factory, OutboxEvent)
            assert len(outbox) == 1 and outbox[0].event_type == "job.requested"

            again = await scheduler.tick(now=clock.current)
            assert again["scheduled_jobs"] == []
            assert len(await _all(factory, BackgroundJob)) == 1
            assert len(await _all(factory, OutboxEvent)) == 1

            dispatcher = OutboxDispatcher(
                factory, settings, FakePublisher(), worker_id="dispatcher",
                now_fn=clock,
            )
            await dispatcher.dispatch_once()
            async with factory() as session:
                schedule = await session.get(PeriodicScheduleState, schedule.name)
                assert schedule.last_status == "queued"
            await service.execute_job(
                str(job.id), registry=build_default_registry(factory), worker_id="worker-1",
            )
            async with factory() as session:
                schedule = await session.get(PeriodicScheduleState, schedule.name)
                assert schedule.last_status == "succeeded"
                assert schedule.last_run_at == clock.current
                assert schedule.last_completed_at == clock.current

            clock.advance(1800)
            second_tick = await scheduler.tick(now=clock.current)
            assert len(second_tick["scheduled_jobs"]) == 1
            assert len(await _all(factory, BackgroundJob)) == 2
            second_job = sorted(await _all(factory, BackgroundJob), key=lambda j: j.scheduled_for)[1]
            assert second_job.scheduled_for == T0 + timedelta(seconds=1800)

            clock.advance(1800)
            overlap_tick = await scheduler.tick(now=clock.current)
            assert overlap_tick["scheduled_jobs"] == []
            assert len(await _all(factory, BackgroundJob)) == 2
            async with factory() as session:
                schedule = await session.get(PeriodicScheduleState, schedule.name)
                assert schedule.last_status == "skipped_overlap"
                assert schedule.next_run_at == T0 + timedelta(seconds=5400)

            await service.execute_job(
                str(second_job.id), registry=build_default_registry(factory), worker_id="worker-2",
            )
            clock.advance(3 * 1800 + 123)
            missed_tick = await scheduler.tick(now=clock.current)
            assert len(missed_tick["scheduled_jobs"]) == 1
            all_jobs = sorted(await _all(factory, BackgroundJob), key=lambda j: j.scheduled_for)
            assert len(all_jobs) == 3
            assert all_jobs[-1].scheduled_for == T0 + timedelta(seconds=5400)
            async with factory() as session:
                schedule = await session.get(PeriodicScheduleState, schedule.name)
                assert schedule.next_run_at > clock.current
                assert (schedule.next_run_at - T0).total_seconds() % 1800 == 0

            custom = SchedulerService(
                factory, settings, owner="scheduler-2", now_fn=clock,
                definitions=(
                    PeriodicJobDefinition(
                        name="custom.health", job_type="infrastructure.health_check",
                        interval_seconds=900, payload={"source": "custom"},
                    ),
                ),
            )
            await custom.ensure_schedules(clock.current)
            await custom.tick(now=clock.current)
            schedule_rows = await _all(factory, PeriodicScheduleState)
            custom_row = next(row for row in schedule_rows if row.name == "custom.health")
            assert custom_row.interval_seconds == 900

            async with factory() as session:
                health = await collect_operational_health(
                    session, now=clock.current + timedelta(seconds=45),
                )
            assert health["outbox"]["counts"]["published"] >= 1
            assert health["jobs"]["counts"]["succeeded"] >= 2
            assert health["dead_letters_open"] == 0
            schedule_names = {item["name"] for item in health["periodic_schedules"]}
            assert {"infrastructure.health_check", "custom.health"} <= schedule_names
            assert health["outbox"]["oldest_backlog_age_seconds"] is not None
            serialized = json.dumps(health)
            assert "payload" not in serialized
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_real_redis_celery_publish_task_body_and_worker_entrypoint(pg_env):
    raw = os.environ.get("HAMSAFAR_TEST_REDIS_URL")
    if not raw:
        if os.environ.get("HAMSAFAR_REQUIRE_REDIS") == "1":
            pytest.fail("HAMSAFAR_TEST_REDIS_URL is required in this job")
        pytest.skip("set HAMSAFAR_TEST_REDIS_URL to a disposable Redis server")
    parsed = urlparse(raw)
    redis_url = f"{parsed.scheme}://{parsed.netloc}/15"

    async def scenario():
        import redis.asyncio as aioredis

        engine, factory = await _runtime(pg_env["async_url"])
        clock = Clock()
        settings = _settings(pg_env["async_url"], redis_url=redis_url)
        redis_client = aioredis.from_url(redis_url, decode_responses=True)
        try:
            await redis_client.flushdb()
            assert await ping_redis(settings) is True
            bad_settings = Settings(
                environment="test",
                database_url=settings.database_url,
                redis_url=f"{parsed.scheme}://{parsed.netloc}/15",
                redis_health_timeout_seconds=0.2,
            )
            assert await ping_redis(bad_settings) is True
            unreachable = Settings(
                environment="test",
                database_url=settings.database_url,
                redis_url="redis://127.0.0.1:1/0",
                redis_health_timeout_seconds=0.2,
            )
            assert await ping_redis(unreachable) is False

            celery_app = create_celery_app(settings)
            conf = celery_app.conf
            assert conf.broker_url == redis_url
            assert conf.task_serializer == "json"
            assert conf.accept_content == ["json"]
            assert conf.task_acks_late is True
            assert conf.task_reject_on_worker_lost is True
            assert conf.worker_prefetch_multiplier == 1
            assert conf.timezone == "UTC" and conf.enable_utc is True
            assert conf.task_ignore_result is True
            assert execute_job.name == TASK_EXECUTE_JOB

            service = JobService(factory, settings, now_fn=clock)
            job, created = await service.create_job(
                job_type="infrastructure.health_check",
                payload={"source": "redis-test"},
                idempotency_key="redis-1",
            )
            assert created is True
            dispatcher = OutboxDispatcher(
                factory, settings, CeleryPublisher(celery_app),
                worker_id="redis-dispatcher", now_fn=clock,
            )
            result = await dispatcher.dispatch_once()
            assert result["dispatched"][0]["outcome"] == "published"
            assert (await service.get_job(job["id"]))["status"] == "queued"

            raw_messages = await redis_client.lrange(INFRASTRUCTURE_QUEUE, 0, -1)
            assert len(raw_messages) == 1
            message = json.loads(raw_messages[0])
            assert message["headers"]["task"] == TASK_EXECUTE_JOB
            assert message["properties"]["delivery_info"]["routing_key"] == INFRASTRUCTURE_QUEUE
            body = base64.b64decode(message["body"]).decode("utf-8")
            parsed_body = json.loads(body)
            assert parsed_body[0] == [job["id"]]

            child_env = dict(os.environ)
            child_env["DATABASE_URL"] = settings.database_url
            child_env["REDIS_URL"] = redis_url
            child_env["HAMSAFAR_ENV"] = "test"
            child_env["HAMSAFAR_WORKER_LEASE_SECONDS"] = "30"
            child_env["HAMSAFAR_WORKER_MAX_ATTEMPTS"] = "2"
            worker_process = subprocess.Popen(
                [
                    sys.executable, "-m", "app.workers.worker",
                    "--pool=solo", "-Q", INFRASTRUCTURE_QUEUE,
                    "--loglevel=WARNING",
                ],
                cwd=os.getcwd(),
                env=child_env,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
            )
            try:
                deadline = time.monotonic() + 30
                loaded = None
                while time.monotonic() < deadline:
                    loaded = await service.get_job(job["id"])
                    if loaded["status"] == "succeeded":
                        break
                    if worker_process.poll() is not None:
                        output = worker_process.stdout.read() if worker_process.stdout else ""
                        pytest.fail(f"worker exited early ({worker_process.returncode}): {output[-2000:]}")
                    await asyncio.sleep(0.2)
                else:
                    output = ""
                    pytest.fail(
                        f"worker did not finish job; status={loaded and loaded['status']} "
                        f"output={output[-2000:]}"
                    )
                assert loaded["result"] == {"database": "ok"}
            finally:
                if worker_process.poll() is None:
                    worker_process.terminate()
                    try:
                        worker_process.wait(timeout=10)
                    except subprocess.TimeoutExpired:
                        worker_process.kill()
                        worker_process.wait(timeout=5)
                if worker_process.stdout:
                    worker_process.stdout.close()
            await redis_client.delete(INFRASTRUCTURE_QUEUE)

            direct_job, _ = await service.create_job(
                job_type="infrastructure.health_check",
                payload={"source": "direct-entrypoint"},
                idempotency_key="direct-1",
            )
            direct_result = await run_job_task(
                direct_job["id"], settings=settings, worker_id="celery-test-worker",
            )
            assert direct_result["outcome"] == "succeeded"
            assert (await service.get_job(direct_job["id"]))["result"] == {"database": "ok"}
        finally:
            try:
                await redis_client.flushdb()
            finally:
                await redis_client.aclose()
                await engine.dispose()

    asyncio.run(scenario())
