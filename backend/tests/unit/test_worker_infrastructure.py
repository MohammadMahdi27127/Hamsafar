"""Unit tests for Phase 5 worker infrastructure boundaries."""
from __future__ import annotations

import asyncio
import random
import uuid

import pytest
from fastapi.testclient import TestClient

from app.core.config import ConfigurationError, Settings
from app.main import create_app
from app.workers.backoff import exponential_backoff_seconds
from app.workers.errors import RetryableJobError, TerminalJobError, safe_message
from app.workers.registry import JobContext, JobRegistry
from app.workers.routes import (
    DEFAULT_QUEUE,
    INFRASTRUCTURE_QUEUE,
    ROUTED_OUTBOX_EVENT_TYPES,
    TASK_EXECUTE_JOB,
    queue_for_job_type,
    route_for_event,
    task_name_for_job,
)


def test_backoff_is_bounded_and_uses_jitter():
    low = exponential_backoff_seconds(1, base_seconds=30, max_seconds=1800, rng=random.Random(1))
    high = exponential_backoff_seconds(1, base_seconds=30, max_seconds=1800, rng=random.Random(2))
    assert 15 <= low <= 45
    assert 15 <= high <= 45
    assert low != high
    for attempt in (1, 2, 5, 20, 100):
        value = exponential_backoff_seconds(
            attempt, base_seconds=10, max_seconds=60, rng=random.Random(attempt),
        )
        assert 1 <= value <= 60
    with pytest.raises(ValueError):
        exponential_backoff_seconds(0, base_seconds=0, max_seconds=10)


def test_worker_error_safe_messages_and_classes():
    retryable = RetryableJobError("raw details", safe_text="x" * 900)
    terminal = TerminalJobError(safe_text="permanent")
    assert retryable.retryable is True
    assert terminal.retryable is False
    assert len(retryable.safe_text) == 500
    assert safe_message(None) == "Job execution failed."
    assert len(safe_message("y" * 900)) == 500


def test_registry_supports_async_and_sync_handlers():
    async def scenario():
        registry = JobRegistry()
        context = JobContext(
            job_id=uuid.uuid4(),
            job_type="test.job",
            attempt_no=1,
            worker_id="worker-1",
            user_id=None,
            idempotency_key=None,
            correlation_id=None,
            schedule_name=None,
            payload={"x": 1},
        )

        async def async_handler(ctx):
            return {"async": ctx.payload["x"]}

        def sync_handler(ctx):
            return {"sync": ctx.payload["x"]}

        registry.register("test.async", async_handler)
        registry.register("test.sync", sync_handler)
        assert await registry.invoke("test.async", context) == {"async": 1}
        assert await registry.invoke("test.sync", context) == {"sync": 1}
        assert registry.job_types() == ("test.async", "test.sync")
        with pytest.raises(KeyError):
            await registry.invoke("test.missing", context)
        with pytest.raises(ValueError):
            registry.register("test.async", sync_handler)
        with pytest.raises(ValueError):
            registry.register(" ", sync_handler)

    asyncio.run(scenario())


def test_routes_only_expose_infrastructure_jobs():
    assert route_for_event("job.requested") == TASK_EXECUTE_JOB
    assert route_for_event("run.accepted") is None
    assert ROUTED_OUTBOX_EVENT_TYPES == ("job.requested",)
    assert task_name_for_job("infrastructure.health_check") == TASK_EXECUTE_JOB
    assert task_name_for_job("gmail.sync") == TASK_EXECUTE_JOB
    assert queue_for_job_type("infrastructure.health_check") == INFRASTRUCTURE_QUEUE
    assert queue_for_job_type("unknown") == DEFAULT_QUEUE


def test_worker_settings_validation_is_safe(monkeypatch):
    settings = Settings(environment="test", database_url="sqlite+aiosqlite:///worker-test.db")
    with pytest.raises(ConfigurationError):
        settings.validate_for_worker_startup()
    monkeypatch.setenv("HAMSAFAR_WORKER_MAX_ATTEMPTS", "0")
    invalid = Settings(
        environment="test",
        database_url="sqlite+aiosqlite:///worker-test.db",
        redis_url="redis://127.0.0.1:6379/0",
    )
    with pytest.raises(ConfigurationError):
        invalid.validate_for_worker_startup()
    monkeypatch.setenv("HAMSAFAR_WORKER_MAX_ATTEMPTS", "5")
    monkeypatch.setenv("REDIS_URL", "http://not-redis")
    with pytest.raises(ConfigurationError):
        Settings(
            environment="test", database_url="sqlite+aiosqlite:///worker-test.db",
        ).validate_for_worker_startup()
    monkeypatch.delenv("REDIS_URL", raising=False)
    valid = Settings(
        environment="test",
        database_url="sqlite+aiosqlite:///worker-test.db",
        redis_url="redis://127.0.0.1:6379/0",
    )
    valid.validate_for_worker_startup()


def test_operations_endpoints_hide_without_token_and_require_auth():
    hidden = Settings(environment="test", database_url=None, operations_token=None)
    with TestClient(create_app(hidden)) as client:
        assert client.get("/health/dependencies").status_code == 404
        assert client.get("/health/operational").status_code == 404

    secured = Settings(environment="test", database_url=None, operations_token="ops-secret")
    with TestClient(create_app(secured)) as client:
        assert client.get("/health/dependencies").status_code == 401
        assert client.get("/health/operational").status_code == 401
        assert client.get(
            "/health/dependencies", headers={"X-Operations-Token": "wrong"},
        ).status_code == 401
        response = client.get("/health/operational", headers={"X-Operations-Token": "ops-secret"})
        assert response.status_code == 503
        response = client.get(
            "/health/dependencies", headers={"Authorization": "Bearer ops-secret"},
        )
        assert response.status_code in (200, 503)
        assert "ops-secret" not in response.text


class _PingSession:
    async def __aenter__(self):
        return self

    async def __aexit__(self, *exc):
        return False

    async def execute(self, statement):
        return None


class _PingRuntime:
    def session_factory(self):
        return _PingSession()

    async def dispose(self):
        pass


def test_readiness_and_dependencies_track_configured_redis(monkeypatch):
    settings = Settings(
        environment="test",
        database_url="sqlite+aiosqlite:///ping-test.db",
        redis_url="redis://127.0.0.1:6379/0",
        operations_token="ops-secret",
    )
    state = {"ok": False}

    async def fake_ping(_settings):
        return state["ok"]

    monkeypatch.setattr("app.main.ping_redis", fake_ping)
    with TestClient(create_app(settings, db_runtime=_PingRuntime())) as client:
        ready = client.get("/health/ready")
        assert ready.status_code == 503
        assert ready.json()["reason"] == "redis_unreachable"
        deps = client.get(
            "/health/dependencies", headers={"X-Operations-Token": "ops-secret"},
        )
        assert deps.status_code == 503
        body = deps.json()
        assert body["status"] == "degraded"
        assert body["dependencies"]["redis"] == {"status": "unavailable", "required": True}
        assert "ops-secret" not in deps.text

        state["ok"] = True
        assert client.get("/health/ready").status_code == 200
        deps = client.get(
            "/health/dependencies", headers={"X-Operations-Token": "ops-secret"},
        )
        assert deps.status_code == 200
        assert deps.json()["dependencies"]["redis"] == {"status": "ok", "required": True}
