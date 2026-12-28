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

from fastapi import APIRouter, Body, Depends, Header, Query
from fastapi.responses import JSONResponse, RedirectResponse

from app.api.deps import get_settings
from app.api.v1.deps import get_gmail_service, get_intelligence_service, get_job_service, get_planner_service
from app.core.errors import AppError, ConflictAppError, ValidationAppError
from app.core.security import require_authenticated_identity
from app.domains.message_intelligence.service import IntelligenceCandidate

router = APIRouter(prefix="/gmail", tags=["gmail"])
public_router = APIRouter(prefix="/gmail", tags=["gmail"])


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
        connection_id=body.get("connection_id"),
        login_hint=body.get("login_hint"))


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


@router.get("/oauth/callback")
async def oauth_callback_get(code: str | None = Query(default=None),
                             state: str | None = Query(default=None),
                             error: str | None = Query(default=None),
                             service=Depends(get_gmail_service),
                             settings=Depends(get_settings)):
    """Backend-owned OAuth redirect target (no Android Bearer token).

    Google redirects the browser here after consent; the backend exchanges
    the code, then returns only a safe status/provider/correlation to the
    app — never the code or OAuth state.
    """
    def _redirect(status: str, correlation: str | None = None) -> RedirectResponse:
        return RedirectResponse(
            settings.android_oauth_redirect_uri(
                provider="gmail", status=status, correlation=correlation),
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
# URI (https://hamsafar.aigrant.ir/gmail/oauth/callback). Reuses the exact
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
                       service=Depends(get_gmail_service),
                       job_service=Depends(get_job_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)
    await service.assert_connection(user_id, connection_id)

    job, created = await job_service.create_job(
        job_type="gmail.sync",
        payload={"user_id": user_id, "connection_id": connection_id},
        user_id=user_id,
        idempotency_key=key,
        queue="default",
    )
    return JSONResponse(
        status_code=202,
        content={"job_id": job["id"], "status": job["status"], "created": created},
    )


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


@router.post("/connections/{connection_id}/extract-intelligence")
async def extract_intelligence(
    connection_id: str,
    body: dict = Body(...),
    identity=Depends(require_authenticated_identity),
    gmail=Depends(get_gmail_service),
    service=Depends(get_intelligence_service),
    planner=Depends(get_planner_service),
):
    """Extract intelligence candidates from one Gmail message and convert
    them into a pending_approval Planner proposal.

    The message is fetched server-side through the user's own connection;
    any client-supplied content fields are ignored (never trusted). The
    proposal is created idempotently per (connection, message).
    """
    user_id = _user_id(identity)
    message_id = body.get("gmail_message_id")
    if not message_id:
        raise ValidationAppError("gmail_message_id is required in request body.",
                                  details=[{"field": "gmail_message_id", "type": "missing"}])
    # Ownership is enforced by GmailService.get_message (raises 404 for a
    # foreign/unknown connection) and the content is fetched by the backend.
    fetched = await gmail.get_message(user_id, connection_id, str(message_id))
    message = {
        "id": fetched.get("message_id"),
        "thread_id": fetched.get("thread_id"),
        "subject": fetched.get("subject"),
        "from": fetched.get("from"),
        "date": fetched.get("date"),
        "body_text": fetched.get("body_text"),
        "snippet": fetched.get("snippet"),
    }
    raw_candidates = list(service["extract_from_gmail"](message))
    raw_items = list(service["intelligence_to_proposal_items"](raw_candidates))
    proposal_items: list[dict] = []
    for idx, item in enumerate(raw_items):
        if not isinstance(item, dict):
            continue
        item_type = item.get("item_type")
        payload = dict(item.get("payload") or {})
        if item_type not in ("task", "reminder"):
            item_type = "task"
            payload.setdefault("kind", "calendar_event")
            if "due_at" not in payload and payload.get("end_at"):
                payload["due_at"] = payload["end_at"]
            elif "due_at" not in payload and payload.get("start_at"):
                payload["due_at"] = payload["start_at"]
        proposal_items.append({**item, "item_type": item_type, "position": idx, "payload": payload})
    if not proposal_items:
        raise ValidationAppError("No intelligence candidates were extracted from the message.",
                                  details=[{"field": "gmail_message_id", "type": "no_candidates"}])
    summary = f"Intelligence extraction from {connection_id}"

    async def producer(_session):
        proposal_body = await planner.create_proposal(
            user_id=user_id,
            summary=summary,
            items=proposal_items,
            expires_at=None,
            status="pending_approval",
        )
        return 200, {
            "candidates_extracted": len(raw_candidates),
            "proposal_items": proposal_items,
            "proposal": proposal_body,
        }

    _, result = await planner.run_idempotent(
        user_id,
        scope=f"gmail.extract_intelligence:{connection_id}",
        key=f"{connection_id}:{message_id}",
        request_obj={"connection_id": connection_id, "gmail_message_id": str(message_id)},
        producer=producer,
    )
    return result
