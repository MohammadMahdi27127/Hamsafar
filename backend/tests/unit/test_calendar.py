"""Phase 6 Google Calendar tests.

Deterministic fake Google client (no network, no real account):
OAuth state/CSRF, envelope encryption, read-only vs write scopes,
calendar selection, outbound push + retry dedupe, inbound pagination +
cursor-after-commit, ETag conflicts, external deletion, ownership,
expiry/reauthorization, disconnect/revoke. SQLite test DB only.
"""
import base64
import json
import uuid
from datetime import datetime, timedelta, timezone
from urllib.parse import parse_qs, urlparse

import pytest
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.core.config import Settings
from app.core.errors import (
    ConflictAppError,
    DependencyUnavailableError,
    NotFoundAppError,
    ValidationAppError,
)
from app.core.token_crypto import EnvelopeEncryptor, TokenCryptoError
from app.db.base import Base
from app.db.models import agent as _agent_models  # noqa: F401
from app.db.models import calendar as _calendar_models  # noqa: F401
from app.db.models import planner as _planner_models  # noqa: F401  (metadata completeness)
from app.db.models.agent import User
from app.db.models.calendar import CalendarConnection, CalendarSyncState
from app.db.models.planner import Task
from app.domains.calendar.service import CalendarService
from app.domains.planner.service import PlannerService
from app.providers.google.client import (
    SCOPE_OPENID,
    SCOPE_READONLY,
    SCOPE_WRITE,
    EventPage,
    GoogleApiError,
    TokenResult,
)

USER = str(uuid.uuid4())
OTHER = str(uuid.uuid4())
KEK = base64.b64encode(bytes(range(32))).decode()


class FakeGoogle:
    """In-memory Google Calendar API stand-in honoring the protocol:
    etags, sync tokens, page tokens, extended-property search."""

    def __init__(self):
        self.calendars = [
            {"id": "cal-1", "summary": "Main", "primary": True},
            {"id": "cal-2", "summary": "Work", "primary": False},
        ]
        self.events: dict[str, dict] = {}
        self._clock = 0
        self._etag_seq = 0
        self.page_size = 2
        self.grant_write = False
        self.refresh_invalid = False
        self.fail_on_list_call: int | None = None
        self.list_calls = 0
        self.created = self.updated = self.deleted = 0
        self.revoked: list[str] = []
        self.last_verifier: str | None = None
        self.last_redirect_uri: str | None = None

    def _next_etag(self) -> str:
        self._etag_seq += 1
        return f'"e{self._etag_seq}"'

    def seed(self, calendar_id: str, body: dict) -> dict:
        self._clock += 1
        event = {**body, "id": f"evt-{self._clock}", "calendar_id": calendar_id,
                 "etag": self._next_etag(), "status": body.get("status", "confirmed"),
                 "_seq": self._clock}
        self.events[event["id"]] = event
        return event

    async def exchange_code(self, *, code, code_verifier, redirect_uri):
        self.last_verifier = code_verifier
        self.last_redirect_uri = redirect_uri
        scope = SCOPE_WRITE if self.grant_write else SCOPE_READONLY
        return TokenResult("access-1", "refresh-1", 3600, [SCOPE_OPENID, scope])

    async def refresh_access_token(self, *, refresh_token):
        if self.refresh_invalid:
            raise GoogleApiError("invalid_grant", "revoked")
        return TokenResult("access-2", None, 3600, [])

    async def revoke_token(self, *, token):
        self.revoked.append(token)

    async def get_userinfo(self, *, access_token):
        return {"sub": "acct-1", "email": "user@example.com"}

    async def list_calendars(self, *, access_token):
        return list(self.calendars)

    async def list_events(self, *, access_token, calendar_id, sync_token=None,
                          page_token=None, time_min=None, private_extended_property=None):
        self.list_calls += 1
        if self.fail_on_list_call is not None and self.list_calls == self.fail_on_list_call:
            raise GoogleApiError("unavailable", "boom", retryable=True)
        items = [e for e in self.events.values() if e["calendar_id"] == calendar_id]
        if private_extended_property:
            key, _, value = private_extended_property.partition("=")
            items = [e for e in items
                     if ((e.get("extendedProperties") or {}).get("private") or {}).get(key) == value]
        if sync_token:
            since = int(str(sync_token).split("-")[-1])
            items = [e for e in items if e["_seq"] > since]
        items.sort(key=lambda e: e["_seq"])
        offset = int(page_token) if page_token else 0
        page = items[offset:offset + self.page_size]
        next_offset = offset + self.page_size
        has_more = next_offset < len(items)
        return EventPage(
            items=[{k: v for k, v in e.items() if not k.startswith("_")} for e in page],
            next_page_token=str(next_offset) if has_more else None,
            next_sync_token=None if has_more else f"sync-{self._clock}")

    async def create_event(self, *, access_token, calendar_id, body):
        self.created += 1
        event = self.seed(calendar_id, body)
        return {k: v for k, v in event.items() if not k.startswith("_")}

    async def update_event(self, *, access_token, calendar_id, event_id, etag, body):
        event = self.events[event_id]
        if etag and event["etag"] != etag:
            raise GoogleApiError("etag_conflict", "stale etag")
        self.updated += 1
        self._clock += 1
        event.update(body)
        event["etag"] = self._next_etag()
        event["_seq"] = self._clock
        return {k: v for k, v in event.items() if not k.startswith("_")}

    async def delete_event(self, *, access_token, calendar_id, event_id, etag):
        event = self.events[event_id]
        if etag and event["etag"] != etag:
            raise GoogleApiError("etag_conflict", "stale etag")
        self.deleted += 1
        self._clock += 1
        event["status"] = "cancelled"
        event["etag"] = self._next_etag()
        event["_seq"] = self._clock


def _settings(**overrides) -> Settings:
    kwargs = dict(environment="test", database_url=None,
                  google_client_id="client-id", google_client_secret="client-secret",
                  google_redirect_uri="https://api.example.test/calendar/callback",
                  token_kek=KEK, token_kek_version="v1")
    kwargs.update(overrides)
    return Settings(**kwargs)


def _calendar(factory, fake: FakeGoogle, settings: Settings | None = None) -> CalendarService:
    settings = settings or _settings()
    encryptor = EnvelopeEncryptor(settings.token_kek, version=settings.token_kek_version)
    return CalendarService(factory, settings, encryptor, lambda: fake)


async def _setup(tmp_path):
    url = f"sqlite+aiosqlite:///{tmp_path}/cal.db"
    engine = create_async_engine(url, poolclass=NullPool, connect_args={"timeout": 30})
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    async with factory() as session:
        session.add(User(id=uuid.UUID(USER), timezone="UTC", status="active"))
        session.add(User(id=uuid.UUID(OTHER), timezone="UTC", status="active"))
        await session.commit()
    return engine, factory


def _run(coro_fn, tmp_path):
    import asyncio

    async def scenario():
        engine, factory = await _setup(tmp_path)
        try:
            await coro_fn(factory)
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def _state_from(url: str) -> str:
    return parse_qs(urlparse(url).query)["state"][0]


async def _connect(factory, fake, user=USER):
    svc = _calendar(factory, fake)
    start = await svc.start_oauth(user)
    conn = await svc.complete_oauth(user, code="code-1", state=_state_from(start["authorization_url"]))
    return svc, conn


async def _enable_write(factory, fake, svc: CalendarService, conn: dict, user=USER) -> dict:
    fake.grant_write = True
    start = await svc.enable_write(user, conn["id"])
    return await svc.complete_oauth(user, code="code-2", state=_state_from(start["authorization_url"]))


def _task_payload(title="Write report"):
    return {"title": title, "timezone": "UTC",
            "start_at": "2026-12-25T09:00:00Z", "due_at": "2026-12-25T12:00:00Z"}


def _event_body(summary="Remote event"):
    return {"summary": summary,
            "start": {"dateTime": "2026-12-26T10:00:00Z"},
            "end": {"dateTime": "2026-12-26T11:00:00Z"}}


# ------------------------------------------------------------------ crypto

def test_envelope_crypto_roundtrip_tamper_and_wrong_key():
    enc = EnvelopeEncryptor(KEK, version="v1")
    dek = enc.new_dek()
    wrapped = enc.wrap_dek(dek)
    assert enc.unwrap_dek(wrapped) == dek
    blob = enc.encrypt_with_dek(dek, "secret-token")
    assert b"secret-token" not in blob
    assert enc.decrypt_with_dek(dek, blob) == "secret-token"
    tampered = blob[:-1] + bytes([blob[-1] ^ 0xFF])
    with pytest.raises(TokenCryptoError):
        enc.decrypt_with_dek(dek, tampered)
    other = EnvelopeEncryptor(base64.b64encode(bytes([7] * 32)).decode())
    with pytest.raises(TokenCryptoError):
        other.unwrap_dek(wrapped)
    with pytest.raises(TokenCryptoError):
        EnvelopeEncryptor(base64.b64encode(b"short").decode())


# ------------------------------------------------------------------ oauth

def test_oauth_scopes_pkce_and_state_csrf(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc = _calendar(factory, fake)
        start = await svc.start_oauth(USER)
        query = parse_qs(urlparse(start["authorization_url"]).query)
        scopes = query["scope"][0]
        assert SCOPE_READONLY in scopes and SCOPE_WRITE not in scopes.replace(SCOPE_READONLY, "")
        assert query["code_challenge_method"] == ["S256"]
        assert query["redirect_uri"] == ["https://api.example.test/calendar/callback"]
        state = query["state"][0]
        # CSRF: another user cannot spend this state.
        with pytest.raises(ValidationAppError):
            await svc.complete_oauth(OTHER, code="c", state=state)
        # Tampered state fails closed.
        tampered = state[:-3] + ("AAA" if not state.endswith("AAA") else "BBB")
        with pytest.raises(ValidationAppError):
            await svc.complete_oauth(USER, code="c", state=tampered)
        # Expired state fails closed.
        expired_payload = {"uid": USER, "write": False, "conn": None,
                           "verifier": "v" * 43,
                           "exp": int((datetime.now(timezone.utc) - timedelta(minutes=1)).timestamp()),
                           "nonce": "n"}
        expired = base64.urlsafe_b64encode(
            svc._crypto.encrypt_kek(json.dumps(expired_payload).encode())).decode().rstrip("=")
        with pytest.raises(ValidationAppError):
            await svc.complete_oauth(USER, code="c", state=expired)
        # Write scope cannot be requested without an existing connection.
        with pytest.raises(ValidationAppError):
            await svc.start_oauth(USER, write=True)
        # Happy path: PKCE verifier reaches the provider exchange.
        conn = await svc.complete_oauth(USER, code="code-1", state=state)
        assert len(fake.last_verifier) >= 43
        assert fake.last_redirect_uri == "https://api.example.test/calendar/callback"
        assert conn["status"] == "connected" and conn["write_enabled"] is False
        assert SCOPE_READONLY in conn["granted_scopes"]
        # OAuth state is single-use: replaying the same callback is rejected.
        with pytest.raises(ValidationAppError):
            await svc.complete_oauth(USER, code="code-1", state=state)

    _run(scenario, tmp_path)


def test_write_enabled_clears_when_reauthorization_denies_scope(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        conn = await _enable_write(factory, fake, svc, conn)
        assert conn["write_enabled"] is True
        fake.grant_write = False
        start = await svc.start_oauth(USER)
        downgraded = await svc.complete_oauth(
            USER, code="code-3", state=_state_from(start["authorization_url"]))
        assert downgraded["write_enabled"] is False
        assert SCOPE_WRITE not in downgraded["granted_scopes"]
        planner = PlannerService(factory)
        await planner.create_task(USER, _task_payload())
        result = await svc.sync_connection(USER, conn["id"])
        assert result["write_blocked"] is True and fake.created == 0

    _run(scenario, tmp_path)


def test_unconfigured_google_fails_closed(tmp_path):
    async def scenario(factory):
        svc = CalendarService(factory, _settings(google_client_id=None), None, FakeGoogle)
        with pytest.raises(DependencyUnavailableError):
            await svc.start_oauth(USER)

    _run(scenario, tmp_path)


def test_tokens_encrypted_at_rest_and_calendar_selection(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        async with factory() as session:
            row = await session.get(CalendarConnection, uuid.UUID(conn["id"]))
            assert row.access_token_ciphertext and b"access-1" not in row.access_token_ciphertext
            assert row.refresh_token_ciphertext and b"refresh-1" not in row.refresh_token_ciphertext
            assert row.token_dek_ciphertext and row.token_key_version == "v1"
        calendars = await svc.list_calendars(USER, conn["id"])
        assert calendars["items"][0]["primary"] is True
        selected = await svc.select_calendar(USER, conn["id"], "cal-2")
        assert selected["calendar_id"] == "cal-2"
        with pytest.raises(ValidationAppError):
            await svc.select_calendar(USER, conn["id"], "nope")

    _run(scenario, tmp_path)


# ------------------------------------------------------------------ outbound

def test_write_gate_blocks_until_explicit_opt_in(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        planner = PlannerService(factory)
        await planner.create_task(USER, _task_payload())
        result = await svc.sync_connection(USER, conn["id"])
        assert result["write_blocked"] is True and fake.created == 0
        conn2 = await _enable_write(factory, fake, svc, conn)
        assert conn2["write_enabled"] is True and SCOPE_WRITE in conn2["granted_scopes"]
        result = await svc.sync_connection(USER, conn["id"])
        assert result["write_blocked"] is False and result["pushed"] == 1 and fake.created == 1
        # Unchanged task: no duplicate provider call.
        result = await svc.sync_connection(USER, conn["id"])
        assert result["skipped_unchanged"] == 1 and fake.created == 1
        records = await svc.list_records(USER, conn["id"])
        assert records["items"][0]["status"] == "synced"
        assert records["items"][0]["remote_event_id"]

    _run(scenario, tmp_path)


def test_all_day_event_has_exclusive_nonempty_end_date(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        conn = await _enable_write(factory, fake, svc, conn)
        planner = PlannerService(factory)
        await planner.create_task(USER, {
            "title": "Holiday", "timezone": "UTC", "all_day": True,
            "start_at": "2026-12-25T00:00:00Z"})
        result = await svc.sync_connection(USER, conn["id"])
        assert result["pushed"] == 1
        event = next(iter(fake.events.values()))
        assert event["start"]["date"] == "2026-12-25"
        assert event["end"]["date"] == "2026-12-26"

    _run(scenario, tmp_path)


def test_concurrent_sync_claim_rejected_and_stale_claim_recovered(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        await svc.sync_connection(USER, conn["id"])
        async with factory() as session:
            state = (await session.execute(select(CalendarSyncState))).scalar_one()
            state.status = "running"
            state.updated_at = datetime.now(timezone.utc)
            await session.commit()
        with pytest.raises(ConflictAppError) as excinfo:
            await svc.sync_connection(USER, conn["id"])
        assert excinfo.value.code == "SYNC_IN_PROGRESS"
        async with factory() as session:
            state = (await session.execute(select(CalendarSyncState))).scalar_one()
            state.updated_at = datetime.now(timezone.utc) - timedelta(hours=1)
            await session.commit()
        result = await svc.sync_connection(USER, conn["id"])
        assert result["status"] == "idle"
        async with factory() as session:
            state = (await session.execute(select(CalendarSyncState))).scalar_one()
            assert state.status == "idle"

    _run(scenario, tmp_path)


def test_outbound_retry_adopts_existing_event_no_duplicate(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        conn = await _enable_write(factory, fake, svc, conn)
        planner = PlannerService(factory)
        task = await planner.create_task(USER, _task_payload())
        # Simulate a prior create whose response was lost after the
        # provider committed: the event already exists remotely with
        # exactly the body we pushed.
        seeded = fake.seed("cal-1", {
            "summary": "Write report",
            "start": {"dateTime": "2026-12-25T09:00:00+00:00"},
            "end": {"dateTime": "2026-12-25T12:00:00+00:00"},
            "extendedProperties": {"private": {"hamsafar_task_id": task["id"]}}})
        result = await svc.sync_connection(USER, conn["id"])
        assert fake.created == 0  # adopted on inbound, not duplicated
        assert result["pushed"] == 0 and result["skipped_unchanged"] == 1
        records = await svc.list_records(USER, conn["id"])
        assert records["items"][0]["remote_event_id"] == seeded["id"]
        assert records["items"][0]["status"] == "synced"

    _run(scenario, tmp_path)


def test_unapproved_proposal_is_never_pushed(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        conn = await _enable_write(factory, fake, svc, conn)
        planner = PlannerService(factory)
        await planner.create_proposal(USER, summary="plan", items=[
            {"item_type": "task", "payload": _task_payload("Draft only")}])
        result = await svc.sync_connection(USER, conn["id"])
        assert fake.created == 0 and result["pushed"] == 0
        async with factory() as session:
            count = len((await session.execute(select(Task))).scalars().all())
        assert count == 0

    _run(scenario, tmp_path)


# ------------------------------------------------------------------ inbound

def test_inbound_pagination_cursor_and_incremental(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        for i in range(3):
            fake.seed("cal-1", _event_body(f"Remote {i}"))
        result = await svc.sync_connection(USER, conn["id"])
        assert result["inbound_created"] == 3 and result["inbound_pages"] == 2
        async with factory() as session:
            tasks = (await session.execute(select(Task))).scalars().all()
            assert len(tasks) == 3 and all(t.source_type == "calendar" for t in tasks)
            state = (await session.execute(select(CalendarSyncState))).scalar_one()
            assert state.sync_token_ciphertext and b"sync-" not in state.sync_token_ciphertext
        # Incremental: nothing new.
        result = await svc.sync_connection(USER, conn["id"])
        assert result["inbound_created"] == 0 and result["inbound_updated"] == 0
        # One remote change flows through the sync token.
        target = next(iter(fake.events.values()))
        await fake.update_event(access_token="a", calendar_id="cal-1",
                                event_id=target["id"], etag=target["etag"],
                                body={"summary": "Renamed remotely"})
        result = await svc.sync_connection(USER, conn["id"])
        assert result["inbound_updated"] == 1
        async with factory() as session:
            renamed = (await session.execute(
                select(Task).where(Task.title == "Renamed remotely"))).scalar_one()

    _run(scenario, tmp_path)


def test_cursor_not_saved_when_pagination_fails(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        for i in range(3):
            fake.seed("cal-1", _event_body(f"Remote {i}"))
        fake.fail_on_list_call = 2  # second page blows up (after primary selection sync? list_calendars does not count)
        result = await svc.sync_connection(USER, conn["id"])
        assert result["status"] == "error" and result["error_code"] == "unavailable"
        async with factory() as session:
            tasks = (await session.execute(select(Task))).scalars().all()
            assert tasks == []  # batch not partially applied
            state = (await session.execute(select(CalendarSyncState))).scalar_one()
            assert state.sync_token_ciphertext is None  # cursor NOT advanced
            assert state.status == "error"
        fake.fail_on_list_call = None
        fake.list_calls = 0
        result = await svc.sync_connection(USER, conn["id"])
        assert result["inbound_created"] == 3

    _run(scenario, tmp_path)


# ------------------------------------------------------------------ conflicts & deletion

def test_etag_conflict_recorded_not_overwritten_then_keep_local(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        conn = await _enable_write(factory, fake, svc, conn)
        planner = PlannerService(factory)
        task = await planner.create_task(USER, _task_payload("Local title"))
        await svc.sync_connection(USER, conn["id"])
        record = (await svc.list_records(USER, conn["id"]))["items"][0]
        remote = fake.events[record["remote_event_id"]]
        # Local edit and remote edit race.
        async with factory() as session:
            row = await session.get(Task, uuid.UUID(task["id"]))
            row.title = "Local edit"
            row.version += 1
            await session.commit()
        await fake.update_event(access_token="a", calendar_id="cal-1",
                                event_id=remote["id"], etag=remote["etag"],
                                body={"summary": "Remote edit"})
        result = await svc.sync_connection(USER, conn["id"])
        assert result["conflicts"] == 1
        async with factory() as session:
            row = await session.get(Task, uuid.UUID(task["id"]))
            assert row.title == "Local edit"  # never silently overwritten
        record = (await svc.list_records(USER, conn["id"]))["items"][0]
        assert record["status"] == "conflict" and record["error_code"] == "etag_conflict"
        resolved = await svc.resolve_record(USER, conn["id"], record["id"], "keep_local")
        assert resolved["status"] == "synced"
        assert fake.events[record["remote_event_id"]]["summary"] == "Local edit"

    _run(scenario, tmp_path)


def test_external_deletion_is_explicit_and_task_preserved(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        conn = await _enable_write(factory, fake, svc, conn)
        planner = PlannerService(factory)
        task = await planner.create_task(USER, _task_payload())
        await svc.sync_connection(USER, conn["id"])
        record = (await svc.list_records(USER, conn["id"]))["items"][0]
        await fake.delete_event(access_token="a", calendar_id="cal-1",
                                event_id=record["remote_event_id"], etag=record["provider_version"])
        result = await svc.sync_connection(USER, conn["id"])
        assert result["external_deletions"] == 1
        async with factory() as session:
            row = await session.get(Task, uuid.UUID(task["id"]))
            assert row is not None and row.deleted_at is None  # preserved for user decision
        record = (await svc.list_records(USER, conn["id"]))["items"][0]
        assert record["status"] == "deleted" and record["error_code"] == "external_deleted"
        resolved = await svc.resolve_record(USER, conn["id"], record["id"], "delete_local")
        assert resolved["status"] == "deleted"
        async with factory() as session:
            row = await session.get(Task, uuid.UUID(task["id"]))
            assert row.deleted_at is not None

    _run(scenario, tmp_path)


# ------------------------------------------------------------------ lifecycle & ownership

def test_disconnect_revokes_and_wipes_tokens(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        out = await svc.disconnect(USER, conn["id"])
        assert out["status"] == "revoked" and fake.revoked == ["refresh-1"]
        async with factory() as session:
            row = await session.get(CalendarConnection, uuid.UUID(conn["id"]))
            assert row.access_token_ciphertext is None
            assert row.refresh_token_ciphertext is None
            assert row.token_dek_ciphertext is None and row.revoked_at is not None
        with pytest.raises(ConflictAppError):
            await svc.sync_connection(USER, conn["id"])

    _run(scenario, tmp_path)


def test_expired_grant_requires_reauthorization(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        async with factory() as session:
            row = await session.get(CalendarConnection, uuid.UUID(conn["id"]))
            row.token_expires_at = datetime.now(timezone.utc) - timedelta(minutes=5)
            await session.commit()
        fake.refresh_invalid = True
        result = await svc.sync_connection(USER, conn["id"])
        assert result["status"] == "error" and result["error_code"] == "reauthorization_required"
        async with factory() as session:
            row = await session.get(CalendarConnection, uuid.UUID(conn["id"]))
            assert row.status == "expired"

    _run(scenario, tmp_path)


def test_ownership_isolation(tmp_path):
    async def scenario(factory):
        fake = FakeGoogle()
        svc, conn = await _connect(factory, fake)
        assert (await svc.list_connections(OTHER))["items"] == []
        with pytest.raises(NotFoundAppError):
            await svc.sync_connection(OTHER, conn["id"])
        with pytest.raises(NotFoundAppError):
            await svc.disconnect(OTHER, conn["id"])
        with pytest.raises(NotFoundAppError):
            await svc.select_calendar(OTHER, conn["id"], "cal-1")
        with pytest.raises(NotFoundAppError):
            await svc.list_records(OTHER, conn["id"])

    _run(scenario, tmp_path)
