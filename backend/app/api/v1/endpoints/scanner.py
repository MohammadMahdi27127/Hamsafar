"""Scanner HTTP endpoints (Phase 7, OPENAPI Scanner paths).

Identity resolves through the same fail-closed
``require_authenticated_identity`` boundary as Phases 4-6 (auth
strategy B-12 unresolved); tests override that dependency. User
identity is never taken from a request body. The two POSTs carry
``x-idempotency: required`` and replay through ``idempotency_records``.

These endpoints only *record* scan metadata/findings the device
synced; they never execute anything and there is no execution
endpoint (Appendix B.10: local tools go through the Agent Tool
Invocation path, never a policy-bypassing side channel).
"""
from __future__ import annotations

from uuid import UUID

from fastapi import APIRouter, Body, Depends, Header, Query

from app.api.v1.deps import get_scanner_service
from app.core.errors import ValidationAppError
from app.core.security import require_authenticated_identity

router = APIRouter(prefix="/scanner", tags=["scanner"])


def _user_id(identity) -> str:
    if isinstance(identity, dict):
        return str(identity["user_id"])
    return str(getattr(identity, "user_id"))


def _require_key(key: str | None) -> str:
    if not key:
        raise ValidationAppError("Idempotency-Key header is required for this operation.",
                                 details=[{"field": "Idempotency-Key", "type": "missing"}])
    return key


def _path_uuid(value: str, field: str) -> UUID:
    try:
        return UUID(value)
    except (ValueError, TypeError):
        raise ValidationAppError(f"{field} must be a UUID.",
                                 details=[{"field": field, "value": str(value)[:80]}])


@router.get("/sessions")
async def list_sessions(limit: int = Query(default=30),
                        cursor: str | None = Query(default=None),
                        identity=Depends(require_authenticated_identity),
                        service=Depends(get_scanner_service)):
    return await service.list_sessions(_user_id(identity), cursor=cursor, limit=limit)


@router.post("/sessions", status_code=201)
async def create_session(body: dict = Body(...),
                         idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                         identity=Depends(require_authenticated_identity),
                         service=Depends(get_scanner_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    async def producer(session):
        result = await service.create_session(user_id, body)
        return 201, result

    _, result = await service.run_idempotent(
        user_id, scope="scanner.sessions.create", key=key,
        request_obj=body, producer=producer)
    return result


@router.get("/sessions/{session_id}")
async def get_session(session_id: str,
                      identity=Depends(require_authenticated_identity),
                      service=Depends(get_scanner_service)):
    return await service.get_session(_user_id(identity), _path_uuid(session_id, "session_id"))


@router.post("/sessions/{session_id}/sync")
async def sync_session(session_id: str,
                       body: dict = Body(...),
                       idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                       identity=Depends(require_authenticated_identity),
                       service=Depends(get_scanner_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)
    sid = _path_uuid(session_id, "session_id")

    async def producer(session):
        result = await service.sync_session(user_id, sid, body)
        return 200, result

    _, result = await service.run_idempotent(
        user_id, scope=f"scanner.sessions.sync:{sid}", key=key,
        request_obj=body, producer=producer)
    return result


@router.get("/findings")
async def list_findings(limit: int = Query(default=30),
                        cursor: str | None = Query(default=None),
                        report_id: str | None = Query(default=None),
                        identity=Depends(require_authenticated_identity),
                        service=Depends(get_scanner_service)):
    return await service.list_findings(_user_id(identity), report_id=report_id,
                                       cursor=cursor, limit=limit)


@router.get("/findings/{finding_id}")
async def get_finding(finding_id: str,
                      identity=Depends(require_authenticated_identity),
                      service=Depends(get_scanner_service)):
    return await service.get_finding(_user_id(identity), _path_uuid(finding_id, "finding_id"))
