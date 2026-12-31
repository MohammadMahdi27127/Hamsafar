"""Production composition for the single Central Agent.

Builds the backend-owned runtime around the provider-neutral gateway:
SQLAlchemy repository, tool registry (Planner + Scanner manifests), backend
Planner executor, and the Arvan adapter configured from server environment
settings. No feature/domain code imports provider-specific types.
"""
from __future__ import annotations

from app.agent.orchestrator import build_central_agent
from app.agent.planner_tools import (
    TOOL_NAME as PLANNER_TOOL_NAME,
    TOOL_VERSION as PLANNER_TOOL_VERSION,
    make_planner_executor,
    register_planner_tools,
)
from app.agent.planner_read_tools import (
    TOOL_VERSION as READ_TOOL_VERSION,
    make_calendar_tool_executors,
    make_planner_tool_executors,
    register_calendar_read_tools,
    register_planner_read_tools,
)
from app.agent.calendar_tools import register_calendar_tools, make_calendar_executors
from app.agent.gmail_tools import register_gmail_tools, make_gmail_executors
from app.agent.scanner_tools import register_scanner_tools
from app.agent.sms_read_tools import register_sms_read_tools
from app.agent.tools.sms_tools import (
    register_sms_tools,
    make_sms_executors,
)
from app.agent.research_tools import register_research_tools, make_research_executors
from app.agent.tool_registry import ToolRegistry
from app.agent.tool_dispatcher import PollingDeviceDelivery
from app.core.token_crypto import EnvelopeEncryptor, TokenCryptoError
from app.db.repositories.agent_repository import SqlAlchemyAgentRepository
from app.domains.calendar.service import CalendarService
from app.domains.gmail.service import GmailService
from app.domains.memory.service import MemoryService
from app.domains.planner.service import PlannerService
from app.feature.sms.sms_service import SmsService
from app.feature.research.research_service import ResearchService
from app.providers.arvan.client import provider_from_settings
from app.providers.google.client import GoogleHttpCalendarClient
from app.providers.gmail.client import GoogleHttpGmailClient


def _calendar_service(settings, runtime) -> CalendarService:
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

    return CalendarService(runtime.session_factory, settings, encryptor, client_factory)


def _gmail_service(settings, runtime) -> GmailService:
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

    return GmailService(runtime.session_factory, settings, encryptor, client_factory)


def build_agent_components(settings, runtime, *, provider=None) -> dict:
    session_factory = runtime.session_factory
    repository = SqlAlchemyAgentRepository(session_factory)
    registry = ToolRegistry()
    planner_service = PlannerService(session_factory)
    calendar_service = _calendar_service(settings, runtime)
    gmail_service = _gmail_service(settings, runtime)
    sms_service = SmsService(session_factory)
    memory_service = MemoryService(session_factory)

    planner_executor = make_planner_executor(planner_service)
    register_planner_tools(registry, planner_executor)
    register_planner_read_tools(registry)
    register_calendar_read_tools(registry)
    register_calendar_tools(registry)
    register_gmail_tools(registry)
    register_scanner_tools(registry)
    register_sms_tools(registry)
    register_sms_read_tools(registry)

    backend_executors = {(PLANNER_TOOL_NAME, PLANNER_TOOL_VERSION): planner_executor}
    for name, executor in make_planner_tool_executors(planner_service).items():
        backend_executors[(name, READ_TOOL_VERSION)] = executor
    for name, executor in make_calendar_tool_executors(calendar_service).items():
        backend_executors[(name, READ_TOOL_VERSION)] = executor
    for (name, version), executor in make_calendar_executors(calendar_service, planner_service).items():
        backend_executors[(name, version)] = executor
    for (name, version), executor in make_gmail_executors(gmail_service).items():
        backend_executors[(name, version)] = executor

    sms_executors = make_sms_executors(sms_service, planner_service, memory_service)
    for (name, version), executor in sms_executors.items():
        backend_executors[(name, version)] = executor

    resolved_provider = provider if provider is not None else provider_from_settings(settings)
    components = build_central_agent(
        repository=repository,
        provider=resolved_provider,
        registry=registry,
        backend_executors=backend_executors,
        device_delivery=PollingDeviceDelivery(repository),
        provider_timeout_seconds=settings.ai_timeout_seconds,
        memory_service=memory_service,
    )
    components["memory_service"] = memory_service

    if settings.research_enabled:
        research_service = ResearchService(
            session_factory, settings, llm_gateway=components.get("gateway")
        )
        register_research_tools(registry, deep_enabled=settings.research_deep_enabled)
        for (name, version), executor in make_research_executors(research_service).items():
            backend_executors[(name, version)] = executor
        components["research_service"] = research_service

    return components
