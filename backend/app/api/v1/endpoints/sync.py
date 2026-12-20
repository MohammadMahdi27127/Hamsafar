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
    if not body.get("device_id"):
        raise ValidationAppError("device_id is required.",
                                 details=[{"field": "device_id", "type": "missing"}])
    last_cursor = body.get("last_cursor")
    if last_cursor is not None and not isinstance(last_cursor, str):
        raise ValidationAppError("last_cursor must be a string or null.",
                                 details=[{"field": "last_cursor", "type": "invalid"}])
    return await service.bootstrap(_user_id(identity), last_cursor=last_cursor,
                                   device_id=str(body["device_id"]))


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
async def pull(body: dict | None = Body(default=None),
               identity=Depends(require_authenticated_identity),
               service=Depends(get_sync_service)):
    body = body or {}
    cursor = body.get("cursor")
    if cursor is not None and not isinstance(cursor, str):
        raise ValidationAppError("cursor must be a string or null.",
                                 details=[{"field": "cursor", "type": "invalid"}])
    raw_limit = body.get("limit")
    if isinstance(raw_limit, bool):
        raise ValidationAppError("limit must be an integer.",
                                 details=[{"field": "limit", "type": "invalid"}])
    try:
        limit = int(raw_limit if raw_limit is not None else 30)
    except (TypeError, ValueError):
        raise ValidationAppError("limit must be an integer.",
                                 details=[{"field": "limit", "type": "invalid"}])
    return await service.pull(_user_id(identity), cursor=cursor, limit=limit)


@router.post("/conflicts/{conflict_id}/resolve")
async def resolve_conflict(conflict_id: str, body: dict = Body(...),
                           idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                           identity=Depends(require_authenticated_identity),
                           service=Depends(get_sync_service)):
    if not idempotency_key:
        raise ValidationAppError("Idempotency-Key header is required for this operation.",
                                 details=[{"field": "Idempotency-Key", "type": "missing"}])
    expected_version = body.get("expected_server_version")
    if not isinstance(expected_version, int) or isinstance(expected_version, bool) \
            or expected_version < 1:
        raise ValidationAppError(
            "expected_server_version is required and must be a positive integer.",
            details=[{"field": "expected_server_version", "type": "invalid"}])
    resolution = body.get("resolution") or ""
    merged_payload = body.get("merged_payload")

    async def producer(session):
        result = await service.resolve_conflict(
            _user_id(identity), conflict_id, resolution=resolution,
            merged_payload=merged_payload, expected_server_version=expected_version)
        return 200, result

    _, result = await service.run_idempotent(
        _user_id(identity), scope=f"sync.resolve:{conflict_id}", key=idempotency_key,
        request_obj={"conflict_id": conflict_id, "resolution": resolution,
                     "merged_payload": merged_payload,
                     "expected_server_version": expected_version},
        producer=producer)
    return result
