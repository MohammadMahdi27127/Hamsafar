"""Identity & access repository: users, devices, sessions, token history.

Repository methods only build/execute SQL through the provided AsyncSession
and flush; transaction boundaries stay in the domain service
(``session_scope``). All lookups are scoped by ``user_id`` where ownership
matters (composite tenant model).
"""
from __future__ import annotations

import uuid
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.agent import Device, User
from app.db.models.identity import Session, SessionTokenHistory


class IdentityRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    # -- users -----------------------------------------------------------
    async def get_user(self, user_id: uuid.UUID) -> User | None:
        return await self._session.get(User, user_id)

    async def get_user_by_phone(self, phone_e164: str) -> User | None:
        result = await self._session.execute(
            select(User).where(User.phone_e164 == phone_e164)
        )
        return result.scalar_one_or_none()

    async def create_user(
        self,
        *,
        phone_e164: str | None,
        display_name: str | None,
        now: datetime,
    ) -> User:
        user = User(
            phone_e164=phone_e164,
            display_name=display_name,
            status="active",
            created_at=now,
            updated_at=now,
        )
        self._session.add(user)
        await self._session.flush()
        return user

    # -- devices ---------------------------------------------------------
    async def get_device(self, user_id: uuid.UUID, device_id: uuid.UUID) -> Device | None:
        result = await self._session.execute(
            select(Device).where(Device.user_id == user_id, Device.id == device_id)
        )
        return result.scalar_one_or_none()

    async def get_device_by_installation(
        self, user_id: uuid.UUID, installation_id: uuid.UUID
    ) -> Device | None:
        result = await self._session.execute(
            select(Device).where(
                Device.user_id == user_id,
                Device.installation_id == installation_id,
            )
        )
        return result.scalar_one_or_none()

    async def create_device(
        self,
        *,
        user_id: uuid.UUID,
        installation_id: uuid.UUID,
        platform: str,
        app_version: str | None,
        os_version: str | None,
        device_label: str | None,
        now: datetime,
    ) -> Device:
        device = Device(
            user_id=user_id,
            installation_id=installation_id,
            platform=platform,
            app_version=app_version,
            os_version=os_version,
            device_label=device_label,
            status="active",
            last_seen_at=now,
            created_at=now,
            updated_at=now,
        )
        self._session.add(device)
        await self._session.flush()
        return device

    async def update_device(
        self,
        device: Device,
        *,
        platform: str | None = None,
        app_version: str | None = None,
        os_version: str | None = None,
        device_label: str | None = None,
        last_seen_at: datetime | None = None,
    ) -> Device:
        if platform is not None:
            device.platform = platform
        if app_version is not None:
            device.app_version = app_version
        if os_version is not None:
            device.os_version = os_version
        if device_label is not None:
            device.device_label = device_label
        if last_seen_at is not None:
            device.last_seen_at = last_seen_at
            device.updated_at = last_seen_at
        await self._session.flush()
        return device

    async def set_device_capabilities(
        self,
        device: Device,
        *,
        capabilities: dict,
        observed_at: datetime,
    ) -> Device:
        """Persist the latest validated capability report for one device."""
        device.capabilities = dict(capabilities)
        device.capabilities_observed_at = observed_at
        device.updated_at = observed_at
        await self._session.flush()
        return device

    # -- sessions --------------------------------------------------------
    async def get_session(
        self, session_id: uuid.UUID, *, for_update: bool = False
    ) -> Session | None:
        statement = select(Session).where(Session.id == session_id)
        if for_update:
            statement = statement.with_for_update()
        result = await self._session.execute(statement)
        return result.scalar_one_or_none()

    async def get_session_by_refresh_hash(
        self, refresh_token_hash: str, *, for_update: bool = False
    ) -> Session | None:
        statement = select(Session).where(
            Session.refresh_token_hash == refresh_token_hash
        )
        if for_update:
            statement = statement.with_for_update()
        result = await self._session.execute(statement)
        return result.scalar_one_or_none()

    async def create_session(
        self,
        *,
        user_id: uuid.UUID,
        device_id: uuid.UUID | None,
        refresh_token_hash: str,
        now: datetime,
        expires_at: datetime,
    ) -> Session:
        session = Session(
            user_id=user_id,
            device_id=device_id,
            token_family_id=uuid.uuid4(),
            refresh_token_hash=refresh_token_hash,
            status="active",
            created_at=now,
            expires_at=expires_at,
            last_used_at=now,
        )
        self._session.add(session)
        await self._session.flush()
        return session

    async def list_sessions(self, user_id: uuid.UUID) -> list[Session]:
        result = await self._session.execute(
            select(Session)
            .where(Session.user_id == user_id)
            .order_by(Session.created_at.desc())
        )
        return list(result.scalars().all())

    async def attach_device(
        self, session: Session, device_id: uuid.UUID
    ) -> Session:
        session.device_id = device_id
        await self._session.flush()
        return session

    # -- token history / revocation -------------------------------------
    async def get_history_by_token_hash(
        self, token_hash: str
    ) -> SessionTokenHistory | None:
        result = await self._session.execute(
            select(SessionTokenHistory).where(
                SessionTokenHistory.token_hash == token_hash
            )
        )
        return result.scalar_one_or_none()

    async def add_token_history(
        self,
        *,
        user_id: uuid.UUID,
        session_id: uuid.UUID,
        token_family_id: uuid.UUID,
        token_hash: str,
        replaced_by_hash: str,
        now: datetime,
    ) -> SessionTokenHistory:
        history = SessionTokenHistory(
            user_id=user_id,
            session_id=session_id,
            token_family_id=token_family_id,
            token_hash=token_hash,
            consumed_at=now,
            created_at=now,
            replaced_by_hash=replaced_by_hash,
        )
        self._session.add(history)
        await self._session.flush()
        return history

    async def revoke_session(
        self, session: Session, *, now: datetime, reason: str
    ) -> None:
        if session.status != "revoked":
            session.status = "revoked"
            session.revoked_at = now
            session.revoke_reason = reason
            await self._session.flush()

    async def revoke_family(
        self, *, token_family_id: uuid.UUID, now: datetime, reason: str
    ) -> None:
        await self._session.execute(
            update(Session)
            .where(
                Session.token_family_id == token_family_id,
                Session.status == "active",
            )
            .values(status="revoked", revoked_at=now, revoke_reason=reason)
        )
        await self._session.flush()

    async def revoke_all(
        self, *, user_id: uuid.UUID, now: datetime, reason: str
    ) -> None:
        await self._session.execute(
            update(Session)
            .where(Session.user_id == user_id, Session.status == "active")
            .values(status="revoked", revoked_at=now, revoke_reason=reason)
        )
        await self._session.flush()
