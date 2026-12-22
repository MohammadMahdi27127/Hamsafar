"""Celery application factory for Hamsafar background infrastructure.

Redis is the broker/transport only. PostgreSQL remains authoritative for
jobs, attempts, dead letters, schedules, and the transactional outbox.
"""
from __future__ import annotations

from celery import Celery

from app.core.config import ConfigurationError, Settings
from app.workers.routes import DEFAULT_QUEUE


def _apply_config(app: Celery, settings: Settings) -> None:
    app.conf.update(
        broker_url=settings.redis_url,
        task_default_queue=DEFAULT_QUEUE,
        task_serializer="json",
        result_serializer="json",
        accept_content=["json"],
        task_ignore_result=True,
        task_acks_late=True,
        task_reject_on_worker_lost=True,
        worker_prefetch_multiplier=1,
        broker_connection_retry_on_startup=True,
        timezone="UTC",
        enable_utc=True,
        task_track_started=True,
        task_time_limit=settings.worker_lease_seconds,
        task_soft_time_limit=max(1, settings.worker_lease_seconds - 10),
    )


def create_celery_app(settings: Settings | None = None) -> Celery:
    settings = settings or Settings()
    if not settings.redis_url:
        raise ConfigurationError(
            "REDIS_URL is required to create the Celery app (broker configuration)."
        )
    app = Celery("hamsafar", include=["app.workers.tasks"])
    _apply_config(app, settings)
    return app


celery_app = Celery("hamsafar", include=["app.workers.tasks"])
_default_settings = Settings()
_apply_config(celery_app, _default_settings)
if not celery_app.conf.broker_url:
    celery_app.conf.broker_url = None


__all__ = ["celery_app", "create_celery_app"]
