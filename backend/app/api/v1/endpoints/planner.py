"""Planner HTTP endpoints (Phase 5, OPENAPI Planner paths).

Identity resolves through the same fail-closed
``require_authenticated_identity`` boundary as Phase 4 (token
strategy B-12 unresolved); tests override that dependency. User
identity is never taken from a request body. Every `x-idempotency:
required` POST requires an ``Idempotency-Key`` header and replays
through ``idempotency_records``.
"""
from __future__ import annotations

from datetime import datetime

from fastapi import APIRouter, Body, Depends, Header, Query, Response

from app.api.v1.deps import get_planner_service
from app.core.errors import ValidationAppError
from app.core.security import require_authenticated_identity

router = APIRouter(prefix="/planner", tags=["planner"])


def _user_id(identity) -> str:
    if isinstance(identity, dict):
        return str(identity["user_id"])
    return str(getattr(identity, "user_id"))


def _require_key(key: str | None) -> str:
    if not key:
        raise ValidationAppError("Idempotency-Key header is required for this operation.",
                                 details=[{"field": "Idempotency-Key", "type": "missing"}])
    return key


def _expected_version(body: dict) -> int:
    value = body.get("expected_version") if isinstance(body, dict) else None
    if not isinstance(value, int) or isinstance(value, bool) or value < 1:
        raise ValidationAppError("expected_version is required and must be a positive integer.",
                                 details=[{"field": "expected_version", "type": "invalid"}])
    return value


# -- proposals -------------------------------------------------------------

@router.get("/proposals/{proposal_id}")
async def get_proposal(proposal_id: str,
                       identity=Depends(require_authenticated_identity),
                       service=Depends(get_planner_service)):
    return await service.get_proposal(_user_id(identity), proposal_id)


@router.post("/proposals/{proposal_id}/approve")
async def approve_proposal(proposal_id: str, body: dict = Body(...),
                           idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                           identity=Depends(require_authenticated_identity),
                           service=Depends(get_planner_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    expected = _expected_version(body)

    async def producer(session):
        result = await service.approve_proposal(user_id, proposal_id,
                                                expected_version=expected)
        return 200, result

    _, result = await service.run_idempotent(
        user_id, scope=f"planner.proposals.approve:{proposal_id}", key=key,
        request_obj=body, producer=producer)
    return result


@router.post("/proposals/{proposal_id}/reject")
async def reject_proposal(proposal_id: str, body: dict = Body(...),
                          idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                          identity=Depends(require_authenticated_identity),
                          service=Depends(get_planner_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    expected = _expected_version(body)

    async def producer(session):
        result = await service.reject_proposal(user_id, proposal_id,
                                               expected_version=expected)
        return 200, result

    _, result = await service.run_idempotent(
        user_id, scope=f"planner.proposals.reject:{proposal_id}", key=key,
        request_obj=body, producer=producer)
    return result


@router.post("/proposals/{proposal_id}/revise")
async def revise_proposal(proposal_id: str, body: dict = Body(...),
                          idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                          identity=Depends(require_authenticated_identity),
                          service=Depends(get_planner_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    expected = _expected_version(body)
    if "items" not in body:
        raise ValidationAppError("items is required.",
                                 details=[{"field": "items", "type": "missing"}])

    async def producer(session):
        result = await service.revise_proposal(
            user_id, proposal_id, expected_version=expected,
            items=body.get("items"))
        return 200, result

    _, result = await service.run_idempotent(
        user_id, scope=f"planner.proposals.revise:{proposal_id}", key=key,
        request_obj=body, producer=producer)
    return result


# -- tasks -------------------------------------------------------------------

@router.get("/tasks")
async def list_tasks(limit: int = Query(default=30), cursor: str | None = Query(default=None),
                     identity=Depends(require_authenticated_identity),
                     service=Depends(get_planner_service)):
    return await service.list_tasks(_user_id(identity), cursor=cursor, limit=limit)


@router.post("/tasks", status_code=201)
async def create_task(body: dict = Body(...),
                      idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                      identity=Depends(require_authenticated_identity),
                      service=Depends(get_planner_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    async def producer(session):
        return 201, await service.create_task(user_id, body)

    _, result = await service.run_idempotent(
        user_id, scope="planner.tasks.create", key=key, request_obj=body, producer=producer)
    return result


@router.get("/tasks/{task_id}")
async def get_task(task_id: str,
                   identity=Depends(require_authenticated_identity),
                   service=Depends(get_planner_service)):
    return await service.get_task(_user_id(identity), task_id)


@router.patch("/tasks/{task_id}")
async def patch_task(task_id: str, body: dict = Body(...),
                     identity=Depends(require_authenticated_identity),
                     service=Depends(get_planner_service)):
    return await service.patch_task(_user_id(identity), task_id, body)


@router.delete("/tasks/{task_id}", status_code=204)
async def delete_task(task_id: str, expected_version: int = Query(...),
                      identity=Depends(require_authenticated_identity),
                      service=Depends(get_planner_service)):
    await service.delete_task(_user_id(identity), task_id, expected_version=expected_version)
    return Response(status_code=204)


@router.post("/tasks/{task_id}/complete")
async def complete_task(task_id: str, body: dict | None = Body(default=None),
                        idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                        identity=Depends(require_authenticated_identity),
                        service=Depends(get_planner_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)
    body = body or {}
    expected = body.get("expected_version")

    async def producer(session):
        return 200, await service.complete_task(user_id, task_id, expected_version=expected)

    _, result = await service.run_idempotent(
        user_id, scope=f"planner.tasks.complete:{task_id}", key=key,
        request_obj=body, producer=producer)
    return result


@router.post("/tasks/{task_id}/reschedule")
async def reschedule_task(task_id: str, body: dict = Body(...),
                          idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                          identity=Depends(require_authenticated_identity),
                          service=Depends(get_planner_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    async def producer(session):
        return 200, await service.reschedule_task(user_id, task_id, body)

    _, result = await service.run_idempotent(
        user_id, scope=f"planner.tasks.reschedule:{task_id}", key=key,
        request_obj=body, producer=producer)
    return result


# -- reminders ---------------------------------------------------------------

@router.post("/reminders", status_code=201)
async def create_reminder(body: dict = Body(...),
                          idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                          identity=Depends(require_authenticated_identity),
                          service=Depends(get_planner_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    async def producer(session):
        return 201, await service.create_reminder(user_id, body)

    _, result = await service.run_idempotent(
        user_id, scope="planner.reminders.create", key=key, request_obj=body, producer=producer)
    return result


@router.patch("/reminders/{reminder_id}")
async def patch_reminder(reminder_id: str, body: dict = Body(...),
                         identity=Depends(require_authenticated_identity),
                         service=Depends(get_planner_service)):
    return await service.patch_reminder(_user_id(identity), reminder_id, body)


@router.delete("/reminders/{reminder_id}", status_code=204)
async def delete_reminder(reminder_id: str, expected_version: int = Query(...),
                          identity=Depends(require_authenticated_identity),
                          service=Depends(get_planner_service)):
    await service.delete_reminder(_user_id(identity), reminder_id,
                                  expected_version=expected_version)
    return Response(status_code=204)


# -- recurrence --------------------------------------------------------------

@router.post("/tasks/{task_id}/recurrence", status_code=201)
async def create_recurrence(task_id: str, body: dict = Body(...),
                            idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
                            identity=Depends(require_authenticated_identity),
                            service=Depends(get_planner_service)):
    key = _require_key(idempotency_key)
    user_id = _user_id(identity)

    async def producer(session):
        return 201, await service.create_recurrence(user_id, task_id, body)

    _, result = await service.run_idempotent(
        user_id, scope=f"planner.recurrence.create:{task_id}", key=key,
        request_obj=body, producer=producer)
    return result


@router.get("/tasks/{task_id}/recurrence")
async def get_recurrence(task_id: str,
                         identity=Depends(require_authenticated_identity),
                         service=Depends(get_planner_service)):
    return await service.get_recurrence(_user_id(identity), task_id)


@router.patch("/tasks/{task_id}/recurrence")
async def update_recurrence(task_id: str, body: dict = Body(...),
                            identity=Depends(require_authenticated_identity),
                            service=Depends(get_planner_service)):
    expected = _expected_version(body)
    return await service.update_recurrence(
        _user_id(identity), task_id, body, expected_version=expected)


@router.delete("/tasks/{task_id}/recurrence", status_code=204)
async def delete_recurrence(task_id: str, expected_version: int = Query(...),
                            identity=Depends(require_authenticated_identity),
                            service=Depends(get_planner_service)):
    await service.delete_recurrence(_user_id(identity), task_id,
                                    expected_version=expected_version)
    return Response(status_code=204)


@router.get("/tasks/{task_id}/recurrence/occurrences")
async def recurrence_occurrences(task_id: str,
                                 from_: datetime = Query(alias="from"),
                                 to: datetime = Query(...),
                                 include_cancelled: bool = Query(default=True),
                                 identity=Depends(require_authenticated_identity),
                                 service=Depends(get_planner_service)):
    return await service.occurrences(
        _user_id(identity), task_id, from_, to,
        include_cancelled=include_cancelled)


# -- read models ---------------------------------------------------------------

@router.get("/agenda")
async def agenda(from_: datetime = Query(alias="from"), to: datetime = Query(...),
                 identity=Depends(require_authenticated_identity),
                 service=Depends(get_planner_service)):
    return await service.agenda(_user_id(identity), from_, to)


@router.get("/suggestions")
async def suggestions(identity=Depends(require_authenticated_identity),
                      service=Depends(get_planner_service)):
    return await service.suggestions(_user_id(identity))
