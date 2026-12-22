"""Built-in infrastructure job handlers (no business/placeholder tasks)."""
from __future__ import annotations

from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from app.workers.errors import RetryableJobError
from app.workers.registry import JobContext, JobRegistry
from app.workers.routes import INFRASTRUCTURE_JOB_TYPES


def _make_health_check_handler(session_factory: async_sessionmaker[AsyncSession]):
    async def _handle(context: JobContext) -> dict:
        try:
            async with session_factory() as session:
                await session.execute(text("SELECT 1"))
        except Exception as exc:  # noqa: BLE001 - dependency boundary
            raise RetryableJobError(
                code="INFRASTRUCTURE_DB_UNAVAILABLE",
                safe_text="Database health check failed.",
            ) from exc
        return {"database": "ok"}

    return _handle


def build_default_registry(
    session_factory: async_sessionmaker[AsyncSession],
) -> JobRegistry:
    registry = JobRegistry()
    registry.register(
        "infrastructure.health_check",
        _make_health_check_handler(session_factory),
    )
    return registry


__all__ = ["INFRASTRUCTURE_JOB_TYPES", "build_default_registry"]
