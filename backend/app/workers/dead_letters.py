"""Durable dead-letter inspection, reprocessing, and discard operations."""
from __future__ import annotations

import uuid
from datetime import datetime
from typing import Any

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from app.core.config import Settings
from app.db.models.worker import BackgroundJob, JobDeadLetter
from app.workers.errors import DeadLetterStateError
from app.workers.jobs import (
    _is_postgres,
    _parse_uuid,
    _update_schedule_status,
    add_job_requested_outbox,
    ensure_utc,
    job_snapshot,
    utcnow,
)


def dead_letter_snapshot(letter: JobDeadLetter) -> dict[str, Any]:
    return {
        "id": str(letter.id),
        "job_id": str(letter.job_id),
        "job_type": letter.job_type,
        "queue": letter.queue,
        "correlation_id": letter.correlation_id,
        "failure_code": letter.failure_code,
        "failure_message": letter.failure_message,
        "attempts": letter.attempts,
        "status": letter.status,
        "dead_lettered_at": ensure_utc(letter.dead_lettered_at).isoformat()
        if letter.dead_lettered_at else None,
        "reprocessed_at": ensure_utc(letter.reprocessed_at).isoformat()
        if letter.reprocessed_at else None,
        "reprocessed_by": letter.reprocessed_by,
        "reprocess_count": letter.reprocess_count,
    }


class DeadLetterService:
    def __init__(
        self,
        session_factory: async_sessionmaker[AsyncSession],
        settings: Settings,
        *,
        now_fn=None,
    ) -> None:
        self._session_factory = session_factory
        self._settings = settings
        self._now_fn = now_fn or utcnow

    def _now(self) -> datetime:
        return ensure_utc(self._now_fn()) or utcnow()

    async def list_dead_letters(
        self,
        *,
        limit: int = 50,
        status: str | None = "open",
    ) -> list[dict[str, Any]]:
        async with self._session_factory() as session:
            stmt = select(JobDeadLetter).order_by(
                JobDeadLetter.dead_lettered_at.desc(), JobDeadLetter.id,
            ).limit(max(1, min(int(limit), 500)))
            if status is not None:
                stmt = stmt.where(JobDeadLetter.status == status)
            rows = list((await session.execute(stmt)).scalars())
            return [dead_letter_snapshot(row) for row in rows]

    async def reprocess(
        self,
        dead_letter_id: str | uuid.UUID,
        *,
        actor: str,
    ) -> dict[str, Any]:
        parsed = _parse_uuid(dead_letter_id)
        if parsed is None:
            raise DeadLetterStateError("Dead-letter record not found.")
        now = self._now()
        async with self._session_factory() as session:
            async with session.begin():
                stmt = select(JobDeadLetter).where(JobDeadLetter.id == parsed)
                if _is_postgres(session):
                    stmt = stmt.with_for_update()
                letter = (await session.execute(stmt)).scalar_one_or_none()
                if letter is None:
                    raise DeadLetterStateError("Dead-letter record not found.")
                if letter.status != "open":
                    raise DeadLetterStateError("Only open dead-letter records can be reprocessed.")
                job_stmt = select(BackgroundJob).where(BackgroundJob.id == letter.job_id)
                if _is_postgres(session):
                    job_stmt = job_stmt.with_for_update()
                job = (await session.execute(job_stmt)).scalar_one_or_none()
                if job is None or job.status != "dead_letter":
                    raise DeadLetterStateError(
                        "Dead-letter record is not linked to a dead-lettered job."
                    )
                letter.status = "reprocessed"
                letter.reprocessed_at = now
                letter.reprocessed_by = actor[:120]
                letter.reprocess_count += 1
                job.status = "pending"
                job.available_at = now
                job.finished_at = None
                job.lease_owner = None
                job.lease_expires_at = None
                job.last_error_code = None
                job.last_error_message = None
                job.max_attempts = min(
                    32767, job.attempt_count + self._settings.worker_max_attempts,
                )
                job.updated_at = now
                await _update_schedule_status(session, job, status="scheduled", now=now)
                add_job_requested_outbox(session, job, available_at=now, now=now)
                await session.flush()
                return job_snapshot(job)

    async def discard(
        self,
        dead_letter_id: str | uuid.UUID,
        *,
        actor: str,
    ) -> dict[str, Any]:
        parsed = _parse_uuid(dead_letter_id)
        if parsed is None:
            raise DeadLetterStateError("Dead-letter record not found.")
        now = self._now()
        async with self._session_factory() as session:
            async with session.begin():
                stmt = select(JobDeadLetter).where(JobDeadLetter.id == parsed)
                if _is_postgres(session):
                    stmt = stmt.with_for_update()
                letter = (await session.execute(stmt)).scalar_one_or_none()
                if letter is None:
                    raise DeadLetterStateError("Dead-letter record not found.")
                if letter.status != "open":
                    raise DeadLetterStateError("Only open dead-letter records can be discarded.")
                letter.status = "discarded"
                letter.reprocessed_at = now
                letter.reprocessed_by = actor[:120]
                await session.flush()
                return dead_letter_snapshot(letter)


async def _run_cli(argv: list[str] | None = None) -> None:
    import argparse
    import json

    from app.core.logging import configure_logging
    from app.db.session import create_database_runtime

    parser = argparse.ArgumentParser(description="Hamsafar dead-letter operations")
    sub = parser.add_subparsers(dest="command", required=True)
    list_cmd = sub.add_parser("list")
    list_cmd.add_argument("--status", default="open")
    list_cmd.add_argument("--limit", type=int, default=50)
    for name in ("reprocess", "discard"):
        cmd = sub.add_parser(name)
        cmd.add_argument("dead_letter_id")
        cmd.add_argument("--actor", default="operator")
    args = parser.parse_args(argv)
    settings = Settings()
    settings.validate_for_worker_startup()
    configure_logging(settings.log_level)
    runtime = create_database_runtime(settings)
    try:
        service = DeadLetterService(runtime.session_factory, settings)
        if args.command == "list":
            result = await service.list_dead_letters(limit=args.limit, status=args.status)
        elif args.command == "reprocess":
            result = await service.reprocess(args.dead_letter_id, actor=args.actor)
        else:
            result = await service.discard(args.dead_letter_id, actor=args.actor)
        print(json.dumps(result, sort_keys=True))
    finally:
        await runtime.dispose()


def main(argv: list[str] | None = None) -> None:
    import asyncio

    asyncio.run(_run_cli(argv))


if __name__ == "__main__":
    main()


__all__ = ["DeadLetterService", "dead_letter_snapshot"]
