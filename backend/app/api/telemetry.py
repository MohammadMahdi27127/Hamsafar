import hashlib
import secrets
from datetime import datetime, timezone

from fastapi import APIRouter, Depends, Header, HTTPException, Request, status
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from ..config import settings
from ..database import get_db
from ..models.telemetry import Installation, TelemetryEvent
from ..schemas.telemetry import InstallationRegistration, TelemetryBatch

router = APIRouter(prefix="/api/v1", tags=["telemetry"])


def token_digest(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def authenticated_installation(
    authorization: str | None,
    db: Session,
) -> Installation:
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Bearer token required")
    token = authorization.removeprefix("Bearer ").strip()
    if len(token) < 40 or len(token) > 128:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid token")
    installation = db.scalar(select(Installation).where(Installation.token_hash == token_digest(token)))
    if installation is None:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Unknown installation")
    installation.last_seen_at = datetime.now(timezone.utc)
    return installation


@router.post("/installations/register", status_code=204)
def register_installation(payload: InstallationRegistration, db: Session = Depends(get_db)):
    # The installation UUID is random and the token is generated on-device. No hardware ID is used.
    installation_id = str(payload.installation_id)
    installation = db.get(Installation, installation_id)
    digest = token_digest(payload.installation_token)
    if installation is None:
        installation = Installation(
            installation_id=installation_id,
            token_hash=digest,
            app_version=payload.app_version,
            platform=payload.platform,
        )
        db.add(installation)
    else:
        installation.token_hash = digest
        installation.app_version = payload.app_version
        installation.last_seen_at = datetime.now(timezone.utc)
    db.commit()
    return None


@router.post("/telemetry/events")
def ingest_events(
    payload: TelemetryBatch,
    authorization: str | None = Header(default=None),
    db: Session = Depends(get_db),
):
    installation = authenticated_installation(authorization, db)
    inserted = 0
    for item in payload.events:
        event_id = str(item.event_id)
        if db.get(TelemetryEvent, event_id) is not None:
            continue
        db.add(TelemetryEvent(
            event_id=event_id,
            installation_id=installation.installation_id,
            session_id=item.session_id,
            kind=item.kind,
            hub=item.hub,
            action=item.action,
            source=item.source,
            code=item.code,
            severity=item.severity,
            metric_value=item.metric_value,
            app_version=item.app_version,
            webview_version=item.webview_version,
            android_api_level=item.android_api_level,
            network_type=item.network_type,
            occurred_at_ms=item.occurred_at_ms,
        ))
        inserted += 1
    db.commit()
    return {"accepted": len(payload.events), "inserted": inserted, "duplicates": len(payload.events) - inserted}


@router.post("/diagnostics/events")
def ingest_diagnostics_alias(
    payload: TelemetryBatch,
    authorization: str | None = Header(default=None),
    db: Session = Depends(get_db),
):
    return ingest_events(payload, authorization, db)


def require_admin(x_admin_token: str | None):
    if not settings.admin_token:
        raise HTTPException(status_code=503, detail="Admin API is not configured")
    if not x_admin_token or not secrets.compare_digest(x_admin_token, settings.admin_token):
        raise HTTPException(status_code=403, detail="Forbidden")


@router.get("/admin/overview")
def admin_overview(x_admin_token: str | None = Header(default=None), db: Session = Depends(get_db)):
    require_admin(x_admin_token)
    installations = db.scalar(select(func.count()).select_from(Installation)) or 0
    affected = db.scalar(select(func.count(func.distinct(TelemetryEvent.installation_id)))) or 0
    hub_rows = db.execute(
        select(
            TelemetryEvent.hub,
            func.count(),
            func.count(func.distinct(TelemetryEvent.session_id)),
            func.count(func.distinct(TelemetryEvent.installation_id)),
        )
        .where(TelemetryEvent.kind == "usage")
        .group_by(TelemetryEvent.hub)
        .order_by(func.count().desc())
    ).all()
    error_rows = db.execute(
        select(TelemetryEvent.code, func.count(), func.count(func.distinct(TelemetryEvent.installation_id)))
        .where(TelemetryEvent.kind == "diagnostic", TelemetryEvent.code.is_not(None))
        .group_by(TelemetryEvent.code).order_by(func.count().desc()).limit(20)
    ).all()
    version_rows = db.execute(
        select(TelemetryEvent.app_version, func.count(), func.count(func.distinct(TelemetryEvent.installation_id)))
        .group_by(TelemetryEvent.app_version).order_by(func.count().desc())
    ).all()
    webview_rows = db.execute(
        select(TelemetryEvent.webview_version, func.count(), func.count(func.distinct(TelemetryEvent.installation_id)))
        .where(TelemetryEvent.webview_version.is_not(None))
        .group_by(TelemetryEvent.webview_version).order_by(func.count().desc())
    ).all()
    android_rows = db.execute(
        select(TelemetryEvent.android_api_level, func.count(), func.count(func.distinct(TelemetryEvent.installation_id)))
        .group_by(TelemetryEvent.android_api_level).order_by(func.count().desc())
    ).all()
    network_rows = db.execute(
        select(TelemetryEvent.network_type, func.count(), func.count(func.distinct(TelemetryEvent.installation_id)))
        .group_by(TelemetryEvent.network_type).order_by(func.count().desc())
    ).all()
    return {
        "installations": installations,
        "affected_installations": affected,
        "hub_usage": [
            {"hub": hub, "events": count, "sessions": sessions, "installations": users}
            for hub, count, sessions, users in hub_rows
        ],
        "top_errors": [
            {
                "code": code,
                "events": count,
                "affected_installations": users,
                "is_widespread": count >= 5 and users >= 3,
            }
            for code, count, users in error_rows
        ],
        "app_versions": [{"version": version, "events": count, "installations": users} for version, count, users in version_rows],
        "webview_versions": [{"version": version, "events": count, "installations": users} for version, count, users in webview_rows],
        "android_api_levels": [{"api_level": api_level, "events": count, "installations": users} for api_level, count, users in android_rows],
        "network_types": [{"network": network, "events": count, "installations": users} for network, count, users in network_rows],
    }


@router.get("/admin/events")
def admin_events(
    limit: int = 100,
    x_admin_token: str | None = Header(default=None),
    db: Session = Depends(get_db),
):
    require_admin(x_admin_token)
    limit = min(max(limit, 1), 200)
    rows = db.scalars(select(TelemetryEvent).order_by(TelemetryEvent.received_at.desc()).limit(limit)).all()
    return [{
        "event_id": row.event_id,
        "installation_id": row.installation_id,
        "kind": row.kind,
        "hub": row.hub,
        "action": row.action,
        "source": row.source,
        "code": row.code,
        "severity": row.severity,
        "metric_value": row.metric_value,
        "app_version": row.app_version,
        "webview_version": row.webview_version,
        "android_api_level": row.android_api_level,
        "network_type": row.network_type,
        "occurred_at_ms": row.occurred_at_ms,
        "received_at": row.received_at.isoformat(),
    } for row in rows]
