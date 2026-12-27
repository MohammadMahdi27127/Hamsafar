"""Worker task and outbox routing boundaries.

Only infrastructure job tasks exist in Phase 5; no Gmail/SMS or placeholder
business tasks are registered. Outbox event types are routed explicitly so
unrelated domain outbox events (for example ``run.accepted``) are left
untouched until their own phase defines a handler.
"""
from __future__ import annotations

TASK_EXECUTE_JOB = "app.workers.tasks.execute_job"
INFRASTRUCTURE_QUEUE = "infrastructure"
DEFAULT_QUEUE = "default"

OUTBOX_EVENT_ROUTES = {
    "job.requested": TASK_EXECUTE_JOB,
}
ROUTED_OUTBOX_EVENT_TYPES = tuple(OUTBOX_EVENT_ROUTES)

INFRASTRUCTURE_JOB_TYPES = (
    "infrastructure.health_check",
)

GMAIL_SYNC_JOB_TYPE = "gmail.sync"
CALENDAR_SYNC_JOB_TYPE = "calendar.sync"
RESEARCH_JOB_TYPE = "research.execute"
BUSINESS_JOB_TYPES = (
    "gmail.sync",
    "calendar.sync",
    "research.execute",
)


def route_for_event(event_type: str) -> str | None:
    return OUTBOX_EVENT_ROUTES.get(event_type)


def task_name_for_job(job_type: str) -> str | None:
    if job_type in INFRASTRUCTURE_JOB_TYPES or job_type in BUSINESS_JOB_TYPES:
        return TASK_EXECUTE_JOB
    return None


def queue_for_job_type(job_type: str) -> str:
    if job_type in INFRASTRUCTURE_JOB_TYPES:
        return INFRASTRUCTURE_QUEUE
    if job_type in BUSINESS_JOB_TYPES:
        return DEFAULT_QUEUE
    return DEFAULT_QUEUE


__all__ = [
    "DEFAULT_QUEUE",
    "INFRASTRUCTURE_JOB_TYPES",
    "INFRASTRUCTURE_QUEUE",
    "OUTBOX_EVENT_ROUTES",
    "ROUTED_OUTBOX_EVENT_TYPES",
    "TASK_EXECUTE_JOB",
    "GMAIL_SYNC_JOB_TYPE",
    "CALENDAR_SYNC_JOB_TYPE",
    "RESEARCH_JOB_TYPE",
    "BUSINESS_JOB_TYPES",
    "queue_for_job_type",
    "route_for_event",
    "task_name_for_job",
]
