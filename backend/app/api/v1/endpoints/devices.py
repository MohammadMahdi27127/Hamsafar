"""Device endpoints (registration + capability synchronization).

``POST /devices/register``: the client supplies only a random installation
identifier and descriptive metadata; no hardware claim is trusted as identity.
The device row is always created/updated under the authenticated user and
attached to the current server-side session.

``POST /devices/{device_id}/capabilities``: the authenticated device reports
its current capability states (stable permission ids from the Android local
tool manifests). The report is validated against the server-side catalog and
only accepted for the device bound to the authenticated session.
"""
from __future__ import annotations

import uuid
from datetime import datetime

from fastapi import APIRouter, Depends
from pydantic import BaseModel, ConfigDict, Field

from app.core.security import require_authenticated_identity
from app.domains.identity.provider import get_identity_service

router = APIRouter(prefix="/devices", tags=["devices"])


class DeviceRegisterRequest(BaseModel):
    installation_id: uuid.UUID
    platform: str = Field(default="android", min_length=1, max_length=20)
    app_version: str | None = Field(default=None, max_length=40)
    os_version: str | None = Field(default=None, max_length=40)
    device_label: str | None = Field(default=None, max_length=120)


class DeviceCapabilityReportRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    capabilities: dict[str, str]
    observed_at: datetime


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


@router.post("/{device_id}/capabilities", status_code=200)
async def report_device_capabilities(
    device_id: uuid.UUID,
    body: DeviceCapabilityReportRequest,
    identity=Depends(require_authenticated_identity),
    service=Depends(get_identity_service),
):
    return await service.report_device_capabilities(
        identity,
        device_id=device_id,
        capabilities=body.capabilities,
        observed_at=body.observed_at,
    )
