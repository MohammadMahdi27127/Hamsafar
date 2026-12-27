"""Built-in infrastructure job handlers (no business/placeholder tasks)."""
from __future__ import annotations

from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from app.workers.errors import RetryableJobError
from app.workers.registry import JobContext, JobRegistry
from app.workers.routes import BUSINESS_JOB_TYPES, INFRASTRUCTURE_JOB_TYPES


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


def _make_gmail_sync_handler(session_factory: async_sessionmaker[AsyncSession]):
    async def _handle(context: JobContext) -> dict:
        from app.core.config import Settings
        from app.core.token_crypto import EnvelopeEncryptor
        from app.domains.gmail.service import GmailService
        from app.providers.gmail.client import GoogleHttpGmailClient

        settings = Settings()
        encryptor = None
        if settings.token_kek:
            encryptor = EnvelopeEncryptor(settings.token_kek, version=settings.token_kek_version)
        client_factory = lambda: GoogleHttpGmailClient(
            client_id=settings.google_client_id or "",
            client_secret=settings.google_client_secret or "",
        )
        service = GmailService(session_factory, settings, encryptor, client_factory)
        payload = dict(context.payload or {})
        user_id = context.user_id or payload.get("user_id")
        connection_id = payload.get("connection_id")
        if not user_id or not connection_id:
            raise RetryableJobError(
                code="MISSING_PAYLOAD",
                safe_text="Gmail sync job requires user_id and connection_id in payload.",
            )
        result = await service.sync_connection(user_id, connection_id)
        return {"status": result.get("status"), "error_code": result.get("error_code")}

    return _handle


def _make_calendar_sync_handler(session_factory: async_sessionmaker[AsyncSession]):
    async def _handle(context: JobContext) -> dict:
        from app.core.config import Settings
        from app.core.token_crypto import EnvelopeEncryptor
        from app.domains.calendar.service import CalendarService
        from app.providers.google.client import GoogleHttpCalendarClient

        settings = Settings()
        encryptor = None
        if settings.token_kek:
            encryptor = EnvelopeEncryptor(settings.token_kek, version=settings.token_kek_version)
        client_factory = lambda: GoogleHttpCalendarClient(
            client_id=settings.google_client_id or "",
            client_secret=settings.google_client_secret or "",
        )
        service = CalendarService(session_factory, settings, encryptor, client_factory)
        payload = dict(context.payload or {})
        user_id = context.user_id or payload.get("user_id")
        connection_id = payload.get("connection_id")
        if not user_id or not connection_id:
            raise RetryableJobError(
                code="MISSING_PAYLOAD",
                safe_text="Calendar sync job requires user_id and connection_id in payload.",
            )
        result = await service.sync_connection(user_id, connection_id)
        return {"status": result.get("status"), "error_code": result.get("error_code")}

    return _handle


def _make_research_handler(session_factory: async_sessionmaker[AsyncSession]):
    async def _handle(context: JobContext) -> dict:
        from app.core.config import Settings
        from app.feature.research.research_service import ResearchService, make_research_job_handler

        settings = Settings()
        return await make_research_job_handler(
            ResearchService(session_factory, settings)
        )(context)

    return _handle


def build_default_registry(
    session_factory: async_sessionmaker[AsyncSession],
) -> JobRegistry:
    registry = JobRegistry()
    registry.register(
        "infrastructure.health_check",
        _make_health_check_handler(session_factory),
    )
    registry.register(
        "gmail.sync",
        _make_gmail_sync_handler(session_factory),
    )
    registry.register(
        "calendar.sync",
        _make_calendar_sync_handler(session_factory),
    )
    registry.register(
        "research.execute",
        _make_research_handler(session_factory),
    )
    return registry


__all__ = ["INFRASTRUCTURE_JOB_TYPES", "build_default_registry"]
