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
