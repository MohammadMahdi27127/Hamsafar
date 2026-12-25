"""Authenticated Search & Research API (Phase 7).

All operations derive ``user_id`` from the authenticated principal and never
trust client-supplied identity fields. Research jobs run on the existing
PostgreSQL-backed outbox/worker infrastructure; progress events replay via
the existing ``/agent/runs/{run_id}/events`` SSE endpoint.
"""
from __future__ import annotations

from enum import Enum
from typing import Any

from fastapi import APIRouter, Depends, Header, Request, status
from pydantic import BaseModel, ConfigDict, Field

from app.api.v1.deps import get_research_service
from app.core.errors import NotFoundAppError, ValidationAppError
from app.core.security import require_authenticated_identity
from app.feature.research.research_models import ResearchMode
from app.feature.research.research_service import ResearchService

router = APIRouter(prefix="/research", tags=["Research"])


class _Body(BaseModel):
    model_config = ConfigDict(extra="forbid")


class CreateResearchBody(_Body):
    query: str = Field(min_length=1, max_length=1000)
    mode: ResearchMode = ResearchMode.SEARCH
    locale: str | None = Field(default=None, max_length=32)
    constraints: dict[str, Any] = Field(default_factory=dict, max_length=12)
    limits: dict[str, Any] = Field(default_factory=dict, max_length=12)


def _user_id(identity) -> str:
    value = identity["user_id"] if isinstance(identity, dict) else identity.user_id
    return str(value)


def _require_key(value: str | None) -> str:
    if not value or not value.strip():
        raise ValidationAppError(
            "Idempotency-Key header is required.",
            details=[{"field": "Idempotency-Key", "type": "missing"}],
        )
    key = value.strip()
    if len(key) > 160:
        raise ValidationAppError(
            "Idempotency-Key must be at most 160 characters.",
            details=[{"field": "Idempotency-Key", "type": "too_long"}],
        )
    return key


@router.post("/jobs", status_code=status.HTTP_202_ACCEPTED)
async def create_research_job(
    body: CreateResearchBody,
    request: Request,
    identity=Depends(require_authenticated_identity),
    service: ResearchService = Depends(get_research_service),
    idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
):
    key = _require_key(idempotency_key)
    payload = body.model_dump(exclude_none=True, mode="json")
    if body.locale and "constraints" not in payload:
        payload["constraints"] = {}
    if body.locale:
        payload["constraints"]["locale"] = body.locale
    try:
        return await service.create_request(
            user_id=_user_id(identity), payload=payload, idempotency_key=key,
        )
    except ValueError as exc:
        raise ValidationAppError(str(exc)) from None


@router.get("/jobs/{job_id}")
async def get_research_status(
    job_id: str,
    identity=Depends(require_authenticated_identity),
    service: ResearchService = Depends(get_research_service),
):
    result = await service.get_status(user_id=_user_id(identity), job_id=job_id)
    if result is None:
        raise NotFoundAppError("Research job not found.")
    return result


@router.get("/jobs/{job_id}/result")
async def get_research_result(
    job_id: str,
    identity=Depends(require_authenticated_identity),
    service: ResearchService = Depends(get_research_service),
):
    result = await service.get_result(user_id=_user_id(identity), job_id=job_id)
    if result is None:
        raise NotFoundAppError("Research job not found.")
    return result


@router.post("/jobs/{job_id}/cancel")
async def cancel_research_job(
    job_id: str,
    identity=Depends(require_authenticated_identity),
    service: ResearchService = Depends(get_research_service),
    idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
):
    _require_key(idempotency_key)
    result = await service.cancel(user_id=_user_id(identity), job_id=job_id)
    if result is None:
        raise NotFoundAppError("Research job not found.")
    return result
