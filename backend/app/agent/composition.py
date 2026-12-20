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
from app.agent.scanner_tools import register_scanner_tools
from app.agent.tool_registry import ToolRegistry
from app.db.repositories.agent_repository import SqlAlchemyAgentRepository
from app.domains.planner.service import PlannerService
from app.providers.arvan.client import provider_from_settings


def build_agent_components(settings, runtime, *, provider=None) -> dict:
    session_factory = runtime.session_factory
    repository = SqlAlchemyAgentRepository(session_factory)
    registry = ToolRegistry()
    planner_service = PlannerService(session_factory)
    planner_executor = make_planner_executor(planner_service)
    register_planner_tools(registry, planner_executor)
    register_scanner_tools(registry)
    resolved_provider = provider if provider is not None else provider_from_settings(settings)
    return build_central_agent(
        repository=repository,
        provider=resolved_provider,
        registry=registry,
        backend_executors={
            (PLANNER_TOOL_NAME, PLANNER_TOOL_VERSION): planner_executor,
        },
        provider_timeout_seconds=settings.ai_timeout_seconds,
    )
