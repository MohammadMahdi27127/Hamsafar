"""Composition helper for the identity service.

Lives outside the HTTP layer so both ``core.security`` and API
dependencies can resolve the same application-scoped service. The service
is created once in the app lifespan; the lazy fallback only covers tests
that construct the app with an injected runtime.
"""
from __future__ import annotations

from fastapi import Request

from app.core.errors import DependencyUnavailableError


def get_identity_service(request: Request):
    service = getattr(request.app.state, "identity_service", None)
    if service is not None:
        return service
    runtime = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError("Database is not configured (set DATABASE_URL).")
    from app.domains.identity.service import IdentityService

    service = IdentityService(runtime.session_factory, request.app.state.settings)
    request.app.state.identity_service = service
    return service
