"""Device registration endpoint (OPENAPI ``POST /devices/register``).

The client supplies only a random installation identifier and descriptive
metadata; no hardware claim is trusted as identity. The device row is
always created/updated under the authenticated user and attached to the
current server-side session.
"""
from __future__ import annotations

import uuid

from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field

from app.core.security import require_authenticated_identity
from app.domains.identity.provider import get_identity_service

router = APIRouter(prefix="/devices", tags=["devices"])


class DeviceRegisterRequest(BaseModel):
    installation_id: uuid.UUID
    platform: str = Field(default="android", min_length=1, max_length=20)
    app_version: str | None = Field(default=None, max_length=40)
    os_version: str | None = Field(default=None, max_length=40)
    device_label: str | None = Field(default=None, max_length=120)


@router.post("/register", status_code=201)
async def register_device(
    body: DeviceRegisterRequest,
    identity=Depends(require_authenticated_identity),
    service=Depends(get_identity_service),
):
    return await service.register_device(
        identity,
        installation_id=body.installation_id,
        platform=body.platform,
        app_version=body.app_version,
        os_version=body.os_version,
        device_label=body.device_label,
    )
