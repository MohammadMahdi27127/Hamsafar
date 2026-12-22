"""Celery task entrypoint that delegates to the durable JobService."""
from __future__ import annotations

import asyncio
import os
import socket

from app.core.config import Settings
from app.db.session import create_database_runtime
from app.workers.celery_app import celery_app
from app.workers.infrastructure import build_default_registry
from app.workers.jobs import JobService
from app.workers.routes import TASK_EXECUTE_JOB


async def run_job_task(
    job_id: str,
    *,
    settings: Settings | None = None,
    worker_id: str | None = None,
) -> dict:
    settings = settings or Settings()
    settings.validate_for_worker_startup()
    runtime = create_database_runtime(settings)
    owner = worker_id or f"celery:{socket.gethostname()}:{os.getpid()}"
    try:
        registry = build_default_registry(runtime.session_factory)
        service = JobService(runtime.session_factory, settings)
        return await service.execute_job(job_id, registry=registry, worker_id=owner)
    finally:
        await runtime.dispose()


@celery_app.task(name=TASK_EXECUTE_JOB, bind=True, acks_late=True, ignore_result=True)
def execute_job(self, job_id: str) -> dict:
    return asyncio.run(run_job_task(job_id))


__all__ = ["execute_job", "run_job_task"]
