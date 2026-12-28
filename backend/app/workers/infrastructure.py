"""Built-in infrastructure job handlers (no business/placeholder tasks)."""
from __future__ import annotations

from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from app.workers.errors import RetryableJobError, TerminalJobError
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


def _make_gmail_sync_handler(
    session_factory: async_sessionmaker[AsyncSession],
    *,
    service_factory=None,
    planner_factory=None,
):
    async def _handle(context: JobContext) -> dict:
        from app.core.config import Settings
        from app.core.errors import ConflictAppError, NotFoundAppError
        from app.core.token_crypto import EnvelopeEncryptor
        from app.domains.gmail.service import GmailService
        from app.domains.message_intelligence.service import (
            extract_from_gmail,
            intelligence_to_proposal_items,
        )
        from app.domains.planner.service import PlannerService
        from app.providers.gmail.client import GoogleHttpGmailClient

        payload = dict(context.payload or {})
        user_id = context.user_id or payload.get("user_id")
        connection_id = payload.get("connection_id")
        if not user_id or not connection_id:
            raise TerminalJobError(
                code="MISSING_PAYLOAD",
                safe_text="Gmail sync job requires user_id and connection_id in payload.",
            )
        if service_factory is not None:
            service = service_factory()
        else:
            settings = Settings()
            encryptor = None
            if settings.token_kek:
                encryptor = EnvelopeEncryptor(settings.token_kek, version=settings.token_kek_version)
            client_factory = lambda: GoogleHttpGmailClient(
                client_id=settings.google_client_id or "",
                client_secret=settings.google_client_secret or "",
            )
            service = GmailService(session_factory, settings, encryptor, client_factory)
        planner = planner_factory() if planner_factory is not None else PlannerService(session_factory)
        try:
            result = await service.sync_connection(
                user_id,
                connection_id,
                run_intelligence=True,
                extract_fn=extract_from_gmail,
                to_proposal_items_fn=intelligence_to_proposal_items,
                planner_service=planner,
            )
        except NotFoundAppError as exc:
            raise TerminalJobError(
                code="CONNECTION_NOT_FOUND",
                safe_text="Gmail connection not found.",
            ) from exc
        except ConflictAppError as exc:
            if exc.code in ("CONNECTION_REVOKED", "REAUTHORIZATION_REQUIRED"):
                raise TerminalJobError(
                    code=exc.code,
                    safe_text="Gmail connection cannot sync until reauthorized.",
                ) from exc
            raise RetryableJobError(code=exc.code, safe_text=str(exc)) from exc
        error_code = result.get("error_code")
        if error_code in ("rate_limited", "unavailable"):
            raise RetryableJobError(
                code=f"GMAIL_{error_code.upper()}",
                safe_text=f"Transient Gmail provider error: {error_code}.",
            )
        if error_code in ("reauthorization_required", "unauthorized"):
            raise TerminalJobError(
                code=f"GMAIL_{error_code.upper()}",
                safe_text="Gmail credentials require reauthorization.",
            )
        return {
            "status": result.get("status"),
            "mode": result.get("mode"),
            "messages_seen": result.get("messages_seen", 0),
            "history_id": result.get("history_id"),
            "intelligence_processed": result.get("intelligence_processed", 0),
            "intelligence_skipped_dedup": result.get("intelligence_skipped_dedup", 0),
            "proposals_created": result.get("proposals_created", 0),
            "error_code": error_code,
        }

    return _handle


def _make_calendar_sync_handler(session_factory: async_sessionmaker[AsyncSession]):
    async def _handle(context: JobContext) -> dict:
        from app.core.config import Settings
        from app.core.errors import ConflictAppError, NotFoundAppError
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
            raise TerminalJobError(
                code="MISSING_PAYLOAD",
                safe_text="Calendar sync job requires user_id and connection_id in payload.",
            )
        try:
            result = await service.sync_connection(user_id, connection_id)
        except NotFoundAppError as exc:
            raise TerminalJobError(
                code="CONNECTION_NOT_FOUND",
                safe_text="Calendar connection not found.",
            ) from exc
        except ConflictAppError as exc:
            if exc.code in ("CONNECTION_REVOKED", "REAUTHORIZATION_REQUIRED"):
                raise TerminalJobError(
                    code=exc.code,
                    safe_text="Calendar connection cannot sync until reauthorized.",
                ) from exc
            raise RetryableJobError(code=exc.code, safe_text=str(exc)) from exc
        error_code = result.get("error_code")
        if error_code in ("rate_limited", "unavailable"):
            raise RetryableJobError(
                code=f"CALENDAR_{error_code.upper()}",
                safe_text=f"Transient Calendar provider error: {error_code}.",
            )
        if error_code in ("reauthorization_required", "unauthorized"):
            raise TerminalJobError(
                code=f"CALENDAR_{error_code.upper()}",
                safe_text="Calendar credentials require reauthorization.",
            )
        return {"status": result.get("status"), "error_code": error_code}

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
