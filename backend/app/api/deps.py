"""Reusable FastAPI dependencies (shared infrastructure only)."""
from collections.abc import AsyncIterator

from fastapi import Request

from app.core.config import Settings
from app.core.errors import DependencyUnavailableError
from app.db.session import DatabaseRuntime, session_scope


def get_settings(request: Request) -> Settings:
    return request.app.state.settings


async def get_db_session(request: Request) -> AsyncIterator:
    """Yield a transactional session, or a safe 503 if DB is not configured."""
    runtime: DatabaseRuntime | None = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError("Database is not configured (set DATABASE_URL).")
    async with session_scope(runtime) as session:
        yield session


def get_otp_service(request: Request):
    """Return the application-scoped OtpService (built once at startup)."""
    service = getattr(request.app.state, "otp_service", None)
    if service is not None:
        return service
    # Lazy construction for tests that don't go through full startup.
    settings: Settings = request.app.state.settings
    from app.domains.identity.otp_service import OtpService
    from app.providers.sms.fake import FakeSmsProvider

    sms_provider = FakeSmsProvider()
    service = OtpService(
        sms_provider=sms_provider,
        hmac_secret=settings.otp_hmac_secret_bytes,
        ttl_seconds=settings.otp_ttl_seconds,
        max_attempts=settings.otp_max_attempts,
        resend_cooldown_seconds=settings.otp_resend_cooldown_seconds,
    )
    request.app.state.otp_service = service
    return service


def get_otp_rate_limiter(request: Request):
    """Return the application-scoped OTP rate limiter.

    Fails CLOSED with 503 when the limiter is absent: abuse protection is a
    security control and must never be silently bypassed.
    """
    limiter = getattr(request.app.state, "otp_rate_limiter", None)
    if limiter is None:
        raise DependencyUnavailableError("OTP rate limiting is not available.")
    return limiter


def get_job_service(request: Request):
    """Phase 5 JobService; built from settings + DB runtime; tests override
    the dependency (or app.state.job_service) with a fake JobService.
    An invalid/absent worker config fails closed: the service returns 503."""
    from app.workers.jobs import JobService
    from app.workers.celery_app import celery_app

    service = getattr(request.app.state, "job_service", None)
    if service is not None:
        return service
    runtime = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError(
            "Database is not configured (set DATABASE_URL).")
    from app.core.token_crypto import EnvelopeEncryptor, TokenCryptoError
    from app.providers.gmail.client import GoogleHttpGmailClient

    settings = request.app.state.settings
    encryptor = None
    if settings.token_kek:
        try:
            encryptor = EnvelopeEncryptor(settings.token_kek,
                                          version=settings.token_kek_version)
        except TokenCryptoError:
            encryptor = None

    def client_factory():
        return GoogleHttpGmailClient(
            client_id=settings.google_client_id or "",
            client_secret=settings.google_client_secret or "",
        )

    service = JobService(runtime.session_factory, settings, encryptor, client_factory)
    request.app.state.job_service = service
    return service


def get_intelligence_service(request: Request):
    """Message intelligence extraction (Phase 6 Part 2).
    Stateless helper returning module-level functions.
    """
    from app.domains.message_intelligence.service import (
        IntelligenceCandidate,
        extract_from_gmail,
        extract_from_sms,
        intelligence_to_proposal_items,
    )
    return {
        "extract_from_gmail": extract_from_gmail,
        "extract_from_sms": extract_from_sms,
        "intelligence_to_proposal_items": intelligence_to_proposal_items,
        "IntelligenceCandidate": IntelligenceCandidate,
    }
