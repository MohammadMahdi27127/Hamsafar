"""Gmail HTTP endpoints (Phase 6).

Canonical OPENAPI paths: GET /gmail/connections,
POST /gmail/oauth/start, POST /gmail/oauth/callback,
POST /gmail/connections/{id}/sync (202, Idempotency-Key required),
POST /gmail/connections/{id}/disconnect (Idempotency-Key required),
POST /gmail/connections/{id}/enable-write (explicit write opt-in).

Identity resolves through the same fail-closed boundary as Phases 4-5;
user identity is never taken from a body. No token material ever appears
in a response. Gmail may be unconfigured (B-06): the service then fails
closed with 503.
"""
from __future__ import annotations

from fastapi import APIRouter, Body, Depends, Header

from app.api.v1.deps import get_gmail_service
from app.core.errors import ValidationAppError
from app.core.security import require_authenticated_identity

router = APIRouter(prefix="/gmail", tags=["gmail"])


def _user_id(identity) -> str:
    if isinstance(identity, dict):
        return str(identity["user_id"])
    return str(getattr(identity, "user_id"))


def _require_key(key: str | None) -> str:
    if not key:
        raise ValidationAppError("Idempotency-Key header is required for this operation.",
                                 details=[{"field": "Idempotency-Key", "type": "missing"}])
    return key


@router.get("/connections")
async def list_connections(identity=Depends(require_authenticated_identity),
                           service=Depends(get_gmail_service)):
    return await service.list_connections(_user_id(identity))


@router.post("/oauth/start")
async def oauth_start(body: dict | None = Body(default=None),
                      identity=Depends(require_authenticated_identity),
                      service=Depends(get_gmail_service)):
    body = body or {}
    # Initial connect is always read-only; `write` here is only accepted
    # together with an existing connection (reauthorization), enforced by
    # the service. See enable-write endpoint.
    return await service.start_oauth(
        _user_id(identity), write=bool(body.get("write", False)),
        connection_id=body.get("connection_id"))


@router.post("/oauth/callback")
async def oauth_callback(body: dict = Body(...),
                         identity=Depends(require_authenticated_identity),
                         service=Depends(get_gmail_service)):
    code = body.get("code")
    state = body.get("state")
    if not code or not state:
        raise ValidationAppError("code and state are required.",
                                 details=[{"field": "code/state", "type": "missing"}])
    return await service.complete_oauth(_user_id(identity), code=str(code), state=str(state))


@router.post("/connections/{connection_id}/sync")
async def trigger_sync(connection_id: str, body: dict | None = Body(default=None),
                       idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                       identity=Depends(require_authenticated_identity),
                       service=Depends(get_gmail_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    async def producer(_session):
        result = await service.sync_connection(user_id, connection_id)
        # Canonical 202-accepted shape; the MVP runs the sync inline (no
        # worker phase yet), so the outcome rides along under `result`.
        return 202, {"connection_id": connection_id, "status": "pending", "result": result}

    _, result = await service.run_idempotent(
        user_id, scope=f"gmail.sync:{connection_id}", key=key,
        request_obj=body or {}, producer=producer)
    return result


@router.post("/connections/{connection_id}/disconnect")
async def disconnect(connection_id: str, body: dict | None = Body(default=None),
                     idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                     identity=Depends(require_authenticated_identity),
                     service=Depends(get_gmail_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    async def producer(_session):
        result = await service.disconnect(user_id, connection_id)
        return 200, result

    _, result = await service.run_idempotent(
        user_id, scope=f"gmail.disconnect:{connection_id}", key=key,
        request_obj=body or {}, producer=producer)
    return result


@router.post("/connections/{connection_id}/enable-write")
async def enable_write(connection_id: str,
                       identity=Depends(require_authenticated_identity),
                       service=Depends(get_gmail_service)):
    """Explicit write opt-in: returns a reauthorization URL asking for the
    modify scope. Nothing is granted until the user completes it."""
    return await service.enable_write(_user_id(identity), connection_id)
