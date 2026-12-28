"""Independent durable scheduler service.

Schedules are fixed-interval UTC entries persisted in PostgreSQL. The
scheduler process never initializes FastAPI; it creates durable jobs and
outbox rows atomically, prevents overlap, skips missed slots after downtime
to avoid a backlog storm, and recovers stale jobs/outbox rows.
"""
from __future__ import annotations

import asyncio
import logging
import signal
import uuid
from dataclasses import dataclass
from datetime import datetime, timedelta

from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from app.core.config import Settings
from app.db.models.worker import ACTIVE_JOB_STATUSES, BackgroundJob, PeriodicScheduleState
from app.workers.jobs import (
    JobService,
    create_job_in_session,
    ensure_utc,
    job_snapshot,
    recover_jobs_in_session,
    utcnow,
)
from app.workers.routes import queue_for_job_type

logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class PeriodicJobDefinition:
    name: str
    job_type: str
    interval_seconds: int
    payload: dict
    overlap_policy: str = "skip"
    timezone: str = "UTC"
    enabled: bool = True


def default_periodic_job_definitions(settings: Settings) -> tuple[PeriodicJobDefinition, ...]:
    definitions: list[PeriodicJobDefinition] = []
    if settings.periodic_health_check_enabled:
        definitions.append(PeriodicJobDefinition(
            name="infrastructure.health_check",
            job_type="infrastructure.health_check",
            interval_seconds=settings.scheduler_interval_seconds,
            payload={"source": "scheduler"},
        ))
    return tuple(definitions)


def _is_postgres(session: AsyncSession) -> bool:
    bind = session.get_bind()
    return bool(bind is not None and bind.dialect.name == "postgresql")


def _advance_next_run(scheduled_for: datetime, interval_seconds: int, now: datetime) -> datetime:
    next_run = scheduled_for + timedelta(seconds=interval_seconds)
    if next_run <= now:
        periods = int((now - scheduled_for).total_seconds() // interval_seconds) + 1
        next_run = scheduled_for + timedelta(seconds=interval_seconds * periods)
    return next_run


class SchedulerService:
    def __init__(
        self,
        session_factory: async_sessionmaker[AsyncSession],
        settings: Settings,
        *,
        owner: str | None = None,
        definitions: tuple[PeriodicJobDefinition, ...] | None = None,
        now_fn=None,
    ) -> None:
        self._session_factory = session_factory
        self._settings = settings
        self._owner = owner or f"scheduler-{uuid.uuid4().hex[:12]}"
        self._definitions = definitions
        self._now_fn = now_fn or utcnow

    def _now(self) -> datetime:
        return ensure_utc(self._now_fn()) or utcnow()

    def _definitions_for_tick(self) -> tuple[PeriodicJobDefinition, ...]:
        if self._definitions is not None:
            return self._definitions
        return default_periodic_job_definitions(self._settings)

    async def ensure_schedules(self, now: datetime | None = None) -> None:
        now = ensure_utc(now) or self._now()
        for definition in self._definitions_for_tick():
            try:
                async with self._session_factory() as session:
                    async with session.begin():
                        existing = await session.get(PeriodicScheduleState, definition.name)
                        if existing is not None:
                            continue
                        session.add(PeriodicScheduleState(
                            name=definition.name,
                            job_type=definition.job_type,
                            interval_seconds=definition.interval_seconds,
                            timezone=definition.timezone,
                            payload=dict(definition.payload),
                            enabled=definition.enabled,
                            overlap_policy=definition.overlap_policy,
                            next_run_at=now,
                            last_status="never",
                            created_at=now,
                            updated_at=now,
                        ))
            except IntegrityError:
                continue

    async def _schedule_due_in_session(
        self,
        session: AsyncSession,
        now: datetime,
    ) -> list[dict]:
        stmt = (
            select(PeriodicScheduleState)
            .where(
                PeriodicScheduleState.enabled.is_(True),
                PeriodicScheduleState.next_run_at <= now,
            )
            .order_by(PeriodicScheduleState.next_run_at, PeriodicScheduleState.name)
        )
        if _is_postgres(session):
            stmt = stmt.with_for_update(skip_locked=True)
        schedules = list((await session.execute(stmt)).scalars())
        scheduled: list[dict] = []
        for schedule in schedules:
            lease_until = ensure_utc(schedule.lease_expires_at)
            if schedule.lease_owner and lease_until is not None and lease_until > now:
                continue
            scheduled_for = ensure_utc(schedule.next_run_at) or now
            interval = int(schedule.interval_seconds)
            if schedule.timezone != "UTC":
                raise ValueError("Only UTC periodic schedules are supported.")
            if schedule.overlap_policy == "skip" and schedule.last_job_id is not None:
                previous = await session.get(BackgroundJob, schedule.last_job_id)
                if previous is not None and previous.status in ACTIVE_JOB_STATUSES:
                    schedule.last_status = "skipped_overlap"
                    schedule.next_run_at = _advance_next_run(scheduled_for, interval, now)
                    schedule.updated_at = now
                    continue

            schedule.lease_owner = self._owner
            schedule.lease_expires_at = now + timedelta(seconds=self._settings.scheduler_lease_seconds)
            await session.flush()

            idempotency_key = (
                f"schedule:{schedule.name}:"
                f"{scheduled_for.strftime('%Y%m%dT%H%M%S.%fZ')}"
            )
            payload = dict(schedule.payload or {})
            payload.update({
                "schedule_name": schedule.name,
                "scheduled_for": scheduled_for.isoformat(),
            })
            job, created = await create_job_in_session(
                session, self._settings,
                job_type=schedule.job_type,
                payload=payload,
                queue=queue_for_job_type(schedule.job_type),
                idempotency_key=idempotency_key,
                available_at=now,
                correlation_id=idempotency_key[:100],
                schedule_name=schedule.name,
                scheduled_for=scheduled_for,
                now=now,
            )
            schedule.last_scheduled_at = scheduled_for
            schedule.last_job_id = job.id
            schedule.last_status = "scheduled"
            schedule.next_run_at = _advance_next_run(scheduled_for, interval, now)
            schedule.lease_owner = None
            schedule.lease_expires_at = None
            schedule.updated_at = now
            if created:
                snapshot = job_snapshot(job)
                snapshot["outbox_created"] = True
                scheduled.append(snapshot)
        await session.flush()
        return scheduled

    async def _schedule_connected_gmail_syncs(
        self,
        session: AsyncSession,
        now: datetime,
    ) -> list[dict]:
        if not self._settings.gmail_configured:
            return []
        from app.db.models.gmail import GmailConnection

        interval = max(60, int(self._settings.scheduler_interval_seconds))
        bucket = int(now.timestamp()) // interval
        conns = list(
            (await session.execute(
                select(GmailConnection).where(GmailConnection.status == "connected")
            )).scalars()
        )
        enqueued: list[dict] = []
        for conn in conns:
            key = f"schedule:gmail.sync:{conn.id}:{bucket}"
            job, created = await create_job_in_session(
                session,
                self._settings,
                job_type="gmail.sync",
                payload={"user_id": str(conn.user_id), "connection_id": str(conn.id)},
                user_id=conn.user_id,
                queue=queue_for_job_type("gmail.sync"),
                idempotency_key=key,
                available_at=now,
                correlation_id=key[:100],
                now=now,
            )
            if created:
                snap = job_snapshot(job)
                snap["outbox_created"] = True
                enqueued.append(snap)
        return enqueued

    async def tick(self, now: datetime | None = None) -> dict:
        now = ensure_utc(now) or self._now()
        await self.ensure_schedules(now)
        async with self._session_factory() as session:
            async with session.begin():
                recovery = await recover_jobs_in_session(session, self._settings, now=now)
                scheduled = await self._schedule_due_in_session(session, now)
                scheduled.extend(await self._schedule_connected_gmail_syncs(session, now))
        return {
            "owner": self._owner,
            "now": now.isoformat(),
            "stale_jobs": recovery["stale_jobs"],
            "ensured_outbox": recovery["ensured_outbox"],
            "scheduled_jobs": scheduled,
        }


def build_scheduler(settings: Settings, session_factory, *, owner: str | None = None, now_fn=None) -> SchedulerService:
    return SchedulerService(session_factory, settings, owner=owner, now_fn=now_fn)


async def run_scheduler_forever(
    settings: Settings,
    session_factory,
    dispatcher=None,
    *,
    owner: str | None = None,
    stop_event: asyncio.Event | None = None,
) -> None:
    scheduler = build_scheduler(settings, session_factory, owner=owner)
    stop = stop_event or asyncio.Event()
    while not stop.is_set():
        try:
            result = await scheduler.tick()
            logger.info(
                "scheduler_tick scheduled=%d stale=%d",
                len(result["scheduled_jobs"]), len(result["stale_jobs"]),
            )
            if dispatcher is not None:
                dispatch_result = await dispatcher.dispatch_once()
                logger.info(
                    "dispatcher_tick claimed=%d",
                    len(dispatch_result["dispatched"]),
                )
        except Exception as exc:  # noqa: BLE001 - long-running process boundary
            logger.error("scheduler_tick_failed type=%s", type(exc).__name__)
        try:
            await asyncio.wait_for(stop.wait(), timeout=settings.scheduler_poll_seconds)
        except asyncio.TimeoutError:
            pass


async def _run_cli(once: bool, owner: str | None, with_dispatch: bool) -> None:
    import json

    from app.core.logging import configure_logging
    from app.db.session import create_database_runtime
    from app.workers.celery_app import create_celery_app
    from app.workers.outbox import CeleryPublisher, OutboxDispatcher

    settings = Settings()
    settings.validate_for_worker_startup()
    configure_logging(settings.log_level)
    runtime = create_database_runtime(settings)
    dispatcher = None
    if with_dispatch:
        publisher = CeleryPublisher(create_celery_app(settings))
        dispatcher = OutboxDispatcher(runtime.session_factory, settings, publisher, worker_id=owner)
    try:
        if once:
            scheduler = build_scheduler(settings, runtime.session_factory, owner=owner)
            result = await scheduler.tick()
            if dispatcher is not None:
                result["dispatch"] = await dispatcher.dispatch_once()
            print(json.dumps(result, sort_keys=True))
        else:
            stop = asyncio.Event()
            loop = asyncio.get_running_loop()
            for sig in (signal.SIGINT, signal.SIGTERM):
                try:
                    loop.add_signal_handler(sig, stop.set)
                except (NotImplementedError, RuntimeError):
                    pass
            await run_scheduler_forever(
                settings, runtime.session_factory, dispatcher=dispatcher,
                owner=owner, stop_event=stop,
            )
    finally:
        await runtime.dispose()


def main(argv: list[str] | None = None) -> None:
    import argparse

    parser = argparse.ArgumentParser(description="Hamsafar durable scheduler")
    parser.add_argument("--once", action="store_true")
    parser.add_argument("--owner", default=None)
    parser.add_argument("--no-dispatch", action="store_true")
    args = parser.parse_args(argv)
    asyncio.run(_run_cli(args.once, args.owner, not args.no_dispatch))


if __name__ == "__main__":
    main()


__all__ = [
    "PeriodicJobDefinition",
    "SchedulerService",
    "build_scheduler",
    "default_periodic_job_definitions",
    "run_scheduler_forever",
]
