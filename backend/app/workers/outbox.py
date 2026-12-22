"""Durable transactional-outbox dispatcher.

Outbox rows are claimed with PostgreSQL ``FOR UPDATE SKIP LOCKED``, leased,
published to the broker only after the producing transaction committed,
and settled with attempt accounting/backoff. Delivery identity (outbox row)
and execution identity (job + attempt) remain separate.
"""
from __future__ import annotations

import asyncio
import inspect
import logging
import random
import uuid
from dataclasses import dataclass
from datetime import datetime, timedelta
from typing import Any

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from app.core.config import Settings
from app.db.models.outbox import OutboxEvent
from app.db.models.worker import BackgroundJob, PeriodicScheduleState
from app.workers.backoff import exponential_backoff_seconds
from app.workers.jobs import (
    JOB_AGGREGATE_TYPE,
    JOB_OUTBOX_EVENT,
    _parse_uuid,
    _update_schedule_status,
    ensure_utc,
    mark_job_dead_letter_locked,
    utcnow,
)
from app.workers.routes import ROUTED_OUTBOX_EVENT_TYPES, route_for_event

logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class OutboxClaim:
    id: uuid.UUID
    aggregate_type: str
    aggregate_id: uuid.UUID
    event_type: str
    payload: dict[str, Any]
    attempts: int
    user_id: uuid.UUID | None

    def as_event(self) -> dict[str, Any]:
        return {
            "id": str(self.id),
            "aggregate_type": self.aggregate_type,
            "aggregate_id": str(self.aggregate_id),
            "event_type": self.event_type,
            "payload": dict(self.payload or {}),
            "attempts": self.attempts,
            "user_id": str(self.user_id) if self.user_id else None,
        }


def _is_postgres(session: AsyncSession) -> bool:
    bind = session.get_bind()
    return bool(bind is not None and bind.dialect.name == "postgresql")


async def _dead_letter_for_event_job(
    session: AsyncSession,
    event: OutboxEvent,
    *,
    failure_code: str,
    failure_message: str,
    now: datetime,
) -> None:
    if event.event_type != JOB_OUTBOX_EVENT:
        return
    job_id = _parse_uuid((event.payload or {}).get("job_id"))
    if job_id is None:
        return
    stmt = select(BackgroundJob).where(BackgroundJob.id == job_id)
    if _is_postgres(session):
        stmt = stmt.with_for_update()
    job = (await session.execute(stmt)).scalar_one_or_none()
    if job is None or job.status not in ("pending", "retry_wait"):
        return
    await mark_job_dead_letter_locked(
        session, job,
        failure_code=failure_code, failure_message=failure_message,
        now=now, outbox_event_id=event.id, attempts=event.attempts,
    )


async def recover_expired_outbox_in_session(
    session: AsyncSession,
    settings: Settings,
    *,
    now: datetime,
    rng: random.Random | None = None,
) -> list[dict[str, Any]]:
    stmt = select(OutboxEvent).where(OutboxEvent.status == "processing")
    if _is_postgres(session):
        stmt = stmt.with_for_update(skip_locked=True)
    rows = list((await session.execute(stmt)).scalars())
    recovered: list[dict[str, Any]] = []
    for event in rows:
        lease = ensure_utc(event.lease_expires_at)
        if lease is not None and lease > now:
            continue
        event.locked_at = None
        event.locked_by = None
        event.lease_expires_at = None
        if event.attempts >= settings.outbox_max_attempts:
            event.status = "failed"
            event.last_error_code = "OUTBOX_RETRY_EXHAUSTED"
            await _dead_letter_for_event_job(
                session, event,
                failure_code="OUTBOX_RETRY_EXHAUSTED",
                failure_message="Outbox delivery attempts were exhausted.",
                now=now,
            )
            recovered.append({"event_id": str(event.id), "outcome": "failed"})
        else:
            event.status = "pending"
            event.available_at = now
            event.last_error_code = "OUTBOX_LEASE_EXPIRED"
            recovered.append({"event_id": str(event.id), "outcome": "pending"})
    await session.flush()
    return recovered


class OutboxDispatcher:
    def __init__(
        self,
        session_factory: async_sessionmaker[AsyncSession],
        settings: Settings,
        publisher,
        *,
        worker_id: str | None = None,
        now_fn=None,
        rng: random.Random | None = None,
    ) -> None:
        self._session_factory = session_factory
        self._settings = settings
        self._publisher = publisher
        self._worker_id = worker_id or f"dispatcher-{uuid.uuid4().hex[:12]}"
        self._now_fn = now_fn or utcnow
        self._rng = rng

    def _now(self) -> datetime:
        return ensure_utc(self._now_fn()) or utcnow()

    async def claim_batch(
        self,
        *,
        limit: int | None = None,
        event_types: tuple[str, ...] | None = None,
    ) -> list[OutboxClaim]:
        now = self._now()
        batch_size = max(1, int(limit or self._settings.outbox_batch_size))
        types = tuple(event_types or ROUTED_OUTBOX_EVENT_TYPES)
        if not types:
            return []
        async with self._session_factory() as session:
            async with session.begin():
                await recover_expired_outbox_in_session(
                    session, self._settings, now=now, rng=self._rng,
                )
                stmt = (
                    select(OutboxEvent)
                    .where(
                        OutboxEvent.status == "pending",
                        OutboxEvent.available_at <= now,
                        OutboxEvent.event_type.in_(types),
                    )
                    .order_by(OutboxEvent.available_at, OutboxEvent.created_at, OutboxEvent.id)
                    .limit(batch_size)
                )
                if _is_postgres(session):
                    stmt = stmt.with_for_update(skip_locked=True)
                rows = list((await session.execute(stmt)).scalars())
                claims: list[OutboxClaim] = []
                for row in rows:
                    row.status = "processing"
                    row.attempts += 1
                    row.locked_at = now
                    row.locked_by = self._worker_id
                    row.lease_expires_at = now + timedelta(seconds=self._settings.outbox_lease_seconds)
                    claims.append(OutboxClaim(
                        id=row.id,
                        aggregate_type=row.aggregate_type,
                        aggregate_id=row.aggregate_id,
                        event_type=row.event_type,
                        payload=dict(row.payload or {}),
                        attempts=row.attempts,
                        user_id=row.user_id,
                    ))
                return claims

    async def record_success(self, event_id: uuid.UUID, *, task_id: str | None = None) -> bool:
        now = self._now()
        async with self._session_factory() as session:
            async with session.begin():
                stmt = select(OutboxEvent).where(OutboxEvent.id == event_id)
                if _is_postgres(session):
                    stmt = stmt.with_for_update()
                event = (await session.execute(stmt)).scalar_one_or_none()
                if event is None or event.status != "processing" or event.locked_by != self._worker_id:
                    return False
                event.status = "published"
                event.published_at = now
                event.locked_at = None
                event.locked_by = None
                event.lease_expires_at = None
                event.last_error_code = None
                if event.event_type == JOB_OUTBOX_EVENT:
                    job_id = _parse_uuid((event.payload or {}).get("job_id"))
                    if job_id is not None:
                        job_stmt = select(BackgroundJob).where(BackgroundJob.id == job_id)
                        if _is_postgres(session):
                            job_stmt = job_stmt.with_for_update()
                        job = (await session.execute(job_stmt)).scalar_one_or_none()
                        if job is not None and job.status in ("pending", "retry_wait"):
                            job.status = "queued"
                            job.available_at = now
                            job.updated_at = now
                            await _update_schedule_status(
                                session, job, status="queued", now=now,
                            )
                await session.flush()
                return True

    async def record_failure(
        self,
        event_id: uuid.UUID,
        *,
        error_code: str = "OUTBOX_PUBLISH_FAILED",
        error_message: str = "Broker delivery failed.",
    ) -> dict[str, Any] | None:
        now = self._now()
        async with self._session_factory() as session:
            async with session.begin():
                stmt = select(OutboxEvent).where(OutboxEvent.id == event_id)
                if _is_postgres(session):
                    stmt = stmt.with_for_update()
                event = (await session.execute(stmt)).scalar_one_or_none()
                if event is None or event.status != "processing" or event.locked_by != self._worker_id:
                    return None
                event.locked_at = None
                event.locked_by = None
                event.lease_expires_at = None
                event.last_error_code = error_code[:80]
                if event.attempts < self._settings.outbox_max_attempts:
                    delay = exponential_backoff_seconds(
                        event.attempts,
                        base_seconds=self._settings.outbox_retry_base_seconds,
                        max_seconds=self._settings.outbox_retry_max_seconds,
                        rng=self._rng,
                    )
                    event.status = "pending"
                    event.available_at = now + timedelta(seconds=delay)
                    await session.flush()
                    return {
                        "event_id": str(event.id),
                        "outcome": "pending",
                        "delay_seconds": delay,
                        "available_at": ensure_utc(event.available_at).isoformat(),
                    }
                event.status = "failed"
                event.published_at = None
                await _dead_letter_for_event_job(
                    session, event,
                    failure_code="OUTBOX_RETRY_EXHAUSTED",
                    failure_message="Outbox delivery attempts were exhausted.",
                    now=now,
                )
                await session.flush()
                return {"event_id": str(event.id), "outcome": "failed"}

    async def _invoke_publisher(self, event: dict[str, Any]) -> str | None:
        publish = getattr(self._publisher, "publish", None)
        if publish is None:
            publish = self._publisher
        result = publish(event)
        if inspect.isawaitable(result):
            result = await result
        return result if isinstance(result, str) else None

    async def dispatch_once(self, *, limit: int | None = None) -> dict[str, list[dict[str, Any]]]:
        claims = await self.claim_batch(limit=limit)
        results: list[dict[str, Any]] = []
        for claim in claims:
            event = claim.as_event()
            if route_for_event(claim.event_type) is None:
                outcome = await self.record_failure(
                    claim.id, error_code="UNROUTED_EVENT",
                    error_message="No task route is registered for this outbox event.",
                )
                results.append(outcome or {"event_id": str(claim.id), "outcome": "ignored"})
                continue
            try:
                task_id = await self._invoke_publisher(event)
            except Exception as exc:  # noqa: BLE001 - broker boundary
                logger.error(
                    "outbox_publish_failed event_id=%s type=%s",
                    claim.id, type(exc).__name__,
                )
                outcome = await self.record_failure(claim.id)
                results.append(outcome or {"event_id": str(claim.id), "outcome": "ignored"})
                continue
            settled = await self.record_success(claim.id, task_id=task_id)
            results.append({
                "event_id": str(claim.id),
                "outcome": "published" if settled else "ignored",
                "task_id": task_id,
            })
        return {"dispatched": results}

    async def recover_expired(self) -> list[dict[str, Any]]:
        now = self._now()
        async with self._session_factory() as session:
            async with session.begin():
                return await recover_expired_outbox_in_session(
                    session, self._settings, now=now, rng=self._rng,
                )


class CeleryPublisher:
    """Publish routed outbox events through the Celery app/Redis broker."""

    def __init__(self, celery_app) -> None:
        self._celery_app = celery_app

    async def publish(self, event: dict[str, Any]) -> str | None:
        task_name = route_for_event(event["event_type"])
        if task_name is None:
            raise ValueError("unrouted outbox event")
        payload = event.get("payload") or {}
        job_id = payload.get("job_id")
        if not job_id:
            raise ValueError("job outbox event requires job_id")
        queue = payload.get("queue") or "default"
        task_id = f"delivery-{event['id']}"
        result = await asyncio.to_thread(
            self._celery_app.send_task,
            task_name,
            args=[job_id],
            queue=queue,
            task_id=task_id,
        )
        return getattr(result, "id", task_id)


__all__ = [
    "CeleryPublisher",
    "OutboxClaim",
    "OutboxDispatcher",
    "recover_expired_outbox_in_session",
]
