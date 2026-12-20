"""Authentication & session HTTP endpoints (Phase 1 provisional policy).

Implements the documented auth/session surface that is safe without OTP/SMS:
refresh rotation, logout/logout-all, session listing and per-session
revocation. ``/auth/dev/session`` is a development-only bootstrap and is
unavailable unless ``HAMSAFAR_DEV_AUTH_ENABLED=true`` (refused in
production). OTP request/verify endpoints stay out of scope until the SMS
provider / final auth phase (L-13).
"""
from __future__ import annotations

import uuid

from fastapi import APIRouter, Depends, Response
from pydantic import BaseModel, Field

from app.api.deps import get_settings
from app.core.errors import NotFoundAppError
from app.core.security import require_authenticated_identity
from app.domains.identity.provider import get_identity_service

router = APIRouter(prefix="/auth", tags=["auth"])


class DevSessionRequest(BaseModel):
    installation_id: uuid.UUID
    phone_e164: str | None = Field(default=None, max_length=20)
    display_name: str | None = Field(default=None, max_length=120)
    platform: str = Field(default="android", min_length=1, max_length=20)
    app_version: str | None = Field(default=None, max_length=40)
    os_version: str | None = Field(default=None, max_length=40)
    device_label: str | None = Field(default=None, max_length=120)


class RefreshRequest(BaseModel):
    refresh_token: str = Field(min_length=1, max_length=512)


@router.post("/dev/session")
async def create_dev_session(
    body: DevSessionRequest,
    settings=Depends(get_settings),
    service=Depends(get_identity_service),
):
    if not settings.dev_auth_enabled:
        # Hidden unless explicitly enabled; never reachable in production.
        raise NotFoundAppError("Not found.")
    return await service.create_dev_session(
        installation_id=body.installation_id,
        phone_e164=body.phone_e164,
        display_name=body.display_name,
        platform=body.platform,
        app_version=body.app_version,
        os_version=body.os_version,
        device_label=body.device_label,
    )


@router.post("/token/refresh")
async def refresh_token(
    body: RefreshRequest,
    service=Depends(get_identity_service),
):
    return await service.refresh_tokens(body.refresh_token)


@router.post("/logout", status_code=204)
async def logout(
    identity=Depends(require_authenticated_identity),
    service=Depends(get_identity_service),
):
    await service.logout(identity)
    return Response(status_code=204)


@router.post("/logout-all", status_code=204)
async def logout_all(
    identity=Depends(require_authenticated_identity),
    service=Depends(get_identity_service),
):
    await service.logout_all(identity)
    return Response(status_code=204)


@router.get("/sessions")
async def list_sessions(
    identity=Depends(require_authenticated_identity),
    service=Depends(get_identity_service),
):
    return await service.list_sessions(identity)


@router.delete("/sessions/{session_id}", status_code=204)
async def revoke_session(
    session_id: uuid.UUID,
    identity=Depends(require_authenticated_identity),
    service=Depends(get_identity_service),
):
    await service.revoke_session(identity, session_id)
    return Response(status_code=204)
