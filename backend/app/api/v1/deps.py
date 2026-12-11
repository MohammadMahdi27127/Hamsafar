"""API v1 dependency re-exports. Implementations live in app.api.deps."""
from fastapi import Request

from app.api.deps import get_db_session, get_settings
from app.core.errors import DependencyUnavailableError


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


__all__ = ["get_settings", "get_db_session", "get_agent_components"]
