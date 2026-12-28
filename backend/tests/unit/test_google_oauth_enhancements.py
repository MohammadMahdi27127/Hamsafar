"""Focused tests for 30-day session lifecycle and Google OAuth enhancements."""
from __future__ import annotations

import asyncio
import base64
import uuid
from datetime import datetime, timedelta, timezone

import pytest
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

import app.db.models  # noqa: F401
from app.core.config import Settings
from app.core.errors import ConflictAppError, UnauthenticatedError, ValidationAppError
from app.core.token_crypto import EnvelopeEncryptor
from app.db.base import Base
from app.domains.calendar.service import CalendarService
from app.domains.gmail.service import GmailService
from app.domains.identity.service import IdentityService
from app.providers.google.client import SCOPE_READONLY, TokenResult as CalTokenResult
from app.providers.gmail.client import SCOPE_GMAIL_READONLY, TokenResult as GmailTokenResult

KEK = base64.b64encode(bytes(range(32))).decode("ascii")
SIGNING_KEY = base64.b64encode(b"s" * 32).decode("ascii")


@pytest.fixture
def async_session_factory(tmp_path):
    engine = create_async_engine(
        f"sqlite+aiosqlite:///{tmp_path.as_posix()}/enhancements.db",
        future=True,
    )
    factory = async_sessionmaker(engine, expire_on_commit=False)

    async def _init():
        async with engine.begin() as conn:
            await conn.run_sync(Base.metadata.create_all)

    asyncio.run(_init())
    yield factory
    asyncio.run(engine.dispose())


class _FakeGoogleClient:
    def __init__(self, *, sub: str, email: str, scopes: list[str], email_verified: bool = True):
        self.sub = sub
        self.email = email
        self.scopes = scopes
        self.email_verified = email_verified

    async def exchange_code(self, *, code, code_verifier, redirect_uri):
        return CalTokenResult(
            access_token="access-token-test",
            refresh_token="refresh-token-test",
            expires_in=3600,
            scopes=self.scopes,
        )

    async def get_userinfo(self, *, access_token):
        info = {"sub": self.sub, "email": self.email}
        if self.email_verified is not None:
            info["email_verified"] = self.email_verified
        return info

    async def revoke_token(self, *, token):
        return None


def test_30_day_session_lifetime_and_rotation_bounds(async_session_factory):
    now = [datetime(2026, 1, 1, 12, 0, tzinfo=timezone.utc)]
    settings = Settings(
        environment="test",
        auth_signing_key=SIGNING_KEY,
        access_token_ttl_seconds=900,
        session_ttl_seconds=30 * 24 * 3600,
    )
    svc = IdentityService(async_session_factory, settings, clock=lambda: now[0])

    async def _run():
        created = await svc.create_dev_session(installation_id=uuid.uuid4())
        session_id = uuid.UUID(created["session_id"])

        # Advance 15 days — refresh must succeed AND keep the original 30-day cap.
        now[0] = now[0] + timedelta(days=15)
        rotated = await svc.refresh_tokens(created["refresh_token"])
        assert rotated["refresh_token"] != created["refresh_token"]

        # Original access token is expired; new access token validates.
        with pytest.raises(UnauthenticatedError):
            await svc.authenticate_access_token(created["access_token"])
        ident = await svc.authenticate_access_token(rotated["access_token"])
        assert ident.session_id == str(session_id)

        # Advance to day 31 — session must NOT have extended beyond 30 days.
        now[0] = now[0] + timedelta(days=16)
        with pytest.raises(UnauthenticatedError):
            await svc.refresh_tokens(rotated["refresh_token"])

    asyncio.run(_run())


def test_calendar_oauth_login_hint_verified_email_and_mismatch(async_session_factory):
    enc = EnvelopeEncryptor(KEK, version="v1")
    settings = Settings(
        environment="test",
        auth_signing_key=SIGNING_KEY,
        token_kek=KEK,
        google_client_id="client-id",
        google_client_secret="client-secret",
        google_calendar_redirect_uri="https://hamsafar.aigrant.ir/calendar/oauth/callback",
    )
    identity = IdentityService(async_session_factory, settings)

    async def _run():
        user = await identity.create_dev_session(installation_id=uuid.uuid4())
        uid = user["user_id"]

        client = _FakeGoogleClient(
            sub="sub-123",
            email="actual@gmail.com",
            scopes=["openid", "email", SCOPE_READONLY],
        )
        cal = CalendarService(async_session_factory, settings, enc, lambda: client)

        # Invalid login_hint is rejected.
        with pytest.raises(ValidationAppError):
            await cal.start_oauth(uid, login_hint="not-an-email")

        # Valid login_hint is included in URL and email scope is requested.
        start = await cal.start_oauth(uid, login_hint="expected@gmail.com")
        url = start["authorization_url"]
        assert "login_hint=expected%40gmail.com" in url
        assert "email" in url
        state = url.split("state=")[1].split("&")[0]
        from urllib.parse import unquote
        state = unquote(state)

        conn = await cal.complete_oauth(uid, code="code-1", state=state)
        assert conn["account_email"] == "actual@gmail.com"
        assert conn["account_mismatch"] is True
        assert conn["expected_email"] == "expected@gmail.com"
        assert conn["capabilities"]["read"] is True
        assert conn["capabilities"]["write"] is False

        listed = await cal.list_connections(uid)
        assert listed["items"][0]["account_email"] == "actual@gmail.com"
        assert listed["items"][0]["sync_status"] == "idle"

        # Reauth with a DIFFERENT Google account must fail closed with ACCOUNT_MISMATCH.
        other_client = _FakeGoogleClient(
            sub="sub-999",
            email="other@gmail.com",
            scopes=["openid", "email", SCOPE_READONLY],
        )
        cal_other = CalendarService(async_session_factory, settings, enc, lambda: other_client)
        reauth_start = await cal_other.enable_write(uid, conn["id"])
        reauth_state = unquote(reauth_start["authorization_url"].split("state=")[1].split("&")[0])
        with pytest.raises(ConflictAppError) as exc_info:
            await cal_other.complete_oauth(uid, code="code-2", state=reauth_state)
        assert exc_info.value.code == "ACCOUNT_MISMATCH"

    asyncio.run(_run())


def test_gmail_oauth_login_hint_verified_email_and_capabilities(async_session_factory):
    enc = EnvelopeEncryptor(KEK, version="v1")
    settings = Settings(
        environment="test",
        auth_signing_key=SIGNING_KEY,
        token_kek=KEK,
        google_client_id="client-id",
        google_client_secret="client-secret",
        google_gmail_redirect_uri="https://hamsafar.aigrant.ir/gmail/oauth/callback",
    )
    identity = IdentityService(async_session_factory, settings)

    async def _run():
        user = await identity.create_dev_session(installation_id=uuid.uuid4())
        uid = user["user_id"]

        client = _FakeGoogleClient(
            sub="gmail-sub-1",
            email="user@gmail.com",
            scopes=["openid", "email", SCOPE_GMAIL_READONLY],
        )
        gmail = GmailService(async_session_factory, settings, enc, lambda: client)
        start = await gmail.start_oauth(uid, login_hint="user@gmail.com")
        url = start["authorization_url"]
        assert "login_hint=user%40gmail.com" in url
        from urllib.parse import unquote
        state = unquote(url.split("state=")[1].split("&")[0])

        conn = await gmail.complete_oauth(uid, code="code-g1", state=state)
        assert conn["account_email"] == "user@gmail.com"
        assert conn.get("account_mismatch") is None
        assert conn["capabilities"] == {"read": True, "write": False, "send": False}

    asyncio.run(_run())


@pytest.mark.parametrize("verified_flag", [False, None])
def test_unverified_or_absent_email_verified_is_not_persisted_as_account_email(
    async_session_factory, verified_flag
):
    enc = EnvelopeEncryptor(KEK, version="v1")
    settings = Settings(
        environment="test",
        auth_signing_key=SIGNING_KEY,
        token_kek=KEK,
        google_client_id="client-id",
        google_client_secret="client-secret",
        google_calendar_redirect_uri="https://hamsafar.aigrant.ir/calendar/oauth/callback",
        google_gmail_redirect_uri="https://hamsafar.aigrant.ir/gmail/oauth/callback",
    )
    identity = IdentityService(async_session_factory, settings)

    async def _run():
        from urllib.parse import unquote
        user = await identity.create_dev_session(installation_id=uuid.uuid4())
        uid = user["user_id"]

        cal_client = _FakeGoogleClient(
            sub="sub-unv",
            email="unverified@gmail.com",
            scopes=["openid", "email", SCOPE_READONLY],
            email_verified=verified_flag,
        )
        cal = CalendarService(async_session_factory, settings, enc, lambda: cal_client)
        cal_state = unquote(
            (await cal.start_oauth(uid))["authorization_url"].split("state=")[1].split("&")[0]
        )
        cal_conn = await cal.complete_oauth(uid, code="c-unv", state=cal_state)
        assert cal_conn["account_email"] is None

        gmail_client = _FakeGoogleClient(
            sub="gmail-unv",
            email="unverified@gmail.com",
            scopes=["openid", "email", SCOPE_GMAIL_READONLY],
            email_verified=verified_flag,
        )
        gmail = GmailService(async_session_factory, settings, enc, lambda: gmail_client)
        gmail_state = unquote(
            (await gmail.start_oauth(uid))["authorization_url"].split("state=")[1].split("&")[0]
        )
        gmail_conn = await gmail.complete_oauth(uid, code="g-unv", state=gmail_state)
        assert gmail_conn["account_email"] is None

    asyncio.run(_run())


def test_inactive_device_cannot_refresh_session(async_session_factory):
    from sqlalchemy import update
    from app.db.models.agent import Device

    settings = Settings(
        environment="test",
        auth_signing_key=SIGNING_KEY,
        access_token_ttl_seconds=900,
        session_ttl_seconds=30 * 24 * 3600,
    )
    svc = IdentityService(async_session_factory, settings)

    async def _run():
        created = await svc.create_dev_session(installation_id=uuid.uuid4())
        device_id = uuid.UUID(created["device_id"])
        async with async_session_factory() as db:
            await db.execute(
                update(Device).where(Device.id == device_id).values(status="revoked")
            )
            await db.commit()
        with pytest.raises(UnauthenticatedError):
            await svc.refresh_tokens(created["refresh_token"])

    asyncio.run(_run())
