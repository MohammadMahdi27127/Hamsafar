"""Gmail API v1 endpoint routes (Phase 6)."""
from __future__ import annotations

from fastapi import APIRouter, Depends, Header, Query

from pydantic import BaseModel, Field

from app.api.deps import get_settings
from app.core.errors import NotFoundAppError, ValidationAppError
from app.domains.gmail.service import GmailService
from app.providers.google.client import GoogleApiError


router = APIRouter(prefix="/gmail", tags=["gmail"])


class ConnectionResponse(BaseModel):
    id: str
    status: str
    write_enabled: bool


@router.get("/connections")
async def list_connections(
    identity=Depends(require_authenticated_identity),
    service=Depends(get_gmail_service),
):
    user_id = _user_id(identity)
    result = await service.list_connections(user_id)
    return {"items": [ConnectionResponse(**item) for item in result.items]}


@router.post("/oauth/start")
async def oauth_start(
    body: dict | None = None,
    identity=Depends(require_authenticated_identity),
    service=Depends(get_gmail_service),
):
    # Initial connect is always read-only; write only accepted together with an existing connection.
    return await service.start_oauth(_user_id(identity), write=False, connection_id=None)


@router.post("/oauth/callback")
async def oauth_callback(body: dict = Body(...),
                       identity=Depends(require_authenticated_identity),
                       service=Depends(get_gmail_service)):
    code = body.get("code")
    state = body.get("state")
    if not code or not state:
        raise ValidationAppError("code and state are required.", details=[{"field": "code/state", "type": "missing"}])
    return await service.complete_oauth(_user_id(identity), code=str(code), state=str(state))


@router.post("/connections/{connection_id}/sync")
async def trigger_sync(
    connection_id: str,
    body: dict | None = None,
    identity=Depends(require_authenticated_identity),
    service=Depends(get_gmail_service),
):
    key = _require_key(None)  # placeholder; real implementation uses Idempotency-Key header
    user_id = _user_id(identity)

    async def producer(_session):
        result = await service.sync_connection(user_id, connection_id)
        return 202, {"connection_id": connection_id, "status": "pending", "result": result}

    _, result = await service.run_idempotent(user_id, scope="gmail.sync:{connection_id}", key=key,
                                             request_obj=body or {}, producer=producer)
    return result


@router.post("/connections/{connection_id}/disconnect")
async def disconnect(
    connection_id: str,
    body: dict | None = None,
    identity=Depends(require_authenticated_identity),
    service=Depends(get_gmail_service),
):
    key = _require_key(None)
    user_id = _user_id(identity)

    async def producer(_session):
        result = await service.disconnect(user_id, connection_id)
        return 200, result

    _, result = await service.run_idempotent(user_id, scope="gmail.disconnect:{connection_id}", key=key,
                                             request_obj=body or {}, producer=producer)
    return result
