"""API v1 dependency re-exports. Implementations live in app.api.deps."""
from fastapi import Request

from app.api.deps import get_db_session, get_intelligence_service, get_job_service, get_settings
from app.core.errors import DependencyUnavailableError
from app.domains.identity.provider import get_identity_service


def get_agent_components(request: Request) -> dict:
    """Phase 4 Central Agent component bundle (app.state.agent_components).

    Set via create_app(agent_components=...). Absent means the runtime is
    not wired for this deployment -> safe 503, never a half-built runtime.
    """
    components = getattr(request.app.state, "agent_components", None)
    if components is None:
        raise DependencyUnavailableError(
            "Agent runtime is not configured for this deployment.",
            details=[{"field": "agent_components", "type": "not_configured"}],
        )
    return components


def _service_from_state(request: Request, state_name: str, cls):
    service = getattr(request.app.state, state_name, None)
    if service is not None:
        return service
    runtime = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError(
            "Database is not configured (set DATABASE_URL).")
    service = cls(runtime.session_factory)
    setattr(request.app.state, state_name, service)
    return service


def get_planner_service(request: Request):
    """Phase 5 PlannerService; DI-overridable in tests, else built from
    the configured DB runtime. Absent DB -> safe 503."""
    from app.domains.planner.service import PlannerService
    return _service_from_state(request, "planner_service", PlannerService)


def get_sync_service(request: Request):
    """Phase 5 SyncService; same wiring rule as the planner service."""
    from app.domains.planner.sync_service import SyncService
    return _service_from_state(request, "sync_service", SyncService)


def get_calendar_service(request: Request):
    """Phase 6 CalendarService. Built from settings + DB runtime; tests
    override the dependency (or app.state.calendar_service) with a fake
    Google client. An invalid/absent KEK fails closed: the service is
    constructed with encryptor=None and every entry point returns 503."""
    service = getattr(request.app.state, "calendar_service", None)
    if service is not None:
        return service
    runtime = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError(
            "Database is not configured (set DATABASE_URL).")
    from app.core.token_crypto import EnvelopeEncryptor, TokenCryptoError
    from app.domains.calendar.service import CalendarService
    from app.providers.google.client import GoogleHttpCalendarClient

    settings = request.app.state.settings
    encryptor = None
    if settings.token_kek:
        try:
            encryptor = EnvelopeEncryptor(settings.token_kek,
                                          version=settings.token_kek_version)
        except TokenCryptoError:
            encryptor = None

    def client_factory():
        return GoogleHttpCalendarClient(
            client_id=settings.google_client_id or "",
            client_secret=settings.google_client_secret or "")

    service = CalendarService(runtime.session_factory, settings, encryptor, client_factory)
    request.app.state.calendar_service = service
    return service


def get_gmail_service(request: Request):
    """Phase 6 GmailService. Built from settings + DB runtime; tests
    override the dependency (or app.state.gmail_service) with a fake
    Gmail client. An invalid/absent KEK fails closed: the service is
    constructed with encryptor=None and every entry point returns 503."""
    service = getattr(request.app.state, "gmail_service", None)
    if service is not None:
        return service
    runtime = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError(
            "Database is not configured (set DATABASE_URL).")
    from app.core.token_crypto import EnvelopeEncryptor, TokenCryptoError
    from app.domains.gmail.service import GmailService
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
            client_secret=settings.google_client_secret or "")

    from app.workers.jobs import JobService
    job_service = getattr(request.app.state, "job_service", None) or JobService(
        runtime.session_factory, settings=settings
    )
    service = GmailService(
        runtime.session_factory, settings, encryptor, client_factory, job_service=job_service
    )
    request.app.state.gmail_service = service
    return service


def get_job_service(request: Request):
    """Phase 5 JobService; built from settings + DB runtime; tests override
    the dependency (or app.state.job_service) with a fake JobService."""
    service = getattr(request.app.state, "job_service", None)
    if service is not None:
        return service
    runtime = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError(
            "Database is not configured (set DATABASE_URL).")
    from app.workers.jobs import JobService
    service = JobService(runtime.session_factory, settings=request.app.state.settings)
    request.app.state.job_service = service
    return service


def get_scanner_service(request: Request):
    """Phase 7 ScannerService; same wiring rule as the planner service."""
    from app.domains.scanner.service import ScannerService
    return _service_from_state(request, "scanner_service", ScannerService)


def get_memory_service(request: Request):
    """Phase 4 MemoryService; built from the configured DB runtime."""
    from app.domains.memory.service import MemoryService
    return _service_from_state(request, "memory_service", MemoryService)


def get_storage_service(request: Request):
    """Phase 4 StorageService; built from the configured DB runtime and
    Settings so the storage provider can be resolved."""
    from app.domains.storage.service import StorageService
    service = getattr(request.app.state, "storage_service", None)
    if service is not None:
        return service
    runtime = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError(
            "Database is not configured (set DATABASE_URL).")
    settings = getattr(request.app.state, "settings", None)
    service = StorageService(runtime.session_factory, settings=settings)
    setattr(request.app.state, "storage_service", service)
    return service


def get_research_service(request: Request):
    """Phase 7 ResearchService; built from settings + DB runtime (DI-overridable)."""
    service = getattr(request.app.state, "research_service", None)
    if service is not None:
        return service
    runtime = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError(
            "Database is not configured (set DATABASE_URL).")
    from app.feature.research.research_service import ResearchService
    components = getattr(request.app.state, "agent_components", None) or {}
    service = ResearchService(
        runtime.session_factory,
        request.app.state.settings,
        llm_gateway=components.get("gateway"),
    )
    request.app.state.research_service = service
    return service


__all__ = ["get_settings", "get_db_session", "get_identity_service",
           "get_agent_components", "get_planner_service", "get_sync_service",
           "get_calendar_service", "get_gmail_service", "get_scanner_service",
           "get_memory_service", "get_storage_service", "get_job_service",
           "get_research_service"]
