"""Sync HTTP endpoints (Phase 5, OPENAPI Sync paths, SYNC_CONTRACT).

Identity resolves through the same fail-closed boundary as Phase 4;
device ownership is checked in the service (a device that does not
belong to the caller gets every operation rejected, never applied).
"""
from __future__ import annotations

from fastapi import APIRouter, Body, Depends, Header

from app.api.v1.deps import get_sync_service
from app.core.errors import ValidationAppError
from app.core.security import require_authenticated_identity

router = APIRouter(prefix="/sync", tags=["sync"])


def _user_id(identity) -> str:
    if isinstance(identity, dict):
        return str(identity["user_id"])
    return str(getattr(identity, "user_id"))


@router.post("/bootstrap")
async def bootstrap(body: dict = Body(...),
                    idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                    identity=Depends(require_authenticated_identity),
                    service=Depends(get_sync_service)):
    if not idempotency_key:
        raise ValidationAppError("Idempotency-Key header is required for this operation.",
                                 details=[{"field": "Idempotency-Key", "type": "missing"}])
    return await service.bootstrap(_user_id(identity), last_cursor=body.get("last_cursor"))


@router.post("/push")
async def push(body: dict = Body(...),
               identity=Depends(require_authenticated_identity),
               service=Depends(get_sync_service)):
    if not body.get("device_id"):
        raise ValidationAppError("device_id is required.",
                                 details=[{"field": "device_id", "type": "missing"}])
    return await service.push(_user_id(identity), device_id=str(body["device_id"]),
                              operations=body.get("operations") or [])


@router.post("/pull")
async def pull(body: dict = Body(default={}),
               identity=Depends(require_authenticated_identity),
               service=Depends(get_sync_service)):
    return await service.pull(_user_id(identity), cursor=body.get("cursor"),
                              limit=int(body.get("limit") or 30))


@router.post("/conflicts/{conflict_id}/resolve")
async def resolve_conflict(conflict_id: str, body: dict = Body(...),
                           idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                           identity=Depends(require_authenticated_identity),
                           service=Depends(get_sync_service)):
    if not idempotency_key:
        raise ValidationAppError("Idempotency-Key header is required for this operation.",
                                 details=[{"field": "Idempotency-Key", "type": "missing"}])
    return await service.resolve_conflict(
        _user_id(identity), conflict_id,
        resolution=body.get("resolution") or "",
        merged_payload=body.get("merged_payload"),
        expected_server_version=int(body.get("expected_server_version")))
