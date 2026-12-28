"""Unit tests for the Google Calendar AI tool executors and CalendarService methods.

Uses fakes/mocks — no real Google API calls, no network, no real database.
All tests are deterministic and isolated.
"""
from __future__ import annotations

import types
import uuid
from datetime import datetime, timedelta, timezone
from unittest.mock import AsyncMock, MagicMock, patch

import pytest

from app.agent.calendar_tools import (
    TOOL_VERSION,
    make_calendar_executors,
    register_calendar_tools,
)
from app.agent.tool_registry import ToolRegistry
from app.core.errors import ConflictAppError, NotFoundAppError, ValidationAppError
from app.providers.google.client import EventPage, GoogleApiError


# ---------------------------------------------------------------------------
# Fake CalendarService
# ---------------------------------------------------------------------------

class FakeCalendarService:
    """Minimal in-memory CalendarService stand-in for unit tests."""

    def __init__(self, *, write_enabled: bool = True, connections: list[dict] | None = None):
        self._write_enabled = write_enabled
        self._connections = connections or [
            {
                "id": "conn-1",
                "provider": "google",
                "status": "connected",
                "granted_scopes": ["https://www.googleapis.com/auth/calendar"],
                "write_enabled": write_enabled,
                "connected_at": "2026-01-01T00:00:00+00:00",
                "calendar_id": "cal-primary",
            }
        ]
        # Records calls for assertion
        self.calls: list[tuple] = []

    async def list_connections(self, user_id) -> dict:
        self.calls.append(("list_connections", user_id))
        return {"items": self._connections}

    async def get_connection_status(self, user_id) -> dict:
        self.calls.append(("get_connection_status", user_id))
        items = self._connections
        connected = next((c for c in items if c.get("status") == "connected"), None)
        if connected:
            return {
                "connected": True,
                "connection": connected,
                "capabilities": {"read": True, "write": bool(connected.get("write_enabled"))},
                "granted_scopes": connected.get("granted_scopes", []),
                "last_synced": None,
            }
        return {"connected": False, "connection": None,
                "capabilities": {"read": False, "write": False},
                "granted_scopes": [], "last_synced": None}

    async def get_events(self, user_id, connection_id, *, time_min, time_max, timezone,
                          calendar_id=None, page_token=None, max_results=50,
                          search_query=None) -> dict:
        self.calls.append(("get_events", user_id, connection_id,
                           time_min, time_max, timezone))
        return {
            "events": [
                {"event_id": "evt-1", "summary": "Test Meeting",
                 "start": time_min, "end": time_max,
                 "etag": '"etag-1"', "all_day": False}
            ],
            "total": 1,
            "has_more": False,
            "next_page_token": None,
        }

    async def get_events_for_range(self, user_id, connection_id, *, range_name, timezone) -> dict:
        self.calls.append(("get_events_for_range", user_id, connection_id, range_name, timezone))
        now = datetime.now(tz=__import__('datetime').timezone.utc)
        return {
            "events": [],
            "total": 0,
            "has_more": False,
            "next_page_token": None,
            "range_name": range_name,
        }

    async def search_events(self, user_id, connection_id, *, query, timezone,
                             time_min=None, time_max=None, max_results=25) -> dict:
        self.calls.append(("search_events", user_id, connection_id, query))
        return {"events": [], "total": 0, "has_more": False, "next_page_token": None}

    async def get_free_busy(self, user_id, connection_id, *, time_min, time_max, timezone,
                             calendar_ids=None) -> dict:
        self.calls.append(("get_free_busy", user_id, connection_id, time_min, time_max))
        return {
            "time_min": time_min,
            "time_max": time_max,
            "timezone": timezone,
            "calendars_checked": calendar_ids or ["cal-primary"],
            "busy": [{"start": "2026-01-01T10:00:00+00:00",
                       "end": "2026-01-01T11:00:00+00:00",
                       "calendar_id": "cal-primary"}],
            "free_windows": [{"start": time_min,
                               "end": "2026-01-01T10:00:00+00:00"},
                              {"start": "2026-01-01T11:00:00+00:00",
                               "end": time_max}],
            "per_calendar": {
                "cal-primary": [{"start": "2026-01-01T10:00:00+00:00",
                                  "end": "2026-01-01T11:00:00+00:00"}]
            },
        }

    async def create_event(self, user_id, connection_id, *, summary, start, end, timezone,
                            description=None, location=None, all_day=False,
                            calendar_id=None) -> dict:
        self.calls.append(("create_event", user_id, connection_id, summary))
        return {
            "provider_event_id": "new-evt-1",
            "etag": '"new-etag"',
            "summary": summary,
            "start": start,
            "end": end,
            "calendar_id": calendar_id or "cal-primary",
            "html_link": "https://calendar.google.com/event?id=new-evt-1",
        }

    async def patch_event(self, user_id, connection_id, *, event_id, patch_fields,
                           calendar_id=None, etag=None) -> dict:
        self.calls.append(("patch_event", user_id, connection_id, event_id,
                           list(patch_fields.keys())))
        return {
            "provider_event_id": event_id,
            "etag": '"updated-etag"',
            "summary": patch_fields.get("summary", "Original Summary"),
            "start": patch_fields.get("start"),
            "end": patch_fields.get("end"),
            "calendar_id": calendar_id or "cal-primary",
        }

    async def delete_event(self, user_id, connection_id, *, event_id, calendar_id=None,
                            etag=None) -> dict:
        self.calls.append(("delete_event", user_id, connection_id, event_id))
        return {"status": "deleted", "event_id": event_id,
                "calendar_id": calendar_id or "cal-primary"}

    async def move_event(self, user_id, connection_id, *, event_id, new_start, new_end,
                          timezone, calendar_id=None, etag=None) -> dict:
        self.calls.append(("move_event", user_id, connection_id, event_id))
        return {
            "provider_event_id": event_id,
            "etag": '"moved-etag"',
            "start": new_start,
            "end": new_end,
            "calendar_id": calendar_id or "cal-primary",
        }

    async def sync_approved_plan(self, user_id, connection_id, proposal_id) -> dict:
        self.calls.append(("sync_approved_plan", user_id, connection_id, proposal_id))
        return {"total": 2, "pushed": 2, "skipped": 0, "errors": 0}


class FakePlannerService:
    async def availability(self, user_id, time_min, time_max) -> dict:
        return {"busy": [], "free": []}


# ---------------------------------------------------------------------------
# Fake GoogleCalendarClient for CalendarService tests
# ---------------------------------------------------------------------------

class FakeGoogleClient:
    """Minimal Google Calendar HTTP client stand-in."""

    def __init__(self):
        self.events: dict[str, dict] = {}  # event_id -> event dict
        self._seq = 0
        self.calls: list[tuple] = []
        self._get_events_response = None  # override for specific tests
        self._free_busy_response = None
        self._patch_raises: type[GoogleApiError] | None = None
        self._delete_raises: type[GoogleApiError] | None = None

    def _next_id(self) -> str:
        self._seq += 1
        return f"evt-{self._seq}"

    def _next_etag(self) -> str:
        return f'"etag-{self._seq}"'

    async def get_events(self, *, access_token, calendar_id, time_min, time_max,
                          page_token=None, max_results=50, search_query=None) -> EventPage:
        self.calls.append(("get_events", calendar_id, time_min, time_max, max_results))
        if self._get_events_response is not None:
            return self._get_events_response
        return EventPage(items=list(self.events.values()))

    async def get_free_busy(self, *, access_token, time_min, time_max,
                             calendar_ids) -> dict:
        self.calls.append(("get_free_busy", calendar_ids, time_min, time_max))
        if self._free_busy_response is not None:
            return self._free_busy_response
        return {
            cal_id: {"busy": [{"start": time_min, "end": time_max}]}
            for cal_id in calendar_ids
        }

    async def create_event(self, *, access_token, calendar_id, body) -> dict:
        self.calls.append(("create_event", calendar_id))
        event_id = self._next_id()
        event = {**body, "id": event_id, "etag": self._next_etag(), "status": "confirmed"}
        self.events[event_id] = event
        return event

    async def patch_event(self, *, access_token, calendar_id, event_id, etag, body) -> dict:
        self.calls.append(("patch_event", calendar_id, event_id, list(body.keys())))
        if self._patch_raises is not None:
            raise self._patch_raises
        event = dict(self.events.get(event_id, {"id": event_id}))
        event.update(body)
        event["etag"] = self._next_etag()
        self.events[event_id] = event
        return event

    async def delete_event(self, *, access_token, calendar_id, event_id, etag) -> None:
        self.calls.append(("delete_event", calendar_id, event_id))
        if self._delete_raises is not None:
            raise self._delete_raises
        self.events.pop(event_id, None)

    # Stubs for other protocol methods not needed in these tests
    async def exchange_code(self, **kw): ...
    async def refresh_access_token(self, **kw): ...
    async def revoke_token(self, **kw): ...
    async def get_userinfo(self, **kw): return {}
    async def list_calendars(self, **kw):
        return [{"id": "cal-primary", "primary": True, "summary": "Main"}]
    async def list_events(self, **kw):
        return EventPage(items=[])
    async def update_event(self, **kw): return {}


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

def _make_executors(write_enabled: bool = True):
    svc = FakeCalendarService(write_enabled=write_enabled)
    planner = FakePlannerService()
    executors = make_calendar_executors(svc, planner)
    return svc, executors


def _ctx(user_id: str = "user-abc") -> dict:
    return {"user_id": user_id}


# ---------------------------------------------------------------------------
# Test 1: user_id always from context, never from arguments
# ---------------------------------------------------------------------------

@pytest.mark.asyncio
async def test_get_events_scoped_to_user():
    """Executor derives user_id from context, never from arguments."""
    svc, executors = _make_executors()
    executor = executors[("calendar.get_events", TOOL_VERSION)]
    context = _ctx("real-user-id")
    arguments = {
        "connection_id": "conn-1",
        # An attacker could try to pass user_id here — executor must ignore it
        "time_min": "2026-01-01T00:00:00+00:00",
        "time_max": "2026-01-02T00:00:00+00:00",
        "timezone": "UTC",
    }
    result = await executor(arguments, context)

    assert result["status"] == "ok"
    # The service was called with the context user_id, not anything from arguments
    get_events_calls = [c for c in svc.calls if c[0] == "get_events"]
    assert len(get_events_calls) == 1
    # user_id at index 1 must be "real-user-id" (from context)
    assert get_events_calls[0][1] == "real-user-id"


# ---------------------------------------------------------------------------
# Test 2: update_event patch semantics — only changed fields are sent
# ---------------------------------------------------------------------------

@pytest.mark.asyncio
async def test_update_event_patch_semantics():
    """Changing only 'summary' must NOT send start, end, timezone, description, location."""
    svc, executors = _make_executors(write_enabled=True)
    executor = executors[("calendar.update_event", TOOL_VERSION)]
    arguments = {
        "connection_id": "conn-1",
        "event_id": "evt-existing",
        "summary": "Updated Title Only",
        # Intentionally absent: description, location, start, end, timezone
    }
    result = await executor(arguments, _ctx())

    assert result["status"] == "ok"
    # Find patch_event call
    patch_calls = [c for c in svc.calls if c[0] == "patch_event"]
    assert len(patch_calls) == 1
    # patch_fields (index 4 is the list of keys that were sent)
    sent_keys = patch_calls[0][4]
    assert "summary" in sent_keys
    assert "start" not in sent_keys
    assert "end" not in sent_keys
    assert "timezone" not in sent_keys
    assert "description" not in sent_keys
    assert "location" not in sent_keys


# ---------------------------------------------------------------------------
# Test 3: delete_event requires write_enabled
# ---------------------------------------------------------------------------

@pytest.mark.asyncio
async def test_delete_event_requires_write_enabled():
    """When write_enabled=False, delete returns WRITE_NOT_ENABLED error, not success."""
    svc, executors = _make_executors(write_enabled=False)
    executor = executors[("calendar.delete_event", TOOL_VERSION)]
    arguments = {"connection_id": "conn-1", "event_id": "evt-to-delete"}
    result = await executor(arguments, _ctx())

    assert result["status"] == "error"
    assert result["error_code"] == "WRITE_NOT_ENABLED"
    # Service delete_event must NOT have been called
    delete_calls = [c for c in svc.calls if c[0] == "delete_event"]
    assert len(delete_calls) == 0


# ---------------------------------------------------------------------------
# Test 4: create_event requires write_enabled
# ---------------------------------------------------------------------------

@pytest.mark.asyncio
async def test_create_event_requires_write_enabled():
    """When write_enabled=False, create returns WRITE_NOT_ENABLED error."""
    svc, executors = _make_executors(write_enabled=False)
    executor = executors[("calendar.create_event", TOOL_VERSION)]
    arguments = {
        "connection_id": "conn-1",
        "summary": "New Meeting",
        "start": "2026-01-15T10:00:00+00:00",
        "end": "2026-01-15T11:00:00+00:00",
        "timezone": "UTC",
    }
    result = await executor(arguments, _ctx())

    assert result["status"] == "error"
    assert result["error_code"] == "WRITE_NOT_ENABLED"
    create_calls = [c for c in svc.calls if c[0] == "create_event"]
    assert len(create_calls) == 0


# ---------------------------------------------------------------------------
# Test 5: get_events_for_range "today" resolves to correct UTC boundaries
# ---------------------------------------------------------------------------

@pytest.mark.asyncio
async def test_get_events_for_range_today():
    """'today' resolves to correct UTC boundaries for a given timezone.

    Uses a CalendarService with a real get_events_for_range implementation
    backed by a fake Google client so we can inspect what time range was
    requested.
    """
    from zoneinfo import ZoneInfo
    from app.domains.calendar.service import CalendarService
    from app.core.config import Settings
    from app.core.token_crypto import EnvelopeEncryptor
    import base64

    # Build a minimal CalendarService with a fake client
    fake_client = FakeGoogleClient()
    kek = base64.b64encode(bytes(range(32))).decode()
    settings = Settings(token_kek=kek)
    encryptor = EnvelopeEncryptor(settings.token_kek, version="v1")

    # We need a session factory that returns a fake connection
    conn_id = str(uuid.uuid4())
    user_id = str(uuid.uuid4())

    # Instead of a full DB setup, patch _resolve_access_token and _selected_calendar
    svc = CalendarService(
        session_factory=None,  # won't be used (patched)
        settings=settings,
        encryptor=encryptor,
        client_factory=lambda: fake_client,
    )

    # Patch the methods that need DB access
    async def mock_resolve_token(*args, **kwargs):
        return "fake-access-token"

    async def mock_selected_calendar(*args, **kwargs):
        return "cal-primary"

    svc._resolve_access_token = mock_resolve_token
    svc._selected_calendar = mock_selected_calendar

    tz_name = "Asia/Tehran"  # UTC+3:30
    result = await svc.get_events_for_range(
        user_id, conn_id, range_name="today", timezone=tz_name
    )

    # Verify get_events was actually called on the fake client
    ge_calls = [c for c in fake_client.calls if c[0] == "get_events"]
    assert len(ge_calls) == 1

    # The time range should span exactly one day in Tehran timezone
    call = ge_calls[0]
    t_min_str, t_max_str = call[2], call[3]
    t_min = datetime.fromisoformat(t_min_str.replace("Z", "+00:00"))
    t_max = datetime.fromisoformat(t_max_str.replace("Z", "+00:00"))

    # Exactly 24 hours
    diff = t_max - t_min
    assert diff == timedelta(hours=24), f"Expected 24h range, got {diff}"

    # Both should be on day boundaries in Tehran
    tz = ZoneInfo(tz_name)
    local_min = t_min.astimezone(tz)
    local_max = t_max.astimezone(tz)
    assert local_min.hour == 0 and local_min.minute == 0
    assert local_max.hour == 0 and local_max.minute == 0


# ---------------------------------------------------------------------------
# Test 6: get_free_busy returns correctly structured output
# ---------------------------------------------------------------------------

@pytest.mark.asyncio
async def test_free_busy_reports_busy_intervals():
    """get_free_busy returns busy intervals and free windows."""
    svc, executors = _make_executors()
    executor = executors[("calendar.get_free_busy", TOOL_VERSION)]
    arguments = {
        "connection_id": "conn-1",
        "time_min": "2026-01-01T00:00:00+00:00",
        "time_max": "2026-01-01T23:59:00+00:00",
        "timezone": "UTC",
        "calendar_ids": ["cal-primary"],
    }
    result = await executor(arguments, _ctx())

    assert result["status"] == "ok"
    assert "busy" in result
    assert "free_windows" in result
    assert "calendars_checked" in result
    # The fake returns one busy interval
    assert len(result["busy"]) == 1
    busy = result["busy"][0]
    assert "start" in busy
    assert "end" in busy


# ---------------------------------------------------------------------------
# Test 7: ETag conflict on update returns ETAG_CONFLICT
# ---------------------------------------------------------------------------

@pytest.mark.asyncio
async def test_etag_conflict_on_update():
    """When Google returns 412, patch_event returns ETAG_CONFLICT error."""
    from app.domains.calendar.service import CalendarService
    from app.core.config import Settings
    from app.core.token_crypto import EnvelopeEncryptor
    import base64

    fake_client = FakeGoogleClient()
    # Configure the fake client to raise an etag_conflict on patch
    fake_client._patch_raises = GoogleApiError("etag_conflict", "ETag mismatch")

    kek = base64.b64encode(bytes(range(32))).decode()
    settings = Settings(token_kek=kek)
    encryptor = EnvelopeEncryptor(settings.token_kek, version="v1")

    svc = CalendarService(
        session_factory=None,
        settings=settings,
        encryptor=encryptor,
        client_factory=lambda: fake_client,
    )

    async def mock_resolve_token(*args, **kwargs):
        return "fake-access-token"

    async def mock_selected_calendar(*args, **kwargs):
        return "cal-primary"

    svc._resolve_access_token = mock_resolve_token
    svc._selected_calendar = mock_selected_calendar

    conn_id = str(uuid.uuid4())
    user_id_for_test = str(uuid.uuid4())

    # Patch the session factory to return a fake connection with write_enabled=True
    class FakeConn:
        id = uuid.uuid4()
        status = "connected"
        write_enabled = True
        granted_scopes = ["https://www.googleapis.com/auth/calendar"]

    class FakeSession:
        async def __aenter__(self): return self
        async def __aexit__(self, *a): pass
        async def execute(self, *a, **kw):
            return types.SimpleNamespace(
                scalar_one_or_none=lambda: FakeConn()
            )
        async def commit(self): pass

    svc._factory = lambda: FakeSession()

    result = await svc.patch_event(
        user_id_for_test, conn_id,
        event_id="evt-1",
        patch_fields={"summary": "New Title"},
        etag='"old-etag"',
    )

    assert result.get("error_code") == "ETAG_CONFLICT"
    assert "event_id" in result


# ---------------------------------------------------------------------------
# Test 8: sync_approved_plan with pending proposal returns error
# ---------------------------------------------------------------------------

@pytest.mark.asyncio
async def test_sync_approved_plan_skips_pending():
    """sync_approved_plan with a pending proposal returns a ValidationAppError."""
    from app.domains.calendar.service import CalendarService
    from app.core.config import Settings
    from app.core.token_crypto import EnvelopeEncryptor
    import base64

    fake_client = FakeGoogleClient()
    kek = base64.b64encode(bytes(range(32))).decode()
    settings = Settings(token_kek=kek)
    encryptor = EnvelopeEncryptor(settings.token_kek, version="v1")

    svc = CalendarService(
        session_factory=None,
        settings=settings,
        encryptor=encryptor,
        client_factory=lambda: fake_client,
    )

    proposal_id = str(uuid.uuid4())
    user_id = str(uuid.uuid4())
    connection_id = str(uuid.uuid4())

    class FakeConn:
        id = uuid.uuid4()
        status = "connected"
        write_enabled = True
        granted_scopes = ["https://www.googleapis.com/auth/calendar"]

    class FakePendingProposal:
        id = uuid.uuid4()
        status = "pending_approval"

    # The session is called twice: once for get_connection, once for the proposal.
    # We track call count to return the right object.
    _call_count = [0]

    class FakeSession:
        async def __aenter__(self): return self
        async def __aexit__(self, *a): pass
        async def execute(self, *a, **kw):
            _call_count[0] += 1
            if _call_count[0] == 1:
                # First call: get_connection
                return types.SimpleNamespace(
                    scalar_one_or_none=lambda: FakeConn()
                )
            else:
                # Second call: get the proposal
                return types.SimpleNamespace(
                    scalar_one_or_none=lambda: FakePendingProposal()
                )
        async def commit(self): pass

    svc._factory = lambda: FakeSession()

    with pytest.raises(ValidationAppError) as exc_info:
        await svc.sync_approved_plan(user_id, connection_id, proposal_id)

    assert "approved" in str(exc_info.value).lower()


# ---------------------------------------------------------------------------
# Test 9: max_results > 250 is rejected
# ---------------------------------------------------------------------------

@pytest.mark.asyncio
async def test_get_events_max_results_enforced():
    """max_results > 250 raises ValidationAppError."""
    from app.domains.calendar.service import CalendarService
    from app.core.config import Settings
    from app.core.token_crypto import EnvelopeEncryptor
    import base64

    fake_client = FakeGoogleClient()
    kek = base64.b64encode(bytes(range(32))).decode()
    settings = Settings(token_kek=kek)
    encryptor = EnvelopeEncryptor(settings.token_kek, version="v1")

    svc = CalendarService(
        session_factory=None,
        settings=settings,
        encryptor=encryptor,
        client_factory=lambda: fake_client,
    )

    with pytest.raises(ValidationAppError) as exc_info:
        await svc.get_events(
            "user-1", "conn-1",
            time_min="2026-01-01T00:00:00+00:00",
            time_max="2026-01-02T00:00:00+00:00",
            timezone="UTC",
            max_results=251,  # exceeds Google's limit
        )

    assert "250" in str(exc_info.value)


@pytest.mark.asyncio
async def test_calendar_auto_discovery_and_write_scope_check():
    """Omitting connection_id auto-discovers the active connection; write_enabled
    without the granted calendar write scope fails closed."""
    svc, executors = _make_executors(write_enabled=True)
    get_ev = executors[("calendar.get_events", TOOL_VERSION)]
    res = await get_ev(
        {
            "time_min": "2026-01-01T00:00:00+00:00",
            "time_max": "2026-01-02T00:00:00+00:00",
            "timezone": "UTC",
        },
        _ctx("u-auto"),
    )
    assert res["status"] == "ok"
    assert [c for c in svc.calls if c[0] == "get_events"][0][2] == "conn-1"

    # write_enabled=True with readonly scope only MUST be rejected.
    ro_svc = FakeCalendarService(
        write_enabled=True,
        connections=[{
            "id": "conn-ro",
            "provider": "google",
            "status": "connected",
            "granted_scopes": ["https://www.googleapis.com/auth/calendar.readonly"],
            "write_enabled": True,
        }],
    )
    ro_executors = make_calendar_executors(ro_svc, FakePlannerService())
    res_w = await ro_executors[("calendar.create_event", TOOL_VERSION)](
        {
            "summary": "Blocked",
            "start": "2026-01-15T10:00:00+00:00",
            "end": "2026-01-15T11:00:00+00:00",
            "timezone": "UTC",
        },
        _ctx("u-ro"),
    )
    assert res_w["status"] == "error"
    assert res_w["error_code"] == "WRITE_NOT_ENABLED"
    assert not any(c[0] == "create_event" for c in ro_svc.calls)


@pytest.mark.asyncio
async def test_calendar_conflicts_timezone_aware_overlap():
    """Overlapping intervals across different timezone offsets are detected."""
    class _TzCal(FakeCalendarService):
        async def get_events(self, user_id, connection_id, *, time_min, time_max, timezone, **kw):
            return {
                "events": [{
                    "event_id": "e-tz",
                    "summary": "Tehran meeting",
                    # 10:00-11:00 +03:30 == 06:30-07:30 UTC
                    "start": "2026-12-28T10:00:00+03:30",
                    "end": "2026-12-28T11:00:00+03:30",
                }],
                "total": 1,
            }

    class _TzPlanner:
        async def availability(self, user_id, t_min, t_max):
            # 07:00-08:00 UTC overlaps 06:30-07:30 UTC (lexical compare would miss!)
            return {"busy": [{
                "task_id": "t-1",
                "title": "Deep work",
                "start": "2026-12-28T07:00:00Z",
                "end": "2026-12-28T08:00:00Z",
            }]}

    executors = make_calendar_executors(_TzCal(), _TzPlanner())
    res = await executors[("calendar.get_conflicts_with_tasks", TOOL_VERSION)](
        {
            "time_min": "2026-12-28T00:00:00Z",
            "time_max": "2026-12-29T00:00:00Z",
            "timezone": "Asia/Tehran",
        },
        _ctx("u-tz"),
    )
    assert res["status"] == "ok"
    assert res["total_conflicts"] == 1
    assert res["conflicts"][0]["event_id"] == "e-tz"


# ---------------------------------------------------------------------------
# Test 10: move_event validates time order
# ---------------------------------------------------------------------------

@pytest.mark.asyncio
async def test_move_event_validates_time_order():
    """new_start >= new_end raises ValidationAppError."""
    from app.domains.calendar.service import CalendarService
    from app.core.config import Settings
    from app.core.token_crypto import EnvelopeEncryptor
    import base64

    fake_client = FakeGoogleClient()
    kek = base64.b64encode(bytes(range(32))).decode()
    settings = Settings(token_kek=kek)
    encryptor = EnvelopeEncryptor(settings.token_kek, version="v1")

    svc = CalendarService(
        session_factory=None,
        settings=settings,
        encryptor=encryptor,
        client_factory=lambda: fake_client,
    )

    # new_start == new_end (invalid)
    with pytest.raises(ValidationAppError):
        await svc.move_event(
            "user-1", "conn-1",
            event_id="evt-1",
            new_start="2026-01-15T10:00:00+00:00",
            new_end="2026-01-15T10:00:00+00:00",  # same as start
            timezone="UTC",
        )

    # new_start > new_end (also invalid)
    with pytest.raises(ValidationAppError):
        await svc.move_event(
            "user-1", "conn-1",
            event_id="evt-1",
            new_start="2026-01-15T11:00:00+00:00",
            new_end="2026-01-15T10:00:00+00:00",  # before start
            timezone="UTC",
        )


# ---------------------------------------------------------------------------
# Test: registration registers all expected manifests
# ---------------------------------------------------------------------------

def test_register_calendar_tools_registers_all_manifests():
    """register_calendar_tools registers all 11 expected tool manifests."""
    registry = ToolRegistry()
    manifests = register_calendar_tools(registry)

    expected_names = {
        "calendar.get_connection_status",
        "calendar.get_events",
        "calendar.get_events_for_range",
        "calendar.search_events",
        "calendar.get_free_busy",
        "calendar.get_conflicts_with_tasks",
        "calendar.create_event",
        "calendar.update_event",
        "calendar.delete_event",
        "calendar.move_event",
        "calendar.create_events_from_approved_plan",
    }
    registered_names = {m.tool_name for m in manifests}
    assert registered_names == expected_names

    # Verify risk levels
    write_tools = {
        "calendar.create_event", "calendar.update_event", "calendar.move_event",
        "calendar.create_events_from_approved_plan"
    }
    high_risk = {"calendar.delete_event"}
    for m in manifests:
        if m.tool_name in high_risk:
            assert m.risk_level == "high", f"{m.tool_name} should be high risk"
            assert m.confirmation_policy == "always"
        elif m.tool_name in write_tools:
            assert m.risk_level == "medium", f"{m.tool_name} should be medium risk"
            assert m.confirmation_policy == "always"
        else:
            assert m.risk_level == "low", f"{m.tool_name} should be low risk"
            assert m.confirmation_policy == "never"


# ---------------------------------------------------------------------------
# Phase C hardening: FreeBusy merge/error and PATCH validation
# ---------------------------------------------------------------------------

def _real_calendar_service(fake_client):
    from app.domains.calendar.service import CalendarService
    from app.core.config import Settings
    from app.core.token_crypto import EnvelopeEncryptor
    import base64

    kek = base64.b64encode(bytes(range(32))).decode()
    settings = Settings(token_kek=kek)
    encryptor = EnvelopeEncryptor(settings.token_kek, version="v1")
    svc = CalendarService(
        session_factory=None, settings=settings, encryptor=encryptor,
        client_factory=lambda: fake_client,
    )

    class _Conn:
        id = uuid.uuid4()
        status = "connected"
        write_enabled = True
        granted_scopes = ["https://www.googleapis.com/auth/calendar"]

    class _Session:
        async def __aenter__(self): return self
        async def __aexit__(self, *a): pass
        async def execute(self, *a, **kw):
            return types.SimpleNamespace(scalar_one_or_none=lambda: _Conn())
        async def commit(self): pass

    svc._factory = lambda: _Session()

    async def _token(*a, **kw):
        return "access"

    async def _cal(*a, **kw):
        return "cal-primary"

    svc._resolve_access_token = _token
    svc._selected_calendar = _cal
    return svc


@pytest.mark.asyncio
async def test_free_busy_merges_overlaps_and_computes_windows():
    fake = FakeGoogleClient()
    fake._free_busy_response = {
        "cal-a": {"busy": [
            {"start": "2026-01-01T10:00:00+00:00", "end": "2026-01-01T11:00:00+00:00"},
            {"start": "2026-01-01T10:30:00+00:00", "end": "2026-01-01T12:00:00+00:00"},
        ]},
        "cal-b": {"busy": [
            {"start": "2026-01-01T13:00:00+00:00", "end": "2026-01-01T14:00:00+00:00"},
        ]},
    }
    svc = _real_calendar_service(fake)
    out = await svc.get_free_busy(
        "user-1", "conn-1",
        time_min="2026-01-01T09:00:00+00:00",
        time_max="2026-01-01T15:00:00+00:00",
        timezone="UTC",
        calendar_ids=["cal-a", "cal-b"],
    )
    assert out["complete"] is True and out["errors"] == {}
    assert len(out["busy"]) == 2
    assert out["busy"][0] == {"start": "2026-01-01T10:00:00+00:00",
                              "end": "2026-01-01T12:00:00+00:00"}
    assert len(out["free_windows"]) == 3


@pytest.mark.asyncio
async def test_free_busy_never_reports_free_on_provider_error():
    fake = FakeGoogleClient()
    fake._free_busy_response = {
        "cal-a": {"busy": [], "errors": [{"domain": "global", "reason": "notFound"}]},
    }
    svc = _real_calendar_service(fake)
    out = await svc.get_free_busy(
        "user-1", "conn-1",
        time_min="2026-01-01T09:00:00+00:00",
        time_max="2026-01-01T10:00:00+00:00",
        timezone="UTC",
        calendar_ids=["cal-a"],
    )
    assert out["complete"] is False
    assert out["free_windows"] == [] and out["busy"] == []
    assert "cal-a" in out["errors"]


@pytest.mark.asyncio
async def test_free_busy_rejects_invalid_range():
    fake = FakeGoogleClient()
    svc = _real_calendar_service(fake)
    with pytest.raises(ValidationAppError):
        await svc.get_free_busy(
            "user-1", "conn-1",
            time_min="2026-01-02T00:00:00+00:00",
            time_max="2026-01-01T00:00:00+00:00",
            timezone="UTC",
            calendar_ids=["cal-a"],
        )


@pytest.mark.asyncio
async def test_patch_event_rejects_empty_patch():
    fake = FakeGoogleClient()
    svc = _real_calendar_service(fake)
    with pytest.raises(ValidationAppError):
        await svc.patch_event(str(uuid.uuid4()), str(uuid.uuid4()),
                              event_id="evt-1", patch_fields={})


@pytest.mark.asyncio
async def test_patch_event_rejects_bad_time_range():
    fake = FakeGoogleClient()
    svc = _real_calendar_service(fake)
    with pytest.raises(ValidationAppError):
        await svc.patch_event(
            str(uuid.uuid4()), str(uuid.uuid4()), event_id="evt-1",
            patch_fields={"start": "2026-01-01T11:00:00+00:00",
                          "end": "2026-01-01T10:00:00+00:00"},
        )
