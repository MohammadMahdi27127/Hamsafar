"""Security boundary: server-derived authentication identity.

- Authentication: Bearer access token only (never query string, never a
  client-supplied ``user_id``). The token is validated by the identity
  service against the server-side session (status/expiry/device) on every
  request, so revocation is immediate.
- Policy: provisional token policy (B-12 still BLOCKED) — see
  ``app/domains/identity/tokens.py``. Missing/invalid credentials always
  fail closed with the shared 401 error envelope.
- Authorization/ownership stays in the domain services/repositories,
  scoped by the authenticated ``user_id``.
- Secrets are read from environment configuration only and never logged.
"""
from __future__ import annotations

from fastapi import Request

from app.core.errors import UnauthenticatedError
from app.domains.identity.provider import get_identity_service


def reject_client_supplied_identity(payload_user_id: object = None) -> None:
    """Guard helper: a client-sent user_id is never authenticated identity."""
    if payload_user_id is not None:
        raise UnauthenticatedError("Client-supplied user_id is not trusted identity.")


async def require_authenticated_identity(request: Request):
    """Resolve the authenticated identity from a valid Bearer access token."""
    header = request.headers.get("Authorization")
    if not header:
        raise UnauthenticatedError("Authentication required.")
    scheme, _, token = header.partition(" ")
    token = token.strip()
    if scheme.lower() != "bearer" or not token:
        raise UnauthenticatedError("Bearer access token required.")
    service = get_identity_service(request)
    return await service.authenticate_access_token(token)
