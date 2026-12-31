"""Identity & access service (provisional Phase 1 minimum, B-12 open).

Implements real server-side users, devices, device-bound sessions, access
token validation, refresh-token rotation with reuse detection, logout and
ownership-checked session listing/revocation. The token policy is explicit
and provisional (see ``tokens.py``): final access/refresh expiry, JWT vs
opaque, OTP/SMS provider and rate limits remain a separate security
decision (B-12 / L-13).

No OTP/SMS is implemented here; the only login bootstrap is the
development-only endpoint gated by ``HAMSAFAR_DEV_AUTH_ENABLED`` which is
refused by configuration validation when ``HAMSAFAR_ENV=production``.
"""
from __future__ import annotations

import re
import uuid
from collections.abc import AsyncIterator, Callable, Mapping
from contextlib import asynccontextmanager
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone

from app.core.config import Settings
from app.core.errors import (
    ConflictAppError,
    ForbiddenError,
    NotFoundAppError,
    UnauthenticatedError,
    ValidationAppError,
)
from app.domains.identity.repository import IdentityRepository
from app.domains.identity.capabilities import (
    granted_capability_ids,
    validate_capability_report,
)
from app.domains.identity.tokens import (
    AccessTokenCodec,
    AccessTokenError,
    generate_refresh_token,
    hash_token,
)
from app.domains.memory.repository import MemoryRepository
from app.domains.memory.service import MemoryService
from app.domains.storage.repository import StorageRepository

_PHONE_RE = re.compile(r"^\+[1-9][0-9]{6,14}$")


@dataclass(frozen=True)
class Identity:
    """Authenticated server-derived identity (never from request fields)."""

    user_id: str
    session_id: str
    device_id: str | None = None
    granted_permissions: frozenset[str] | None = field(default=None)
    # Phase 4: the device's last validated capability report (id -> state).
    # ``None`` means the device never reported (unknown -> policy fails closed).
    capability_states: Mapping[str, str] | None = None


def _now_utc() -> datetime:
    return datetime.now(timezone.utc)


def _aware(value: datetime) -> datetime:
    """Normalise DB datetimes (SQLite returns naive; PostgreSQL is aware)."""
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc)


def _iso(value: datetime | None) -> str | None:
    return _aware(value).isoformat() if value is not None else None


def normalize_phone_e164(raw: str) -> str:
    value = raw.strip().replace(" ", "").replace("-", "")
    if value and value[0] in {"00"}:
        value = "+" + value[2:]
    if not _PHONE_RE.match(value):
        raise ValidationAppError(
            "phone_e164 must be E.164 format (for example +989121234567).",
            details=[{"field": "phone_e164", "type": "format"}],
        )
    return value


def _session_factory_of(runtime_or_factory):
    if hasattr(runtime_or_factory, "session_factory"):
        return runtime_or_factory.session_factory
    return runtime_or_factory


class IdentityService:
    def __init__(
        self,
        session_factory,
        settings: Settings,
        *,
        clock: Callable[[], datetime] = _now_utc,
    ) -> None:
        self._session_factory = _session_factory_of(session_factory)
        self._settings = settings
        self._clock = clock
        self._codec = AccessTokenCodec(settings.auth_signing_key_bytes)
        self._access_ttl = int(settings.access_token_ttl_seconds)
        self._session_ttl = int(settings.session_ttl_seconds)

    def _now(self) -> datetime:
        return _aware(self._clock())

    @asynccontextmanager
    async def _transaction(self) -> AsyncIterator:
        """Commit on success, rollback on error, always close."""
        async with self._session_factory() as db:
            try:
                yield db
                await db.commit()
            except BaseException:
                await db.rollback()
                raise

    def _issue_pair(
        self,
        *,
        session_id,
        user_id,
        device_id,
        refresh_token: str,
        now: datetime,
    ) -> dict:
        access_token, _ = self._codec.issue(
            session_id=str(session_id),
            user_id=str(user_id),
            ttl_seconds=self._access_ttl,
            now=int(now.timestamp()),
        )
        return {
            "access_token": access_token,
            "refresh_token": refresh_token,
            "token_type": "Bearer",
            "expires_in": self._access_ttl,
            "session_id": str(session_id),
            "user_id": str(user_id),
            "device_id": str(device_id) if device_id is not None else None,
        }

    # -- OTP-based authentication (production flow) ----------------------
    async def authenticate_with_otp(
        self,
        *,
        phone_e164: str,
        installation_id: uuid.UUID,
        platform: str = "android",
        app_version: str | None = None,
        os_version: str | None = None,
        device_label: str | None = None,
    ) -> dict:
        """Create or resume an account after successful OTP verification.

        Opens its own transaction.  Use :meth:`authenticate_with_otp_in_session`
        when the OTP consumption and account creation must share a session
        (the preferred path for atomicity).
        """
        now = self._now()
        async with self._transaction() as db:
            return await self._authenticate_with_otp_core(
                db=db,
                phone_e164=phone_e164,
                installation_id=installation_id,
                platform=platform,
                app_version=app_version,
                os_version=os_version,
                device_label=device_label,
                now=now,
            )

    async def authenticate_with_otp_in_session(
        self,
        *,
        db,
        phone_e164: str,
        installation_id: uuid.UUID,
        platform: str = "android",
        app_version: str | None = None,
        os_version: str | None = None,
        device_label: str | None = None,
    ) -> dict:
        """Create or resume an account using the caller-provided DB session.

        This is the preferred path: the OTP endpoint passes the same session
        that was used to consume the OTP challenge, so both OTP consumption
        and account/session creation happen in one atomic transaction.  A
        failure after OTP consumption rolls back both operations; the user
        may retry.
        """
        now = self._now()
        return await self._authenticate_with_otp_core(
            db=db,
            phone_e164=phone_e164,
            installation_id=installation_id,
            platform=platform,
            app_version=app_version,
            os_version=os_version,
            device_label=device_label,
            now=now,
        )

    async def _authenticate_with_otp_core(
        self,
        *,
        db,
        phone_e164: str,
        installation_id: uuid.UUID,
        platform: str = "android",
        app_version: str | None = None,
        os_version: str | None = None,
        device_label: str | None = None,
        now: datetime,
    ) -> dict:
        """Shared core logic for OTP-based account resolution and session issuance."""
        repo = IdentityRepository(db)
        # Look up or create the user (single-phone uniqueness enforced by DB).
        user = await repo.get_user_by_phone(phone_e164)
        if user is None:
            user = await repo.create_user(
                phone_e164=phone_e164,
                display_name=None,
                now=now,
            )
            # Provision memory profile and storage quota (Phase 4).
            from app.domains.memory.service import MemoryService
            from app.domains.memory.repository import MemoryRepository
            from app.domains.storage.repository import StorageRepository
            memory_repo = MemoryRepository(db)
            memory_service = MemoryService(memory_repo)
            await memory_service.provision_on_user_creation(user.id)
            await StorageRepository(db).ensure_quota(user.id)
        elif user.status != "active":
            raise ForbiddenError("User account is not active.")

        device = await repo.get_device_by_installation(user.id, installation_id)
        if device is None:
            device = await repo.create_device(
                user_id=user.id,
                installation_id=installation_id,
                platform=platform,
                app_version=app_version,
                os_version=os_version,
                device_label=device_label,
                now=now,
            )
        else:
            if device.status != "active":
                raise ForbiddenError("Device is revoked.")
            device = await repo.update_device(
                device,
                platform=platform,
                app_version=app_version,
                os_version=os_version,
                device_label=device_label,
                last_seen_at=now,
            )

        refresh_token = generate_refresh_token()
        session = await repo.create_session(
            user_id=user.id,
            device_id=device.id,
            refresh_token_hash=hash_token(refresh_token),
            now=now,
            expires_at=now + timedelta(seconds=self._session_ttl),
        )
        return self._issue_pair(
            session_id=session.id,
            user_id=user.id,
            device_id=device.id,
            refresh_token=refresh_token,
            now=now,
        )

    # -- provisioning (development-only bootstrap) -----------------------
    async def create_dev_session(
        self,
        *,
        installation_id: uuid.UUID,
        phone_e164: str | None = None,
        display_name: str | None = None,
        platform: str = "android",
        app_version: str | None = None,
        os_version: str | None = None,
        device_label: str | None = None,
    ) -> dict:
        now = self._now()
        normalized_phone = normalize_phone_e164(phone_e164) if phone_e164 else None
        async with self._transaction() as db:
            repo = IdentityRepository(db)
            if normalized_phone is not None:
                user = await repo.get_user_by_phone(normalized_phone)
                if user is None:
                    user = await repo.create_user(
                        phone_e164=normalized_phone,
                        display_name=display_name,
                        now=now,
                    )
                    # Phase 4: automatic memory profile provisioning
                    memory_repo = MemoryRepository(db)
                    memory_service = MemoryService(memory_repo)
                    await memory_service.provision_on_user_creation(user.id)
                    await StorageRepository(db).ensure_quota(user.id)
                elif user.status != "active":
                    raise ForbiddenError("User account is not active.")
            else:
                user = await repo.create_user(
                    phone_e164=None,
                    display_name=display_name,
                    now=now,
                )
                # Phase 4: automatic memory profile provisioning
                memory_repo = MemoryRepository(db)
                memory_service = MemoryService(memory_repo)
                await memory_service.provision_on_user_creation(user.id)
                await StorageRepository(db).ensure_quota(user.id)

            device = await repo.get_device_by_installation(user.id, installation_id)
            if device is None:
                device = await repo.create_device(
                    user_id=user.id,
                    installation_id=installation_id,
                    platform=platform,
                    app_version=app_version,
                    os_version=os_version,
                    device_label=device_label,
                    now=now,
                )
            else:
                if device.status != "active":
                    raise ForbiddenError("Device is revoked.")
                device = await repo.update_device(
                    device,
                    platform=platform,
                    app_version=app_version,
                    os_version=os_version,
                    device_label=device_label,
                    last_seen_at=now,
                )

            refresh_token = generate_refresh_token()
            session = await repo.create_session(
                user_id=user.id,
                device_id=device.id,
                refresh_token_hash=hash_token(refresh_token),
                now=now,
                expires_at=now + timedelta(seconds=self._session_ttl),
            )
            return self._issue_pair(
                session_id=session.id,
                user_id=user.id,
                device_id=device.id,
                refresh_token=refresh_token,
                now=now,
            )

    # -- refresh rotation + reuse detection ------------------------------
    async def refresh_tokens(self, refresh_token: str) -> dict:
        if not refresh_token:
            raise UnauthenticatedError("Refresh token is required.")
        presented_hash = hash_token(refresh_token)
        now = self._now()
        result: dict | None = None
        invalid = False
        reuse = False

        async with self._transaction() as db:
            repo = IdentityRepository(db)
            session = await repo.get_session_by_refresh_hash(
                presented_hash, for_update=True
            )
            if session is None:
                history = await repo.get_history_by_token_hash(presented_hash)
                if history is not None:
                    # A consumed token was replayed: revoke the whole family.
                    await repo.revoke_family(
                        token_family_id=history.token_family_id,
                        now=now,
                        reason="refresh_reuse",
                    )
                    reuse = True
                else:
                    invalid = True
            elif (
                session.status != "active"
                or session.revoked_at is not None
                or _aware(session.expires_at) <= now
            ):
                invalid = True
            else:
                if session.device_id is not None:
                    device = await repo.get_device(session.user_id, session.device_id)
                    if device is None or device.status != "active":
                        invalid = True
                if not invalid:
                    new_refresh = generate_refresh_token()
                    new_hash = hash_token(new_refresh)
                    await repo.add_token_history(
                        user_id=session.user_id,
                        session_id=session.id,
                        token_family_id=session.token_family_id,
                        token_hash=presented_hash,
                        replaced_by_hash=new_hash,
                        now=now,
                    )
                    session.refresh_token_hash = new_hash
                    session.last_used_at = now
                    await db.flush()
                    result = self._issue_pair(
                        session_id=session.id,
                        user_id=session.user_id,
                        device_id=session.device_id,
                        refresh_token=new_refresh,
                        now=now,
                    )

        if reuse:
            raise UnauthenticatedError(
                "Refresh token reuse detected; the session family was revoked."
            )
        if invalid or result is None:
            raise UnauthenticatedError("Refresh token is invalid or expired.")
        return result

    # -- access-token validation (called on every protected request) -----
    async def authenticate_access_token(self, access_token: str) -> Identity:
        try:
            claims = self._codec.verify(access_token, now=int(self._now().timestamp()))
        except AccessTokenError as exc:
            raise UnauthenticatedError("Access token is invalid or expired.") from exc
        try:
            session_uuid = uuid.UUID(claims.session_id)
        except ValueError as exc:
            raise UnauthenticatedError("Access token is invalid.") from exc

        now = self._now()
        async with self._transaction() as db:
            repo = IdentityRepository(db)
            session = await repo.get_session(session_uuid)
            if (
                session is None
                or str(session.user_id) != claims.user_id
                or session.status != "active"
                or session.revoked_at is not None
                or _aware(session.expires_at) <= now
            ):
                raise UnauthenticatedError("Session is invalid, expired, or revoked.")
            device_id: str | None = None
            capability_states: Mapping[str, str] | None = None
            if session.device_id is not None:
                device = await repo.get_device(session.user_id, session.device_id)
                if device is None or device.status != "active":
                    raise UnauthenticatedError("Device is revoked.")
                device_id = str(device.id)
                capability_states = self._resolved_capability_states(device)
            last_used = _aware(session.last_used_at) if session.last_used_at else None
            if last_used is None or (now - last_used).total_seconds() > 60:
                session.last_used_at = now
            return Identity(
                user_id=str(session.user_id),
                session_id=str(session.id),
                device_id=device_id,
                granted_permissions=granted_capability_ids(capability_states),
                capability_states=capability_states,
            )

    @staticmethod
    def _resolved_capability_states(device) -> Mapping[str, str] | None:
        """Read the device's stored capability report.

        Only catalog ids and known states are surfaced; a corrupted or
        partially unknown stored map degrades to None (unknown -> fail
        closed) instead of granting anything.
        """
        raw = getattr(device, "capabilities", None)
        if raw is None:
            return None
        if not isinstance(raw, Mapping):
            return None
        try:
            return validate_capability_report(raw)
        except ValidationAppError:
            return None

    # -- device registration ---------------------------------------------
    async def register_device(
        self,
        identity: Identity,
        *,
        installation_id: uuid.UUID,
        platform: str = "android",
        app_version: str | None = None,
        os_version: str | None = None,
        device_label: str | None = None,
    ) -> dict:
        now = self._now()
        user_id = uuid.UUID(identity.user_id)
        async with self._transaction() as db:
            repo = IdentityRepository(db)
            session = await repo.get_session(uuid.UUID(identity.session_id))
            if (
                session is None
                or session.user_id != user_id
                or session.status != "active"
            ):
                raise UnauthenticatedError("Session is invalid or revoked.")
            device = await repo.get_device_by_installation(user_id, installation_id)
            if device is None:
                device = await repo.create_device(
                    user_id=user_id,
                    installation_id=installation_id,
                    platform=platform,
                    app_version=app_version,
                    os_version=os_version,
                    device_label=device_label,
                    now=now,
                )
            else:
                if device.status != "active":
                    raise ForbiddenError("Device is revoked.")
                device = await repo.update_device(
                    device,
                    platform=platform,
                    app_version=app_version,
                    os_version=os_version,
                    device_label=device_label,
                    last_seen_at=now,
                )
            if session.device_id != device.id:
                await repo.attach_device(session, device.id)
            return {
                "id": str(device.id),
                "user_id": str(device.user_id),
                "installation_id": str(device.installation_id),
                "platform": device.platform,
                "app_version": device.app_version,
                "os_version": device.os_version,
                "device_label": device.device_label,
                "status": device.status,
                "created_at": _iso(device.created_at),
                "last_seen_at": _iso(device.last_seen_at),
            }

    # -- device capability synchronization (Phase 4) -----------------------
    async def report_device_capabilities(
        self,
        identity: Identity,
        *,
        device_id: uuid.UUID,
        capabilities: object,
        observed_at: datetime,
    ) -> dict:
        """Store one validated capability report for the session's own device.

        Ownership is enforced three ways: the device must belong to the
        authenticated user, the device must be the one bound to the
        authenticated session (a session can never update another device of
        the same user), and the device must be active. Stale reports (an
        observed_at not newer than the stored one) are rejected instead of
        overwriting newer state.
        """
        validated = validate_capability_report(capabilities)
        user_id = uuid.UUID(identity.user_id)
        if identity.device_id is None or str(device_id) != identity.device_id:
            raise ForbiddenError("Authenticated session is not bound to this device.")
        async with self._transaction() as db:
            repo = IdentityRepository(db)
            device = await repo.get_device(user_id, device_id)
            if device is None or device.status != "active":
                raise ForbiddenError("Device does not belong to the authenticated account.")
            if observed_at.tzinfo is None:
                observed_at = observed_at.replace(tzinfo=timezone.utc)
            stored = _aware(device.capabilities_observed_at) if device.capabilities_observed_at else None
            if stored is not None and observed_at <= stored:
                raise ConflictAppError(
                    "Capability report is stale; newer state is already stored."
                )
            await repo.set_device_capabilities(
                device, capabilities=validated, observed_at=observed_at,
            )
            return {
                "device_id": str(device.id),
                "status": "recorded",
                "capabilities": validated,
                "observed_at": _iso(observed_at),
            }

    # -- session management ----------------------------------------------
    async def list_sessions(self, identity: Identity) -> dict:
        async with self._transaction() as db:
            repo = IdentityRepository(db)
            sessions = await repo.list_sessions(uuid.UUID(identity.user_id))
            items = []
            for session in sessions:
                status = session.status
                if status == "active" and _aware(session.expires_at) <= self._now():
                    status = "expired"
                items.append(
                    {
                        "id": str(session.id),
                        "device_id": str(session.device_id)
                        if session.device_id is not None
                        else None,
                        "status": status,
                        "created_at": _iso(session.created_at),
                        "expires_at": _iso(session.expires_at),
                        "last_used_at": _iso(session.last_used_at),
                        "revoked_at": _iso(session.revoked_at),
                        "current": str(session.id) == identity.session_id,
                    }
                )
            return {"items": items, "next_cursor": None}

    async def logout(self, identity: Identity) -> None:
        now = self._now()
        async with self._transaction() as db:
            repo = IdentityRepository(db)
            session = await repo.get_session(uuid.UUID(identity.session_id))
            if session is None or str(session.user_id) != identity.user_id:
                return
            await repo.revoke_session(session, now=now, reason="logout")

    async def logout_all(self, identity: Identity) -> None:
        now = self._now()
        async with self._transaction() as db:
            repo = IdentityRepository(db)
            await repo.revoke_all(
                user_id=uuid.UUID(identity.user_id), now=now, reason="logout_all"
            )

    async def revoke_session(self, identity: Identity, session_id: uuid.UUID) -> None:
        now = self._now()
        async with self._transaction() as db:
            repo = IdentityRepository(db)
            session = await repo.get_session(session_id)
            if session is None or str(session.user_id) != identity.user_id:
                raise NotFoundAppError("Session not found.")
            await repo.revoke_session(session, now=now, reason="revoked_by_user")
