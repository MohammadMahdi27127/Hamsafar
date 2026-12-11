"""Security foundation boundaries (no authentication flow implemented).

Separation enforced by design (Architecture §4/§14):
- Authentication (who the user is) — NOT implemented: the final token
  strategy (JWT vs opaque, rotation, expiry) is unresolved (B-12). The
  dependency below therefore FAILS CLOSED with 401 instead of trusting
  any client-supplied value.
- Authorization/ownership — must derive identity from a valid server-side
  session in the identity phase, never from a client `user_id` field.
- Policy enforcement — deterministic Policy Engine, independent of model
  output (§62); not implemented in this foundation task.

Secrets handling: read from environment only (Settings), never logged,
never returned in error responses.
"""
from fastapi import Request

from app.core.errors import UnauthenticatedError


def reject_client_supplied_identity(payload_user_id: object = None) -> None:
    """Guard helper: a client-sent user_id is never authenticated identity."""
    if payload_user_id is not None:
        raise UnauthenticatedError("Client-supplied user_id is not trusted identity.")


async def require_authenticated_identity(request: Request):
    """Fail-closed authentication boundary placeholder.

    Replace in the Identity phase (C-10) once the token strategy is
    approved. Until then every caller receives a safe 401 envelope.
    """
    raise UnauthenticatedError()
