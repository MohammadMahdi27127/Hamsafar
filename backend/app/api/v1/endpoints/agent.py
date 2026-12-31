"""Agent Runtime endpoints (Phase 4, C-02 paths).

Paths follow OPENAPI.yaml §69: POST /agent/runs, GET /agent/runs/{id},
GET /agent/runs/{id}/events (SSE from durable events), POST
/agent/runs/{id}/cancel, POST /agent/invocations/{id}/confirm|reject,
POST /agent/devices/{device_id}/results.

Identity resolves through ``require_authenticated_identity`` (provisional
B-12 policy); tests override that dependency. Device context comes from
the authenticated identity. ``granted_permissions`` is read from the
resolved identity (dict key or attribute); absent means "unknown" and the
Policy Engine fails closed for tools.

Confirmation token transport (body vs header) has no canonical decision
yet: the header ``X-Confirmation-Token`` is accepted, falling back to the
body field. This is a Phase 4 transport detail for tests, flagged for
the architect, not a contract claim.
"""
from __future__ import annotations

import asyncio
import json
import logging
from collections.abc import AsyncIterator
from datetime import datetime
from typing import Literal
from uuid import UUID

from fastapi import APIRouter, BackgroundTasks, Depends, Header
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, ConfigDict, Field, field_validator

from app.agent.run_state import is_terminal
from app.agent.tool_registry import ToolResultEnvelope
from app.api.v1.deps import get_agent_components
from app.core.errors import AppError, ConflictAppError, ForbiddenError, NotFoundAppError, ValidationAppError
from app.core.security import require_authenticated_identity
logger = logging.getLogger(__name__)
router = APIRouter(prefix="/agent", tags=["agent"])


class _Body(BaseModel):
    model_config = ConfigDict(extra="forbid")


class RunMessageInput(_Body):
    type: Literal["text"] = "text"
    text: str = Field(min_length=1)


class CreateRunBody(_Body):
    message: str | RunMessageInput
    conversation_id: UUID | None = None
    device_id: UUID | None = None
    client_message_id: str | None = None
    prompt_version: str | None = None

    @field_validator("message")
    @classmethod
    def _message_not_blank(cls, value):
        text = value if isinstance(value, str) else value.text
        if not text.strip():
            raise ValueError("message must not be blank")
        return value

    @property
    def message_text(self) -> str:
        return self.message if isinstance(self.message, str) else self.message.text


class ConfirmBody(_Body):
    confirmation_id: str
    token: str | None = None
    input_hash: str


class DeviceResultBody(_Body):
    invocation_id: str
    status: str
    claim_id: str | None = Field(default=None, min_length=1, max_length=64)
    output: dict | None = None
    error_code: str | None = None
    error_message: str | None = None


class DeviceActionAckBody(_Body):
    claim_id: str = Field(min_length=1, max_length=64)


def _user_id(identity) -> str:
    if isinstance(identity, dict):
        return str(identity["user_id"])
    return str(getattr(identity, "user_id"))


def _permissions(identity) -> frozenset[str] | None:
    raw = identity.get("granted_permissions") if isinstance(identity, dict) else getattr(
        identity, "granted_permissions", None)
    return frozenset(raw) if raw is not None else None


def _capability_states(identity) -> dict[str, str] | None:
    """Phase 4: the device's reported capability states, or None (unknown)."""
    raw = identity.get("capability_states") if isinstance(identity, dict) else getattr(
        identity, "capability_states", None)
    if raw is None:
        return None
    return {str(key): str(value) for key, value in dict(raw).items()}


def _device_id(identity) -> str | None:
    raw = identity.get("device_id") if isinstance(identity, dict) else getattr(identity, "device_id", None)
    return str(raw) if raw else None


def _jsonable(value):
    if isinstance(value, datetime):
        return value.isoformat()
    return value


def _sse_frame(event: dict) -> str:
    envelope = {
        "event_id": str(event["id"]),
        "run_id": str(event["run_id"]),
        "sequence": int(event["sequence_no"]),
        "type": event["event_type"],
        "created_at": _jsonable(event["created_at"]),
        "data": event["payload"],
    }
    return (
        f"id: {envelope['event_id']}\n"
        f"event: {envelope['type']}\n"
        f"data: {json.dumps(envelope, ensure_ascii=False, separators=(',', ':'))}\n\n"
    )


def _resolve_idempotency_key(header_value: str | None, body_value: str | None) -> str:
    """Resolve canonical header and legacy body keys without echo in errors."""
    header = header_value.strip() if header_value is not None else None
    body = body_value.strip() if body_value is not None else None
    if header_value is not None and not header:
        raise ValidationAppError(
            "Idempotency-Key must not be blank.",
            details=[{"field": "Idempotency-Key", "type": "blank"}],
        )
    if body_value is not None and not body:
        raise ValidationAppError(
            "client_message_id must not be blank.",
            details=[{"field": "client_message_id", "type": "blank"}],
        )
    if header is not None and body is not None and header != body:
        raise ValidationAppError(
            "Idempotency-Key and client_message_id must match when both are supplied.",
            details=[{"field": "Idempotency-Key", "type": "mismatch"}],
        )
    key = header if header is not None else body
    if key is None:
        raise ValidationAppError(
            "Idempotency-Key header is required (or legacy client_message_id).",
            details=[{"field": "Idempotency-Key", "type": "missing"}],
        )
    if len(key) > 160:
        raise ValidationAppError(
            "Idempotency key must be at most 160 characters.",
            details=[{"field": "Idempotency-Key", "type": "max_length"}],
        )
    return key


@router.post("/runs", status_code=202)
async def create_run(body: CreateRunBody, background_tasks: BackgroundTasks,
                     idempotency_key_header: str | None = Header(default=None, alias="Idempotency-Key"),
                     identity=Depends(require_authenticated_identity),
                     components=Depends(get_agent_components)):
    orchestrator = components["orchestrator"]
    user_id = _user_id(identity)
    idempotency_key = _resolve_idempotency_key(idempotency_key_header, body.client_message_id)
    run, created = await orchestrator.accept_run(
        user_id=user_id, user_text=body.message_text,
        device_id=_device_id(identity) or (str(body.device_id) if body.device_id else None),
        conversation_id=str(body.conversation_id) if body.conversation_id else None,
        idempotency_key=idempotency_key,
        prompt_version=body.prompt_version)
    permissions = _permissions(identity)

    async def _execute() -> None:
        try:
            await orchestrator.execute(run["id"], user_id=user_id, granted_permissions=permissions,
                               capability_states=_capability_states(identity))
        except Exception:  # background failures must not kill the request cycle
            logger.exception("agent_run_background_failed run=%s", run["id"])
            # Never leave the run stuck in a non-terminal state; persist a
            # safe terminal failure through the canonical lifecycle. This
            # does not mask the original exception (already logged) and does
            # not overwrite an already-terminal run.
            try:
                await orchestrator.fail_safely(run["id"], user_id=user_id)
            except Exception:
                logger.exception("agent_run_fail_persist_failed run=%s", run["id"])

    if created:
        background_tasks.add_task(_execute)
    accepted = {k: _jsonable(run.get(k)) for k in ("id", "user_id", "conversation_id", "device_id", "status", "created_at")}
    accepted.update({
        "run_id": accepted["id"],
        "user_message_id": _jsonable(run.get("trigger_message_id")),
        "events_url": f"/api/v1/agent/runs/{accepted['id']}/events",
    })
    return accepted


@router.get("/runs/{run_id}")
async def get_run(run_id: str, identity=Depends(require_authenticated_identity),
                  components=Depends(get_agent_components)):
    run = await components["repository"].get_run(run_id, user_id=_user_id(identity))
    if run is None:
        raise NotFoundAppError("Run not found.")
    return {k: _jsonable(v) for k, v in run.items()}


@router.get("/runs/{run_id}/pending-confirmation")
async def get_pending_confirmation(run_id: str, identity=Depends(require_authenticated_identity),
                                   components=Depends(get_agent_components)):
    """Recover the owning user's current pending confirmation for a run.

    Ownership of the run, the invocation and the confirmation is verified
    (all lookups are user-scoped). While the confirmation is still pending a
    freshly rotated one-time token is returned so the client can confirm or
    reject after process death; the previous token is invalidated by the
    rotation. For any non-pending status the true status is returned with no
    token. Never exposes another user's confirmation and never returns a token
    for an expired/consumed confirmation.
    """
    user_id = _user_id(identity)
    repository = components["repository"]
    run = await repository.get_run(run_id, user_id=user_id)
    if run is None:
        raise NotFoundAppError("Run not found.")
    invocations = await repository.list_invocations_for_run(user_id=user_id, run_id=run_id)
    awaiting = [inv for inv in invocations if inv["status"] == "awaiting_confirmation"]
    if not awaiting:
        raise NotFoundAppError("No pending confirmation for this run.")
    invocation = awaiting[-1]
    confirmation = await repository.get_confirmation_by_invocation(
        invocation["id"], user_id=user_id)
    if confirmation is None:
        raise NotFoundAppError("No pending confirmation for this run.")

    recovered = await components["confirmations"].recover_pending(
        user_id=user_id, confirmation_id=confirmation["id"], invocation_id=invocation["id"])
    if recovered.status == "expired":
        # Lazy expiry must also finalize the invocation/run so a stale
        # confirmation cannot remain indefinitely actionable.
        await components["orchestrator"].expire_confirmation_if_due(
            user_id=user_id, invocation_id=invocation["id"])
    return {
        "run_id": run_id,
        "invocation_id": recovered.invocation_id,
        "confirmation_id": recovered.confirmation_id,
        "status": recovered.status,
        "bound_input_hash": recovered.bound_input_hash,
        "requested_action_summary": recovered.requested_action_summary,
        "expires_at": _jsonable(recovered.expires_at),
        "token": recovered.token,
    }


@router.get("/runs/{run_id}/events")
async def stream_run_events(run_id: str, identity=Depends(require_authenticated_identity),
                            components=Depends(get_agent_components),
                            last_event_id: str | None = Header(default=None, alias="Last-Event-ID")):
    repository = components["repository"]
    user_id = _user_id(identity)
    run = await repository.get_run(run_id, user_id=user_id)
    if run is None:
        raise NotFoundAppError("Run not found.")
    after_sequence = 0
    if last_event_id:
        parsed = _parse_last_event_id(last_event_id)
        if isinstance(parsed, int):
            after_sequence = parsed
        else:
            event = await repository.get_event(parsed)
            if event is None or str(event["run_id"]) != str(run_id) or str(event["user_id"]) != str(user_id):
                raise AppError(code="RUN_NOT_RESUMABLE", status_code=409,
                               message="Last-Event-ID is outside the retained replay window; load a run snapshot instead.")
            after_sequence = int(event["sequence_no"])

    async def _stream() -> AsyncIterator[str]:
        seen = after_sequence
        idle_polls = 0
        while True:
            fresh = await repository.get_run(run_id, user_id=user_id)
            if fresh is None:
                return
            events = await repository.list_events(
                user_id=user_id, run_id=run_id, after_sequence=seen, limit=500)
            for event in events:
                seen = max(seen, int(event["sequence_no"]))
                yield _sse_frame(event)
            if is_terminal(fresh["status"]):
                # Server closes the stream after the terminal event (§68).
                tail = await repository.list_events(
                    user_id=user_id, run_id=run_id, after_sequence=seen, limit=500)
                for event in tail:
                    seen = max(seen, int(event["sequence_no"]))
                    yield _sse_frame(event)
                return
            idle_polls += 1
            if idle_polls <= 40:  # ~2s of heartbeat tailing in Phase 4, then close
                yield ": heartbeat\n\n"
                await asyncio.sleep(0.05)
            else:
                return

    return StreamingResponse(_stream(), media_type="text/event-stream")


def _parse_last_event_id(value: str) -> int | str:
    try:
        return int(value)
    except ValueError:
        return value


@router.post("/runs/{run_id}/cancel")
async def cancel_run(run_id: str, identity=Depends(require_authenticated_identity),
                     components=Depends(get_agent_components)):
    run = await components["orchestrator"].cancel(run_id, user_id=_user_id(identity))
    return {k: _jsonable(run.get(k)) for k in ("id", "status", "error_code", "finished_at")}


@router.post("/invocations/{invocation_id}/confirm")
async def confirm_invocation(invocation_id: str, body: ConfirmBody,
                             identity=Depends(require_authenticated_identity),
                             components=Depends(get_agent_components),
                             x_confirmation_token: str | None = Header(default=None, alias="X-Confirmation-Token")):
    user_id = _user_id(identity)
    approved = await components["confirmations"].approve(
        user_id=user_id, confirmation_id=body.confirmation_id,
        invocation_id=invocation_id,
        presented_token=x_confirmation_token or body.token or "",
        presented_input_hash=body.input_hash,
        require_invocation_status="awaiting_confirmation")
    try:
        run = await components["orchestrator"].resume_after_confirmation(
            user_id=user_id,
            invocation_id=invocation_id,
            granted_permissions=_permissions(identity),
            capability_states=_capability_states(identity),
            decision_verified_at=approved.get("responded_at"),
        )
    except Exception:
        logger.exception(
            "confirmation_resume_failed invocation=%s confirmation=%s",
            invocation_id,
            body.confirmation_id,
        )
        raise
    return {"run_id": run["id"], "status": run["status"]}


@router.post("/invocations/{invocation_id}/reject")
async def reject_invocation(invocation_id: str, body: ConfirmBody,
                            identity=Depends(require_authenticated_identity),
                            components=Depends(get_agent_components),
                            x_confirmation_token: str | None = Header(default=None, alias="X-Confirmation-Token")):
    user_id = _user_id(identity)
    await components["confirmations"].reject(
        user_id=user_id, confirmation_id=body.confirmation_id,
        invocation_id=invocation_id,
        presented_token=x_confirmation_token or body.token or "",
        presented_input_hash=body.input_hash,
        require_invocation_status="awaiting_confirmation")
    run = await components["orchestrator"].reject_invocation(user_id=user_id, invocation_id=invocation_id)
    return {"run_id": run["id"], "status": run["status"]}


def _require_bound_device(identity, device_id: str) -> str:
    bound = _device_id(identity)
    if bound is None or bound != str(device_id):
        raise ForbiddenError("Authenticated session is not bound to this device.")
    return bound


@router.get("/devices/{device_id}/actions")
async def poll_device_actions(device_id: str,
                              identity=Depends(require_authenticated_identity),
                              components=Depends(get_agent_components)):
    """Claim durable Android actions for the authenticated device.

    This is authenticated long-polling's short-polling form: PostgreSQL is
    authoritative, each item carries a renewable claim lease, and the action
    remains tied to its original run/conversation/invocation.
    """
    _require_bound_device(identity, device_id)
    user_id = _user_id(identity)
    repository = components["repository"]
    expired = await repository.expire_device_invocations(user_id=user_id, device_id=device_id)
    for invocation in expired:
        # Expiration is terminal for this run. Do not call normal device-result
        # continuation after the invocation has already been failed.
        await components["orchestrator"].fail_safely(
            invocation["run_id"], user_id=user_id,
            error_code="DEVICE_ACTION_EXPIRED")
    actions = await repository.claim_device_invocations(
        user_id=user_id, device_id=device_id, limit=20, lease_seconds=300)
    items = []
    for action in actions:
        run = await repository.get_run(action["run_id"], user_id=user_id)
        if run is None:
            continue
        items.append({
            "invocation_id": action["id"],
            "run_id": action["run_id"],
            "conversation_id": run["conversation_id"],
            "device_id": device_id,
            "tool_name": action["tool_name"],
            "tool_version": action["tool_version"],
            "input_schema_version": action["input_schema_version"],
            "input_hash": action["input_hash"],
            "input_payload": action.get("input_payload") or {},
            "risk_level": action["risk_level"],
            "claim_id": action["delivery_claim_id"],
            "claim_expires_at": _jsonable(action.get("delivery_claim_expires_at")),
            "expires_at": _jsonable(action.get("device_action_expires_at")),
        })
    return {"items": items, "next_cursor": None}


@router.post("/devices/{device_id}/actions/{invocation_id}/ack")
async def acknowledge_device_action(device_id: str, invocation_id: str, body: DeviceActionAckBody,
                                    identity=Depends(require_authenticated_identity),
                                    components=Depends(get_agent_components)):
    _require_bound_device(identity, device_id)
    acknowledged = await components["repository"].acknowledge_device_invocation(
        user_id=_user_id(identity), device_id=device_id, invocation_id=invocation_id,
        claim_id=body.claim_id)
    if not acknowledged:
        raise ConflictAppError("Device action claim is stale, unknown, or already acknowledged.")
    return {"invocation_id": invocation_id, "status": "acknowledged"}


@router.post("/devices/{device_id}/results")
async def submit_device_result(device_id: str, body: DeviceResultBody, background_tasks: BackgroundTasks,
                               identity=Depends(require_authenticated_identity),
                               components=Depends(get_agent_components)):
    _require_bound_device(identity, device_id)
    user_id = _user_id(identity)
    envelope = ToolResultEnvelope(
        invocation_id=body.invocation_id, status=body.status, output=body.output,
        error_code=body.error_code, error_message=body.error_message)
    invocation = await components["dispatcher"].receive_device_result(
        user_id=user_id, device_id=device_id, envelope=envelope, claim_id=body.claim_id)

    async def _resume() -> None:
        try:
            await components["orchestrator"].resume_after_device_result(
                user_id=user_id, invocation_id=invocation["id"],
                granted_permissions=_permissions(identity),
                capability_states=_capability_states(identity))
        except Exception:
            logger.exception("agent_device_resume_failed invocation=%s", invocation["id"])
            try:
                await components["orchestrator"].fail_safely(
                    invocation["run_id"], user_id=user_id)
            except Exception:
                logger.exception("agent_device_resume_fail_persist_failed run=%s",
                                 invocation["run_id"])

    background_tasks.add_task(_resume)
    return {"invocation_id": invocation["id"], "status": invocation["status"]}
