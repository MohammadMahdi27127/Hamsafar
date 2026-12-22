"""Operational and dependency health data collectors (safe, non-sensitive)."""
from __future__ import annotations

from datetime import datetime
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.outbox import OutboxEvent
from app.db.models.worker import BackgroundJob, JobDeadLetter, PeriodicScheduleState
from app.workers.jobs import ACTIVE_JOB_STATUSES, ensure_utc, utcnow

OUTBOX_STATUSES = ("pending", "processing", "published", "failed")
JOB_STATUSES = (
    "pending", "queued", "running", "retry_wait",
    "succeeded", "dead_letter", "cancelled",
)


def _age_seconds(now: datetime, then: datetime | None) -> float | None:
    then = ensure_utc(then)
    if then is None:
        return None
    return max(0.0, (now - then).total_seconds())


async def collect_operational_health(
    session: AsyncSession,
    *,
    now: datetime | None = None,
) -> dict[str, Any]:
    now = ensure_utc(now) or utcnow()

    outbox_counts = {status: 0 for status in OUTBOX_STATUSES}
    for status, count in (await session.execute(
        select(OutboxEvent.status, func.count()).group_by(OutboxEvent.status)
    )).all():
        outbox_counts[str(status)] = int(count)
    oldest_outbox = (await session.execute(
        select(func.min(OutboxEvent.created_at)).where(
            OutboxEvent.status.in_(("pending", "processing"))
        )
    )).scalar_one_or_none()

    job_counts = {status: 0 for status in JOB_STATUSES}
    for status, count in (await session.execute(
        select(BackgroundJob.status, func.count()).group_by(BackgroundJob.status)
    )).all():
        job_counts[str(status)] = int(count)
    oldest_job = (await session.execute(
        select(func.min(BackgroundJob.created_at)).where(
            BackgroundJob.status.in_(ACTIVE_JOB_STATUSES)
        )
    )).scalar_one_or_none()

    open_dead_letters = int((await session.execute(
        select(func.count()).select_from(JobDeadLetter).where(JobDeadLetter.status == "open")
    )).scalar_one())

    schedules = list((await session.execute(
        select(PeriodicScheduleState).order_by(PeriodicScheduleState.name)
    )).scalars())
    schedule_payload = [
        {
            "name": schedule.name,
            "job_type": schedule.job_type,
            "interval_seconds": schedule.interval_seconds,
            "timezone": schedule.timezone,
            "enabled": schedule.enabled,
            "next_run_at": ensure_utc(schedule.next_run_at).isoformat()
            if schedule.next_run_at else None,
            "last_scheduled_at": ensure_utc(schedule.last_scheduled_at).isoformat()
            if schedule.last_scheduled_at else None,
            "last_run_at": ensure_utc(schedule.last_run_at).isoformat()
            if schedule.last_run_at else None,
            "last_completed_at": ensure_utc(schedule.last_completed_at).isoformat()
            if schedule.last_completed_at else None,
            "last_job_id": str(schedule.last_job_id) if schedule.last_job_id else None,
            "last_status": schedule.last_status,
        }
        for schedule in schedules
    ]

    return {
        "as_of": now.isoformat(),
        "outbox": {
            "counts": outbox_counts,
            "backlog": outbox_counts["pending"] + outbox_counts["processing"],
            "oldest_backlog_age_seconds": _age_seconds(now, oldest_outbox),
        },
        "jobs": {
            "counts": job_counts,
            "active": sum(job_counts[status] for status in ACTIVE_JOB_STATUSES),
            "pending": job_counts["pending"],
            "running": job_counts["running"],
            "retrying": job_counts["retry_wait"],
            "dead_letter": job_counts["dead_letter"],
            "oldest_active_age_seconds": _age_seconds(now, oldest_job),
        },
        "dead_letters_open": open_dead_letters,
        "periodic_schedules": schedule_payload,
    }


__all__ = ["collect_operational_health"]
