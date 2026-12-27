"""Authentication & session HTTP endpoints (Phase 1 provisional policy).

Implements the documented auth/session surface:
- OTP request/verify (phone-number authentication, Phase L-13)
- refresh rotation, logout/logout-all, session listing and per-session
  revocation.
- /auth/dev/session (development-only bootstrap; unavailable in production).
"""
from __future__ import annotations

import uuid
from datetime import datetime

from fastapi import APIRouter, Depends, Request, Response
from pydantic import BaseModel, Field

from app.api.deps import get_db_session, get_otp_service, get_otp_rate_limiter, get_settings
from app.core.errors import NotFoundAppError, RateLimitedError, ValidationAppError, DependencyUnavailableError
from app.core.security import require_authenticated_identity
from app.domains.identity.otp_service import (
    OtpChallengeNotFound,
    OtpExpired,
    OtpInvalid,
    OtpMaxAttemptsExceeded,
    OtpTooSoon,
    SmsSendError,
)
from app.domains.identity.rate_limit import OtpRateLimitExceeded, RateLimitBackendError
from app.domains.identity.phone import normalize_phone_number
from app.domains.identity.provider import get_identity_service

router = APIRouter(prefix="/auth", tags=["auth"])


# ─── OTP request / verify ───────────────────────────────────────────────────

class OtpRequestBody(BaseModel):
    phone_number: str = Field(min_length=7, max_length=20)
    installation_id: uuid.UUID
    platform: str = Field(default="android", min_length=1, max_length=20)
    app_version: str | None = Field(default=None, max_length=40)
    os_version: str | None = Field(default=None, max_length=40)
    device_label: str | None = Field(default=None, max_length=120)


class OtpRequestResponse(BaseModel):
    correlation_id: uuid.UUID
    resend_after: datetime
    expires_at: datetime
    # "delivered" — the provider confirmed the dispatch; "unknown" — the
    # dispatch outcome is ambiguous (timeout/5xx/malformed).  Android must
    # treat "unknown" as a neutral, retry-safe state, never a failure.
    delivery_status: str = Field(default="delivered", pattern="^(delivered|unknown)$")


class OtpVerifyBody(BaseModel):
    correlation_id: uuid.UUID
    otp_code: str = Field(min_length=6, max_length=6)
    installation_id: uuid.UUID
    phone_number: str = Field(min_length=7, max_length=20)
    platform: str = Field(default="android", min_length=1, max_length=20)
    app_version: str | None = Field(default=None, max_length=40)
    os_version: str | None = Field(default=None, max_length=40)
    device_label: str | None = Field(default=None, max_length=120)


@router.post("/otp/request", response_model=OtpRequestResponse, status_code=200)
async def request_otp(
    body: OtpRequestBody,
    request: Request,
    db=Depends(get_db_session),
    otp_service=Depends(get_otp_service),
    rate_limiter=Depends(get_otp_rate_limiter),
    settings=Depends(get_settings),
):
    """Request an OTP SMS for phone-number authentication.

    Does NOT require an existing access token.  Returns a challenge
    reference (correlation_id) that must be submitted with the OTP.
    The response is intentionally generic: it does not reveal whether
    the phone number is already registered.
    """
    if not settings.database_configured:
        raise DependencyUnavailableError("Database is not configured.")

    try:
        canonical = normalize_phone_number(body.phone_number)
    except ValidationAppError:
        # Return a generic error to prevent phone enumeration.
        raise ValidationAppError(
            "phone_number must be a valid Iranian mobile number.",
            details=[{"field": "phone_number", "type": "format"}],
        )

    from app.domains.identity.phone import phone_to_national_format
    national = phone_to_national_format(canonical)

    # Peer address comes ONLY from the transport-level socket.  Forwarded
    # headers (X-Forwarded-For and friends) are untrusted input and are never
    # used for anti-abuse accounting.
    peer_ip = request.client.host if request.client else None

    # Abuse protection runs before any persistence or SMS dispatch.  Keys use
    # the keyed phone fingerprint (never the raw number), a SHA-256 digest of
    # the peer address, and the opaque installation UUID.  Backend failures
    # fail CLOSED with a generic 503.
    try:
        await rate_limiter.check_request(
            phone_fingerprint=otp_service.phone_fingerprint(canonical),
            peer_ip=peer_ip,
            installation_id=body.installation_id,
        )
    except OtpRateLimitExceeded as exc:
        raise RateLimitedError(
            "Too many OTP requests. Please retry later.",
            retry_after_seconds=exc.retry_after_seconds,
        )
    except RateLimitBackendError:
        raise DependencyUnavailableError(
            "Could not process OTP requests at this time. Please try again shortly."
        )

    try:
        result = await otp_service.request_otp(
            db=db,
            canonical_phone=canonical,
            national_phone=national,
            request_metadata=peer_ip or "",
        )
        await db.commit()
    except OtpTooSoon as exc:
        from fastapi.responses import JSONResponse
        return JSONResponse(
            status_code=429,
            content={
                "error": {
                    "code": "OTP_TOO_SOON",
                    "message": "Please wait before requesting a new code.",
                    "retryable": True,
                    "resend_after": exc.resend_after.isoformat(),
                    "details": [],
                    "request_id": getattr(request.state, "request_id", None),
                }
            },
        )
    except SmsSendError as exc:
        # The provider explicitly rejected the request: the OTP was NOT sent.
        # Return a typed, retry-safe error; never leak provider internals.
        from app.core.errors import SmsProviderRejectedError
        raise SmsProviderRejectedError() from exc

    return OtpRequestResponse(
        correlation_id=result.correlation_id,
        resend_after=result.resend_after,
        expires_at=result.expires_at,
        delivery_status=result.delivery_status,
    )


@router.post("/otp/verify", status_code=200)
async def verify_otp(
    body: OtpVerifyBody,
    request: Request,
    db=Depends(get_db_session),
    otp_service=Depends(get_otp_service),
    rate_limiter=Depends(get_otp_rate_limiter),
    service=Depends(get_identity_service),
    settings=Depends(get_settings),
):
    """Verify an OTP code and return an authenticated session.

    Does NOT require an existing access token.  On success, returns the
    same token pair as other authentication endpoints.  On failure,
    returns a generic error that does not reveal whether the phone is
    registered.

    SECURITY: OTP consumption and account/session creation happen in the
    same database transaction.  A failure after OTP consumption but before
    session issuance rolls back the whole transaction, so the OTP challenge
    reverts to its unconsumed state and the user may retry.
    """
    if not settings.database_configured:
        raise DependencyUnavailableError("Database is not configured.")

    try:
        canonical = normalize_phone_number(body.phone_number)
    except ValidationAppError:
        raise ValidationAppError(
            "phone_number must be a valid Iranian mobile number.",
            details=[{"field": "phone_number", "type": "format"}],
        )

    # Verify-side abuse protection (per-peer-address window).  Socket-level
    # peer only; forwarded headers are untrusted.  Fails CLOSED.
    peer_ip = request.client.host if request.client else None
    try:
        await rate_limiter.check_verify(
            peer_ip=peer_ip,
            installation_id=body.installation_id,
        )
    except OtpRateLimitExceeded as exc:
        raise RateLimitedError(
            "Too many verification attempts. Please retry later.",
            retry_after_seconds=exc.retry_after_seconds,
        )
    except RateLimitBackendError:
        raise DependencyUnavailableError(
            "Could not process OTP verification at this time. Please try again shortly."
        )

    from app.domains.identity.otp_service import OtpPhoneMismatch

    try:
        await otp_service.verify_otp(
            db=db,
            correlation_id=body.correlation_id,
            submitted_code=body.otp_code,
            canonical_phone=canonical,
            purpose="login",
        )
    except (OtpChallengeNotFound, OtpExpired, OtpPhoneMismatch):
        # Persist any state transition (e.g. expired) before responding so the
        # security-relevant counter/status is durable even on failure.
        await db.commit()
        # Generic response: do not reveal which specific check failed.
        from app.core.errors import UnauthenticatedError
        raise UnauthenticatedError("OTP code is invalid or has expired.")
    except OtpMaxAttemptsExceeded:
        # The challenge lock (status=failed, attempt_count=max) is a security
        # control and MUST survive this failure; commit before responding.
        await db.commit()
        from app.core.errors import UnauthenticatedError
        raise UnauthenticatedError("Too many incorrect attempts. Please request a new code.")
    except OtpInvalid as exc:
        # Persist the atomic attempt increment before returning the error.
        await db.commit()
        from fastapi.responses import JSONResponse
        return JSONResponse(
            status_code=401,
            content={
                "error": {
                    "code": "OTP_INVALID",
                    "message": "Incorrect code.",
                    "retryable": True,
                    "attempts_remaining": exc.attempts_remaining,
                    "details": [],
                }
            },
        )

    # OTP verified — create or resume the account IN THE SAME TRANSACTION.
    # authenticate_with_otp uses its own _transaction() context manager
    # which opens a new session; we pass the existing db session directly
    # to keep OTP consumption and account creation atomic.
    result = await service.authenticate_with_otp_in_session(
        db=db,
        phone_e164=canonical,
        installation_id=body.installation_id,
        platform=body.platform,
        app_version=body.app_version,
        os_version=body.os_version,
        device_label=body.device_label,
    )
    # The session_scope in get_db_session commits here on success,
    # rolling back both OTP consumption and account creation on any error.
    return result


# ─── Dev session ────────────────────────────────────────────────────────────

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
