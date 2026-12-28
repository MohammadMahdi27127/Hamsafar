"""Backend-owned GET OAuth callback tests (Phase A).

No client Bearer token is required on the browser redirect target; the
backend exchanges the code and hands the browser back to the app with only
a safe status/provider/correlation. The authorization code and OAuth state
must never appear in the redirect.
"""
from __future__ import annotations

from fastapi.testclient import TestClient

from app.api.v1.deps import get_calendar_service, get_gmail_service
from app.main import create_app


class _FakeCalendarService:
    def __init__(self):
        self.claimed: list[tuple] = []
        self.completed: list[tuple] = []

    def decode_callback_state(self, state):
        return {"uid": "user-1", "nonce": "n-1", "exp": 9999999999, "verifier": "v" * 43}

    async def _claim_oauth_state(self, user_id, payload):
        self.claimed.append((user_id, payload["nonce"]))

    async def complete_oauth_from_state(self, *, code, state):
        self.completed.append((code, state))
        return {"id": "conn-1"}


class _FakeGmailService(_FakeCalendarService):
    pass


def _client(fake_calendar, fake_gmail):
    app = create_app()
    app.dependency_overrides[get_calendar_service] = lambda: fake_calendar
    app.dependency_overrides[get_gmail_service] = lambda: fake_gmail
    return TestClient(app, raise_server_exceptions=False)


def test_calendar_get_callback_redirects_without_leaking_code_or_state():
    fake = _FakeCalendarService()
    client = _client(fake, _FakeGmailService())
    resp = client.get(
        "/api/v1/calendar/oauth/callback",
        params={"code": "SECRET-CODE", "state": "SECRET-STATE"},
        follow_redirects=False,
    )
    assert resp.status_code == 303
    location = resp.headers["location"]
    assert location.startswith("hamsafar://oauth/callback?")
    assert "status=connected" in location and "provider=calendar" in location
    assert "SECRET-CODE" not in location and "SECRET-STATE" not in location
    assert fake.completed == [("SECRET-CODE", "SECRET-STATE")]
    assert fake.claimed == []


def test_gmail_get_callback_cancelled_claims_state_and_reports_cancelled():
    cal = _FakeCalendarService()
    gmail = _FakeGmailService()
    client = _client(cal, gmail)
    resp = client.get(
        "/api/v1/gmail/oauth/callback",
        params={"error": "access_denied", "state": "SECRET-STATE"},
        follow_redirects=False,
    )
    assert resp.status_code == 303
    location = resp.headers["location"]
    assert location.startswith("hamsafar://oauth/callback?")
    assert "status=cancelled" in location and "provider=gmail" in location
    assert "SECRET-STATE" not in location
    # The single-use state is burned even on the cancel path (replay safe).
    assert gmail.claimed == [("user-1", "n-1")]
    assert gmail.completed == []


def test_gmail_get_callback_other_error_reports_error():
    cal = _FakeCalendarService()
    gmail = _FakeGmailService()
    client = _client(cal, gmail)
    resp = client.get(
        "/api/v1/gmail/oauth/callback",
        params={"error": "temporarily_unavailable", "state": "SECRET-STATE"},
        follow_redirects=False,
    )
    assert resp.status_code == 303
    location = resp.headers["location"]
    assert "status=error" in location and "provider=gmail" in location
    assert "SECRET-STATE" not in location
    assert gmail.claimed == [("user-1", "n-1")]
    assert gmail.completed == []


def test_calendar_get_callback_account_mismatch_reports_mismatch():
    class _MismatchCalendar(_FakeCalendarService):
        async def complete_oauth_from_state(self, *, code, state):
            self.completed.append((code, state))
            return {"id": "conn-2", "account_mismatch": True}

    fake = _MismatchCalendar()
    client = _client(fake, _FakeGmailService())
    resp = client.get(
        "/api/v1/calendar/oauth/callback",
        params={"code": "CODE-2", "state": "STATE-2"},
        follow_redirects=False,
    )
    assert resp.status_code == 303
    location = resp.headers["location"]
    assert "status=account_mismatch" in location and "provider=calendar" in location
    assert "correlation=conn-2" in location
    assert "CODE-2" not in location and "STATE-2" not in location


# -- public unprefixed callback aliases -------------------------------------

def test_public_calendar_and_gmail_callback_aliases_reuse_handlers():
    cal = _FakeCalendarService()
    gmail = _FakeGmailService()
    client = _client(cal, gmail)

    r_cal = client.get(
        "/calendar/oauth/callback",
        params={"code": "CAL-SECRET-CODE", "state": "CAL-SECRET-STATE"},
        follow_redirects=False,
    )
    assert r_cal.status_code == 303
    assert "status=connected" in r_cal.headers["location"]
    assert "provider=calendar" in r_cal.headers["location"]
    assert "CAL-SECRET-CODE" not in r_cal.headers["location"]
    assert "CAL-SECRET-STATE" not in r_cal.headers["location"]
    assert cal.completed == [("CAL-SECRET-CODE", "CAL-SECRET-STATE")]

    r_gmail = client.get(
        "/gmail/oauth/callback",
        params={"error": "access_denied", "state": "GMAIL-SECRET-STATE"},
        follow_redirects=False,
    )
    assert r_gmail.status_code == 303
    assert "status=cancelled" in r_gmail.headers["location"]
    assert "provider=gmail" in r_gmail.headers["location"]
    assert "GMAIL-SECRET-STATE" not in r_gmail.headers["location"]
    assert gmail.claimed == [("user-1", "n-1")]
    assert gmail.completed == []


def test_public_callback_aliases_exchange_with_exact_unprefixed_redirect_uri(tmp_path, caplog):
    import asyncio
    import base64
    import uuid
    from urllib.parse import parse_qs, urlparse

    import pytest
    from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

    import app.db.models  # noqa: F401
    from app.core.config import Settings
    from app.core.token_crypto import EnvelopeEncryptor
    from app.db.base import Base
    from app.domains.calendar.service import CalendarService
    from app.domains.gmail.service import GmailService
    from app.domains.identity.service import IdentityService
    from app.providers.gmail.client import SCOPE_GMAIL_READONLY
    from app.providers.google.client import SCOPE_READONLY, TokenResult

    kek = base64.b64encode(bytes(range(32))).decode("ascii")
    signing_key = base64.b64encode(b"z" * 32).decode("ascii")
    cal_redirect = "https://hamsafar.aigrant.ir/calendar/oauth/callback"
    gmail_redirect = "https://hamsafar.aigrant.ir/gmail/oauth/callback"

    engine = create_async_engine(f"sqlite+aiosqlite:///{tmp_path.as_posix()}/cb.db", future=True)
    factory = async_sessionmaker(engine, expire_on_commit=False)

    async def _setup():
        async with engine.begin() as conn:
            await conn.run_sync(Base.metadata.create_all)

    asyncio.run(_setup())

    settings = Settings(
        environment="test",
        auth_signing_key=signing_key,
        token_kek=kek,
        google_client_id="12345-valid.apps.googleusercontent.com",
        google_client_secret="SUPER-SECRET-VALUE",
        google_calendar_redirect_uri=cal_redirect,
        google_gmail_redirect_uri=gmail_redirect,
    )
    enc = EnvelopeEncryptor(kek, version="v1")
    identity = IdentityService(factory, settings)
    user = asyncio.run(identity.create_dev_session(installation_id=uuid.uuid4()))
    uid = user["user_id"]

    recorded_exchanges: list[tuple[str, str]] = []

    class _MockGoogle:
        def __init__(self, label: str, scopes: list[str]):
            self._label = label
            self._scopes = scopes

        async def exchange_code(self, *, code, code_verifier, redirect_uri):
            recorded_exchanges.append((self._label, redirect_uri))
            return TokenResult(
                access_token="ACCESS-SECRET",
                refresh_token="REFRESH-SECRET",
                expires_in=3600,
                scopes=self._scopes,
            )

        async def get_userinfo(self, *, access_token):
            return {"sub": f"{self._label}-sub-1", "email": f"{self._label}@gmail.com", "email_verified": True}

        async def revoke_token(self, *, token):
            return None

    cal_svc = CalendarService(
        factory, settings, enc,
        lambda: _MockGoogle("calendar", ["openid", "email", SCOPE_READONLY]),
    )
    gmail_svc = GmailService(
        factory, settings, enc,
        lambda: _MockGoogle("gmail", ["openid", "email", SCOPE_GMAIL_READONLY]),
    )

    app = create_app(settings=settings)
    app.dependency_overrides[get_calendar_service] = lambda: cal_svc
    app.dependency_overrides[get_gmail_service] = lambda: gmail_svc
    client = TestClient(app, raise_server_exceptions=False)

    cal_start = asyncio.run(cal_svc.start_oauth(uid))
    cal_state = parse_qs(urlparse(cal_start["authorization_url"]).query)["state"][0]
    gmail_start = asyncio.run(gmail_svc.start_oauth(uid))
    gmail_state = parse_qs(urlparse(gmail_start["authorization_url"]).query)["state"][0]

    with caplog.at_level("DEBUG"):
        # Valid unprefixed calendar callback exchanges with exact unprefixed URI.
        r1 = client.get(
            "/calendar/oauth/callback",
            params={"code": "CODE-CAL-1", "state": cal_state},
            follow_redirects=False,
        )
        assert r1.status_code == 303
        assert "status=connected" in r1.headers["location"]
        assert "provider=calendar" in r1.headers["location"]

        # Replaying the exact same state on /api/v1/... is rejected (single-use shared!).
        r1_replay = client.get(
            "/api/v1/calendar/oauth/callback",
            params={"code": "CODE-CAL-1", "state": cal_state},
            follow_redirects=False,
        )
        assert r1_replay.status_code == 303
        assert "status=error" in r1_replay.headers["location"]

        # Valid unprefixed gmail callback exchanges with exact unprefixed URI.
        r2 = client.get(
            "/gmail/oauth/callback",
            params={"code": "CODE-GMAIL-1", "state": gmail_state},
            follow_redirects=False,
        )
        assert r2.status_code == 303
        assert "status=connected" in r2.headers["location"]
        assert "provider=gmail" in r2.headers["location"]

        # Cross-provider state rejected on unprefixed alias.
        gmail_start2 = asyncio.run(gmail_svc.start_oauth(uid))
        gmail_state2 = parse_qs(urlparse(gmail_start2["authorization_url"]).query)["state"][0]
        r_cross = client.get(
            "/calendar/oauth/callback",
            params={"code": "CODE-X", "state": gmail_state2},
            follow_redirects=False,
        )
        assert r_cross.status_code == 303
        assert "status=error" in r_cross.headers["location"]

    assert recorded_exchanges == [
        ("calendar", cal_redirect),
        ("gmail", gmail_redirect),
    ]
    joined_logs = "\n".join(rec.getMessage() for rec in caplog.records)
    for sensitive in (
        "SUPER-SECRET-VALUE",
        "ACCESS-SECRET",
        "REFRESH-SECRET",
        "CODE-CAL-1",
        "CODE-GMAIL-1",
        cal_state,
        gmail_state,
    ):
        assert sensitive not in joined_logs
        assert sensitive not in r1.headers["location"]
        assert sensitive not in r2.headers["location"]

    asyncio.run(engine.dispose())


def test_malformed_google_client_id_fails_closed_without_exposing_value():
    import base64
    import pytest

    from app.core.config import ConfigurationError, Settings
    from app.core.errors import DependencyUnavailableError
    from app.core.token_crypto import EnvelopeEncryptor
    from app.domains.calendar.service import CalendarService
    from app.domains.gmail.service import GmailService

    kek = base64.b64encode(bytes(range(32))).decode("ascii")
    enc = EnvelopeEncryptor(kek, version="v1")

    for bad_id in (
        "<12345.apps.googleusercontent.com>",
        "12345.apps.googleusercontent.com ",
        " 12345.apps.googleusercontent.com",
        '"12345.apps.googleusercontent.com"',
        "'12345.apps.googleusercontent.com'",
        "12345\r",
    ):
        s = Settings(
            environment="test",
            token_kek=kek,
            google_client_id=bad_id,
            google_client_secret="secret-not-logged",
            google_calendar_redirect_uri="https://hamsafar.aigrant.ir/calendar/oauth/callback",
            google_gmail_redirect_uri="https://hamsafar.aigrant.ir/gmail/oauth/callback",
        )
        assert s.google_client_id_malformed is True
        assert s.calendar_configured is False
        assert s.gmail_configured is False

        with pytest.raises(ConfigurationError) as cfg_exc:
            s.validate_for_startup()
        assert bad_id.strip() not in str(cfg_exc.value)
        assert "secret-not-logged" not in str(cfg_exc.value)

        cal = CalendarService(None, s, enc, lambda: None)
        gmail = GmailService(None, s, enc, lambda: None)
        with pytest.raises(DependencyUnavailableError) as cal_exc:
            cal._require_configured()
        assert bad_id.strip() not in str(cal_exc.value)
        with pytest.raises(DependencyUnavailableError) as gmail_exc:
            gmail._require_configured()
        assert bad_id.strip() not in str(gmail_exc.value)
