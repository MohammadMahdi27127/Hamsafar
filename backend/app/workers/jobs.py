"""Durable job lifecycle service backed by PostgreSQL.

The service owns job creation/idempotency, execution leasing, attempt
persistence, bounded retries, dead-letter transitions, and stale-worker
recovery. It contains no FastAPI or transport-specific logic.
"""
from __future__ import annotations

import asyncio
import json
import logging
import random
import uuid
from datetime import datetime, timedelta, timezone
from typing import Any

from sqlalchemy import or_, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from app.core.config import Settings
from app.db.models.outbox import OutboxEvent
from app.db.models.worker import (
    ACTIVE_JOB_STATUSES,
    BackgroundJob,
    JobAttempt,
    JobDeadLetter,
    PeriodicScheduleState,
)
from app.workers.backoff import exponential_backoff_seconds
from app.workers.errors import (
    IdempotencyConflictError,
    RetryableJobError,
    TerminalJobError,
    WorkerError,
    safe_message,
)
from app.workers.registry import JobContext, JobRegistry
from app.workers.routes import queue_for_job_type

logger = logging.getLogger(__name__)
UTC = timezone.utc
JOB_OUTBOX_EVENT = "job.requested"
JOB_AGGREGATE_TYPE = "background_job"


def utcnow() -> datetime:
    return datetime.now(UTC)


def ensure_utc(value: datetime | None) -> datetime | None:
    if value is None:
        return None
    if value.tzinfo is None:
        return value.replace(tzinfo=UTC)
    return value.astimezone(UTC)


def _is_postgres(session: AsyncSession) -> bool:
    bind = session.get_bind()
    return bool(bind is not None and bind.dialect.name == "postgresql")


def _parse_uuid(value: str | uuid.UUID | None) -> uuid.UUID | None:
    if value is None:
        return None
    if isinstance(value, uuid.UUID):
        return value
    try:
        return uuid.UUID(str(value))
    except (ValueError, AttributeError, TypeError):
        return None


def job_snapshot(job: BackgroundJob, *, include_payload: bool = False) -> dict[str, Any]:
    snapshot: dict[str, Any] = {
        "id": str(job.id),
        "job_type": job.job_type,
        "queue": job.queue,
        "status": job.status,
        "idempotency_key": job.idempotency_key,
        "max_attempts": job.max_attempts,
        "attempt_count": job.attempt_count,
        "available_at": ensure_utc(job.available_at).isoformat() if job.available_at else None,
        "started_at": ensure_utc(job.started_at).isoformat() if job.started_at else None,
        "finished_at": ensure_utc(job.finished_at).isoformat() if job.finished_at else None,
        "last_error_code": job.last_error_code,
        "last_error_message": job.last_error_message,
        "result": dict(job.result) if isinstance(job.result, dict) else None,
        "correlation_id": job.correlation_id,
        "schedule_name": job.schedule_name,
        "scheduled_for": ensure_utc(job.scheduled_for).isoformat() if job.scheduled_for else None,
        "created_at": ensure_utc(job.created_at).isoformat() if job.created_at else None,
        "updated_at": ensure_utc(job.updated_at).isoformat() if job.updated_at else None,
    }
    if include_payload:
        snapshot["user_id"] = str(job.user_id) if job.user_id else None
        snapshot["payload"] = dict(job.payload or {})
    return snapshot


def add_job_requested_outbox(
    session: AsyncSession,
    job: BackgroundJob,
    *,
    available_at: datetime,
    now: datetime,
) -> OutboxEvent:
    event = OutboxEvent(
        id=uuid.uuid4(),
        user_id=job.user_id,
        aggregate_type=JOB_AGGREGATE_TYPE,
        aggregate_id=job.id,
        event_type=JOB_OUTBOX_EVENT,
        payload={"job_id": str(job.id), "job_type": job.job_type, "queue": job.queue},
        status="pending",
        attempts=0,
        available_at=available_at,
        created_at=now,
    )
    session.add(event)
    return event


async def create_job_in_session(
    session: AsyncSession,
    settings: Settings,
    *,
    job_type: str,
    payload: dict[str, Any] | None = None,
    user_id: str | uuid.UUID | None = None,
    queue: str | None = None,
    idempotency_key: str | None = None,
    max_attempts: int | None = None,
    available_at: datetime | None = None,
    correlation_id: str | None = None,
    schedule_name: str | None = None,
    scheduled_for: datetime | None = None,
    now: datetime | None = None,
    enqueue_outbox: bool = True,
) -> tuple[BackgroundJob, bool]:
    now = ensure_utc(now) or utcnow()
    available = ensure_utc(available_at) or now
    payload_dict = dict(payload or {})
    if idempotency_key:
        existing = (await session.execute(
            select(BackgroundJob).where(
                BackgroundJob.job_type == job_type,
                BackgroundJob.idempotency_key == idempotency_key,
            )
        )).scalar_one_or_none()
        if existing is not None:
            if dict(existing.payload or {}) != payload_dict:
                raise IdempotencyConflictError(
                    "Idempotency key was reused with a different job payload."
                )
            return existing, False

    job_id = uuid.uuid4()
    job = BackgroundJob(
        id=job_id,
        user_id=_parse_uuid(user_id),
        job_type=job_type,
        queue=queue or queue_for_job_type(job_type),
        payload=payload_dict,
        status="pending",
        idempotency_key=idempotency_key,
        max_attempts=int(max_attempts or settings.worker_max_attempts),
        attempt_count=0,
        available_at=available,
        correlation_id=correlation_id,
        schedule_name=schedule_name,
        scheduled_for=ensure_utc(scheduled_for),
        created_at=now,
        updated_at=now,
    )
    session.add(job)
    await session.flush()
    if enqueue_outbox:
        add_job_requested_outbox(session, job, available_at=available, now=now)
    return job, True


async def _update_schedule_status(
    session: AsyncSession,
    job: BackgroundJob,
    *,
    status: str,
    now: datetime,
    completed: bool = False,
) -> None:
    if not job.schedule_name:
        return
    schedule = await session.get(PeriodicScheduleState, job.schedule_name)
    if schedule is None:
        return
    schedule.last_status = status
    schedule.updated_at = now
    if status == "running":
        schedule.last_run_at = now
    if completed:
        schedule.last_completed_at = now


async def _update_attempt(
    session: AsyncSession,
    job: BackgroundJob,
    *,
    attempt_no: int,
    outcome: str,
    finished_at: datetime,
    error_code: str | None = None,
    error_message: str | None = None,
) -> None:
    attempt = (await session.execute(
        select(JobAttempt).where(
            JobAttempt.job_id == job.id,
            JobAttempt.attempt_no == attempt_no,
        )
    )).scalar_one_or_none()
    if attempt is None:
        return
    attempt.outcome = outcome
    attempt.finished_at = finished_at
    attempt.error_code = error_code
    attempt.error_message = safe_message(error_message) if error_message else None


async def _ensure_open_dead_letter(
    session: AsyncSession,
    job: BackgroundJob,
    *,
    failure_code: str,
    failure_message: str | None,
    now: datetime,
    outbox_event_id: uuid.UUID | None = None,
    attempts: int | None = None,
) -> JobDeadLetter:
    existing = (await session.execute(
        select(JobDeadLetter).where(
            JobDeadLetter.job_id == job.id,
            JobDeadLetter.status == "open",
        )
    )).scalar_one_or_none()
    if existing is not None:
        existing.failure_code = failure_code
        existing.failure_message = safe_message(failure_message) if failure_message else None
        existing.attempts = attempts if attempts is not None else job.attempt_count
        return existing
    letter = JobDeadLetter(
        id=uuid.uuid4(),
        job_id=job.id,
        job_type=job.job_type,
        queue=job.queue,
        correlation_id=job.correlation_id,
        outbox_event_id=outbox_event_id,
        failure_code=failure_code,
        failure_message=safe_message(failure_message) if failure_message else None,
        attempts=attempts if attempts is not None else job.attempt_count,
        status="open",
        dead_lettered_at=now,
        created_at=now,
    )
    session.add(letter)
    return letter


async def _fail_locked_job(
    session: AsyncSession,
    settings: Settings,
    job: BackgroundJob,
    *,
    attempt_no: int,
    error_code: str,
    error_message: str | None,
    retryable: bool,
    now: datetime,
    rng: random.Random | None = None,
    attempt_outcome: str = "failed",
    create_retry_outbox: bool = True,
) -> dict[str, Any]:
    await _update_attempt(
        session, job, attempt_no=attempt_no, outcome=attempt_outcome,
        finished_at=now, error_code=error_code, error_message=error_message,
    )
    safe_text = safe_message(error_message) if error_message else None
    if retryable and job.attempt_count < job.max_attempts:
        delay = exponential_backoff_seconds(
            job.attempt_count,
            base_seconds=settings.worker_retry_base_seconds,
            max_seconds=settings.worker_retry_max_seconds,
            rng=rng,
        )
        retry_at = now + timedelta(seconds=delay)
        job.status = "retry_wait"
        job.available_at = retry_at
        job.lease_owner = None
        job.lease_expires_at = None
        job.last_error_code = error_code
        job.last_error_message = safe_text
        job.updated_at = now
        await _update_schedule_status(session, job, status="retry_wait", now=now)
        if create_retry_outbox:
            add_job_requested_outbox(session, job, available_at=retry_at, now=now)
        await session.flush()
        return {
            "job_id": str(job.id),
            "outcome": "retry_wait",
            "attempt_no": attempt_no,
            "delay_seconds": delay,
            "available_at": retry_at.isoformat(),
        }

    job.status = "dead_letter"
    job.finished_at = now
    job.lease_owner = None
    job.lease_expires_at = None
    job.last_error_code = error_code
    job.last_error_message = safe_text
    job.updated_at = now
    await _update_schedule_status(session, job, status="dead_letter", now=now, completed=True)
    letter = await _ensure_open_dead_letter(
        session, job, failure_code=error_code, failure_message=safe_text, now=now,
    )
    await session.flush()
    return {
        "job_id": str(job.id),
        "outcome": "dead_letter",
        "attempt_no": attempt_no,
        "dead_letter_id": str(letter.id),
        "failure_code": error_code,
    }


async def mark_job_dead_letter_locked(
    session: AsyncSession,
    job: BackgroundJob,
    *,
    failure_code: str,
    failure_message: str | None,
    now: datetime,
    outbox_event_id: uuid.UUID | None = None,
    attempts: int | None = None,
) -> JobDeadLetter:
    safe_text = safe_message(failure_message) if failure_message else None
    job.status = "dead_letter"
    job.finished_at = now
    job.lease_owner = None
    job.lease_expires_at = None
    job.last_error_code = failure_code
    job.last_error_message = safe_text
    job.updated_at = now
    await _update_schedule_status(session, job, status="dead_letter", now=now, completed=True)
    return await _ensure_open_dead_letter(
        session, job, failure_code=failure_code, failure_message=safe_text,
        now=now, outbox_event_id=outbox_event_id, attempts=attempts,
    )


async def _recover_running_job_locked(
    session: AsyncSession,
    settings: Settings,
    job: BackgroundJob,
    *,
    now: datetime,
    rng: random.Random | None = None,
) -> dict[str, Any]:
    error_code = "WORKER_LEASE_EXPIRED"
    error_message = "Worker lease expired before completion."
    await _update_attempt(
        session, job, attempt_no=job.attempt_count, outcome="failed",
        finished_at=now, error_code=error_code, error_message=error_message,
    )
    job.lease_owner = None
    job.lease_expires_at = None
    if job.attempt_count >= job.max_attempts:
        job.status = "dead_letter"
        job.finished_at = now
        job.last_error_code = error_code
        job.last_error_message = error_message
        job.updated_at = now
        await _update_schedule_status(session, job, status="dead_letter", now=now, completed=True)
        letter = await _ensure_open_dead_letter(
            session, job, failure_code=error_code, failure_message=error_message, now=now,
        )
        return {"job_id": str(job.id), "outcome": "dead_letter", "dead_letter_id": str(letter.id)}
    job.status = "retry_wait"
    job.available_at = now
    job.last_error_code = error_code
    job.last_error_message = error_message
    job.updated_at = now
    await _update_schedule_status(session, job, status="retry_wait", now=now)
    add_job_requested_outbox(session, job, available_at=now, now=now)
    return {"job_id": str(job.id), "outcome": "retry_wait"}


async def recover_jobs_in_session(
    session: AsyncSession,
    settings: Settings,
    *,
    now: datetime,
    rng: random.Random | None = None,
) -> dict[str, list[dict[str, Any]]]:
    stale_stmt = select(BackgroundJob).where(BackgroundJob.status == "running")
    if _is_postgres(session):
        stale_stmt = stale_stmt.with_for_update(skip_locked=True)
    running = list((await session.execute(stale_stmt)).scalars())
    recovered_stale: list[dict[str, Any]] = []
    for job in running:
        lease = ensure_utc(job.lease_expires_at)
        if lease is not None and lease > now:
            continue
        recovered_stale.append(
            await _recover_running_job_locked(session, settings, job, now=now, rng=rng)
        )

    due_stmt = select(BackgroundJob).where(
        BackgroundJob.status.in_(("pending", "retry_wait")),
        BackgroundJob.available_at <= now,
    )
    if _is_postgres(session):
        due_stmt = due_stmt.with_for_update(skip_locked=True)
    due_jobs = list((await session.execute(due_stmt)).scalars())
    ensured: list[dict[str, Any]] = []
    for job in due_jobs:
        existing = (await session.execute(
            select(OutboxEvent.id).where(
                OutboxEvent.aggregate_type == JOB_AGGREGATE_TYPE,
                OutboxEvent.aggregate_id == job.id,
                OutboxEvent.event_type == JOB_OUTBOX_EVENT,
                OutboxEvent.status.in_(("pending", "processing")),
            ).limit(1)
        )).scalar_one_or_none()
        if existing is not None:
            continue
        event = add_job_requested_outbox(session, job, available_at=now, now=now)
        ensured.append({"job_id": str(job.id), "outbox_event_id": str(event.id)})
    await session.flush()
    return {"stale_jobs": recovered_stale, "ensured_outbox": ensured}


class JobService:
    def __init__(
        self,
        session_factory: async_sessionmaker[AsyncSession],
        settings: Settings,
        *,
        now_fn=None,
        rng: random.Random | None = None,
    ) -> None:
        self._session_factory = session_factory
        self._settings = settings
        self._now_fn = now_fn or utcnow
        self._rng = rng

    def _now(self) -> datetime:
        return ensure_utc(self._now_fn()) or utcnow()

    async def create_job(
        self,
        *,
        job_type: str,
        payload: dict[str, Any] | None = None,
        user_id: str | uuid.UUID | None = None,
        queue: str | None = None,
        idempotency_key: str | None = None,
        max_attempts: int | None = None,
        available_at: datetime | None = None,
        correlation_id: str | None = None,
        schedule_name: str | None = None,
        scheduled_for: datetime | None = None,
        enqueue_outbox: bool = True,
    ) -> tuple[dict[str, Any], bool]:
        now = self._now()
        try:
            async with self._session_factory() as session:
                async with session.begin():
                    job, created = await create_job_in_session(
                        session, self._settings,
                        job_type=job_type, payload=payload, user_id=user_id, queue=queue,
                        idempotency_key=idempotency_key, max_attempts=max_attempts,
                        available_at=available_at, correlation_id=correlation_id,
                        schedule_name=schedule_name, scheduled_for=scheduled_for,
                        now=now, enqueue_outbox=enqueue_outbox,
                    )
                    return job_snapshot(job), created
        except IntegrityError:
            if not idempotency_key:
                raise
            async with self._session_factory() as session:
                existing = (await session.execute(
                    select(BackgroundJob).where(
                        BackgroundJob.job_type == job_type,
                        BackgroundJob.idempotency_key == idempotency_key,
                    )
                )).scalar_one_or_none()
                if existing is None:
                    raise
                if dict(existing.payload or {}) != dict(payload or {}):
                    raise IdempotencyConflictError(
                        "Idempotency key was reused with a different job payload."
                    )
                return job_snapshot(existing), False

    async def get_job(self, job_id: str | uuid.UUID) -> dict[str, Any] | None:
        parsed = _parse_uuid(job_id)
        if parsed is None:
            return None
        async with self._session_factory() as session:
            job = await session.get(BackgroundJob, parsed)
            return job_snapshot(job, include_payload=True) if job else None

    async def claim_job(self, job_id: str | uuid.UUID, worker_id: str) -> dict[str, Any] | None:
        parsed = _parse_uuid(job_id)
        if parsed is None:
            return None
        now = self._now()
        lease = self._settings.worker_lease_seconds
        async with self._session_factory() as session:
            async with session.begin():
                stmt = select(BackgroundJob).where(BackgroundJob.id == parsed)
                if _is_postgres(session):
                    stmt = stmt.with_for_update(skip_locked=True)
                job = (await session.execute(stmt)).scalar_one_or_none()
                if job is None:
                    return None
                if job.status == "running":
                    lease_expires = ensure_utc(job.lease_expires_at)
                    if lease_expires is not None and lease_expires > now:
                        return None
                    await _recover_running_job_locked(
                        session, self._settings, job, now=now, rng=self._rng,
                    )
                    return None
                if job.status not in ("pending", "queued", "retry_wait"):
                    return None
                available = ensure_utc(job.available_at)
                if available is not None and available > now:
                    return None
                job.attempt_count += 1
                job.status = "running"
                job.lease_owner = worker_id
                job.lease_expires_at = now + timedelta(seconds=lease)
                job.started_at = job.started_at or now
                job.updated_at = now
                session.add(JobAttempt(
                    id=uuid.uuid4(),
                    job_id=job.id,
                    attempt_no=job.attempt_count,
                    worker_id=worker_id,
                    outcome="started",
                    started_at=now,
                    created_at=now,
                ))
                await _update_schedule_status(session, job, status="running", now=now)
                await session.flush()
                return job_snapshot(job, include_payload=True)

    async def complete_job(
        self,
        job_id: str | uuid.UUID,
        *,
        worker_id: str,
        attempt_no: int,
        result: dict[str, Any] | None = None,
    ) -> bool:
        parsed = _parse_uuid(job_id)
        if parsed is None:
            return False
        now = self._now()
        async with self._session_factory() as session:
            async with session.begin():
                stmt = select(BackgroundJob).where(BackgroundJob.id == parsed)
                if _is_postgres(session):
                    stmt = stmt.with_for_update()
                job = (await session.execute(stmt)).scalar_one_or_none()
                if job is None or job.status != "running":
                    return False
                if job.lease_owner != worker_id or job.attempt_count != attempt_no:
                    return False
                job.status = "succeeded"
                job.finished_at = now
                job.lease_owner = None
                job.lease_expires_at = None
                job.last_error_code = None
                job.last_error_message = None
                job.result = dict(result) if isinstance(result, dict) else None
                job.updated_at = now
                await _update_attempt(
                    session, job, attempt_no=attempt_no, outcome="succeeded", finished_at=now,
                )
                await _update_schedule_status(
                    session, job, status="succeeded", now=now, completed=True,
                )
                return True

    async def fail_job(
        self,
        job_id: str | uuid.UUID,
        *,
        worker_id: str,
        attempt_no: int,
        error_code: str,
        error_message: str | None,
        retryable: bool,
    ) -> dict[str, Any] | None:
        parsed = _parse_uuid(job_id)
        if parsed is None:
            return None
        now = self._now()
        async with self._session_factory() as session:
            async with session.begin():
                stmt = select(BackgroundJob).where(BackgroundJob.id == parsed)
                if _is_postgres(session):
                    stmt = stmt.with_for_update()
                job = (await session.execute(stmt)).scalar_one_or_none()
                if job is None or job.status != "running":
                    return None
                if job.lease_owner != worker_id or job.attempt_count != attempt_no:
                    return None
                return await _fail_locked_job(
                    session, self._settings, job,
                    attempt_no=attempt_no, error_code=error_code,
                    error_message=error_message, retryable=retryable,
                    now=now, rng=self._rng,
                )

    async def execute_job(
        self,
        job_id: str | uuid.UUID,
        *,
        registry: JobRegistry,
        worker_id: str,
    ) -> dict[str, Any]:
        job = await self.claim_job(job_id, worker_id)
        if job is None:
            return {"job_id": str(job_id), "outcome": "ignored"}
        attempt_no = int(job["attempt_count"])
        context = JobContext(
            job_id=uuid.UUID(job["id"]),
            job_type=job["job_type"],
            attempt_no=attempt_no,
            worker_id=worker_id,
            user_id=_parse_uuid(job.get("user_id")),
            idempotency_key=job.get("idempotency_key"),
            correlation_id=job.get("correlation_id"),
            schedule_name=job.get("schedule_name"),
            payload=dict(job.get("payload") or {}),
        )
        if registry.get(job["job_type"]) is None:
            outcome = await self.fail_job(
                job["id"], worker_id=worker_id, attempt_no=attempt_no,
                error_code="UNKNOWN_JOB_TYPE",
                error_message="No handler is registered for this job type.",
                retryable=False,
            )
            return outcome or {"job_id": job["id"], "outcome": "ignored"}
        try:
            result = await registry.invoke(job["job_type"], context)
        except WorkerError as exc:
            outcome = await self.fail_job(
                job["id"], worker_id=worker_id, attempt_no=attempt_no,
                error_code=exc.code, error_message=exc.safe_text,
                retryable=exc.retryable,
            )
            return outcome or {"job_id": job["id"], "outcome": "ignored"}
        except asyncio.CancelledError:
            await self.fail_job(
                job["id"], worker_id=worker_id, attempt_no=attempt_no,
                error_code="JOB_CANCELLED", error_message="Job execution was cancelled.",
                retryable=True,
            )
            raise
        except Exception as exc:  # noqa: BLE001 - worker boundary
            logger.error("job_execution_failed job_id=%s type=%s", job["id"], type(exc).__name__)
            outcome = await self.fail_job(
                job["id"], worker_id=worker_id, attempt_no=attempt_no,
                error_code="JOB_EXECUTION_FAILED",
                error_message="An unexpected error occurred while executing the job.",
                retryable=True,
            )
            return outcome or {"job_id": job["id"], "outcome": "ignored"}
        safe_result = dict(result) if isinstance(result, dict) else None
        completed = await self.complete_job(
            job["id"], worker_id=worker_id, attempt_no=attempt_no, result=safe_result,
        )
        if not completed:
            return {"job_id": job["id"], "outcome": "ignored"}
        return {"job_id": job["id"], "outcome": "succeeded", "attempt_no": attempt_no}

    async def recover_stale_jobs(self) -> dict[str, list[dict[str, Any]]]:
        now = self._now()
        async with self._session_factory() as session:
            async with session.begin():
                return await recover_jobs_in_session(
                    session, self._settings, now=now, rng=self._rng,
                )


__all__ = [
    "JOB_AGGREGATE_TYPE",
    "JOB_OUTBOX_EVENT",
    "JobService",
    "add_job_requested_outbox",
    "create_job_in_session",
    "ensure_utc",
    "job_snapshot",
    "mark_job_dead_letter_locked",
    "recover_jobs_in_session",
    "utcnow",
]
