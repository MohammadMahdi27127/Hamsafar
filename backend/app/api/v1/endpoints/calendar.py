"""Calendar HTTP endpoints (OPENAPI Calendar paths).

Canonical OPENAPI paths: GET /calendar/connections,
POST /calendar/oauth/start, POST /calendar/oauth/callback,
POST /calendar/connections/{id}/sync (202, Idempotency-Key required),
POST /calendar/connections/{id}/disconnect (Idempotency-Key required).

Additive endpoints (OPENAPI gap flagged for architect ratification —
the Phase 6 brief requires calendar selection, explicit write opt-in,
sync-record visibility and user-driven conflict resolution, none of
which have canonical paths yet): GET .../calendars,
POST .../calendars/select, POST .../enable-write,
GET .../records, POST .../records/{record_id}/resolve.

Identity resolves through the same fail-closed boundary as Phases 4-5;
user identity is never taken from a body. Token material never appears
in any response. Google may be unconfigured (B-06): the service then
fails closed with 503.
"""
from __future__ import annotations

from fastapi import APIRouter, Body, Depends, Header, Query
from fastapi.responses import JSONResponse, RedirectResponse

from app.api.deps import get_settings
from app.api.v1.deps import get_calendar_service, get_job_service
from app.core.errors import AppError, ConflictAppError, ValidationAppError
from app.core.security import require_authenticated_identity

router = APIRouter(prefix="/calendar", tags=["calendar"])
public_router = APIRouter(prefix="/calendar", tags=["calendar"])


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
                           service=Depends(get_calendar_service)):
    return await service.list_connections(_user_id(identity))


@router.post("/oauth/start")
async def oauth_start(body: dict | None = Body(default=None),
                      identity=Depends(require_authenticated_identity),
                      service=Depends(get_calendar_service)):
    body = body or {}
    # Initial connect is always read-only; `write` here is only accepted
    # together with an existing connection (reauthorization), enforced
    # by the service. See enable-write endpoint.
    return await service.start_oauth(
        _user_id(identity), write=bool(body.get("write", False)),
        connection_id=body.get("connection_id"),
        login_hint=body.get("login_hint"))


@router.post("/oauth/callback")
async def oauth_callback(body: dict = Body(...),
                         identity=Depends(require_authenticated_identity),
                         service=Depends(get_calendar_service)):
    code = body.get("code")
    state = body.get("state")
    if not code or not state:
        raise ValidationAppError("code and state are required.",
                                 details=[{"field": "code/state", "type": "missing"}])
    return await service.complete_oauth(_user_id(identity), code=str(code), state=str(state))


@router.get("/oauth/callback")
async def oauth_callback_get(code: str | None = Query(default=None),
                             state: str | None = Query(default=None),
                             error: str | None = Query(default=None),
                             service=Depends(get_calendar_service),
                             settings=Depends(get_settings)):
    """Backend-owned OAuth redirect target (no Android Bearer token).

    Google redirects the browser here after consent. The backend exchanges
    the code itself, then hands the browser back to the app with only a
    safe status/provider/correlation — never the code or state.
    """
    def _redirect(status: str, correlation: str | None = None) -> RedirectResponse:
        return RedirectResponse(
            settings.android_oauth_redirect_uri(
                provider="calendar", status=status, correlation=correlation),
            status_code=303,
        )

    if error or not code or not state:
        if state:
            try:
                payload = service.decode_callback_state(state)
                await service._claim_oauth_state(payload["uid"], payload)
            except AppError:
                pass
        return _redirect("cancelled" if error == "access_denied" else "error")
    try:
        conn = await service.complete_oauth_from_state(code=str(code), state=str(state))
    except ConflictAppError as exc:
        if getattr(exc, "code", None) == "ACCOUNT_MISMATCH":
            return _redirect("account_mismatch")
        return _redirect("error")
    except AppError:
        return _redirect("error")
    status = "account_mismatch" if conn.get("account_mismatch") else "connected"
    return _redirect(status, conn.get("id"))


# Public unprefixed alias matching the registered Google Cloud Console redirect
# URI (https://hamsafar.aigrant.ir/calendar/oauth/callback). Reuses the exact
# same handler and dependencies without duplicating any OAuth or security logic.
public_router.add_api_route(
    "/oauth/callback",
    oauth_callback_get,
    methods=["GET"],
    include_in_schema=False,
)


@router.post("/connections/{connection_id}/sync")
async def trigger_sync(connection_id: str, body: dict | None = Body(default=None),
                       idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                       identity=Depends(require_authenticated_identity),
                       service=Depends(get_calendar_service),
                       job_service=Depends(get_job_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)
    # Verify ownership before enqueueing so a foreign/unknown connection
    # cannot create an orphan job. The actual sync runs durably in a worker
    # (CalendarService.sync_connection), never inline in the request.
    await service.assert_connection(user_id, connection_id)
    job, created = await job_service.create_job(
        job_type="calendar.sync",
        payload={"user_id": user_id, "connection_id": connection_id},
        user_id=user_id,
        idempotency_key=key,
        queue="default",
    )
    return JSONResponse(
        status_code=202,
        content={"connection_id": connection_id, "job_id": job["id"],
                 "status": job["status"], "created": created},
    )


@router.post("/connections/{connection_id}/disconnect")
async def disconnect(connection_id: str, body: dict | None = Body(default=None),
                     idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                     identity=Depends(require_authenticated_identity),
                     service=Depends(get_calendar_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    async def producer(_session):
        result = await service.disconnect(user_id, connection_id)
        return 200, result

    _, result = await service.run_idempotent(
        user_id, scope=f"calendar.disconnect:{connection_id}", key=key,
        request_obj=body or {}, producer=producer)
    return result


@router.get("/connections/{connection_id}/calendars")
async def list_calendars(connection_id: str,
                         identity=Depends(require_authenticated_identity),
                         service=Depends(get_calendar_service)):
    return await service.list_calendars(_user_id(identity), connection_id)


@router.post("/connections/{connection_id}/calendars/select")
async def select_calendar(connection_id: str, body: dict = Body(...),
                          identity=Depends(require_authenticated_identity),
                          service=Depends(get_calendar_service)):
    calendar_id = body.get("calendar_id")
    if not calendar_id:
        raise ValidationAppError("calendar_id is required.",
                                 details=[{"field": "calendar_id", "type": "missing"}])
    return await service.select_calendar(_user_id(identity), connection_id, str(calendar_id))


@router.post("/connections/{connection_id}/enable-write")
async def enable_write(connection_id: str,
                       identity=Depends(require_authenticated_identity),
                       service=Depends(get_calendar_service)):
    """Explicit write opt-in: returns a reauthorization URL asking for
    the write scope. Nothing is granted until the user completes it."""
    return await service.enable_write(_user_id(identity), connection_id)


@router.get("/connections/{connection_id}/records")
async def list_records(connection_id: str, status: str | None = Query(default=None),
                       identity=Depends(require_authenticated_identity),
                       service=Depends(get_calendar_service)):
    return await service.list_records(_user_id(identity), connection_id, status=status)


@router.post("/connections/{connection_id}/records/{record_id}/resolve")
async def resolve_record(connection_id: str, record_id: str, body: dict = Body(...),
                         idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                         identity=Depends(require_authenticated_identity),
                         service=Depends(get_calendar_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)
    action = body.get("action")
    if not action:
        raise ValidationAppError("action is required.",
                                 details=[{"field": "action", "type": "missing"}])

    async def producer(_session):
        result = await service.resolve_record(user_id, connection_id, record_id, str(action))
        return 200, result

    _, result = await service.run_idempotent(
        user_id, scope=f"calendar.records.resolve:{record_id}", key=key,
        request_obj=body, producer=producer)
    return result
