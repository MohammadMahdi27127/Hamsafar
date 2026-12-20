"""Calendar recurrence mapping tests (Phase 3.5).

Covers Hamsafar RRULE -> Google event mapping (_event_body/_exdate_entries)
and Google EXDATE -> Hamsafar exceptions (_inbound_exdates), including
timezone/DST behavior, all-day events, stable occurrence identity, and
explicit rejection of unsupported rule combinations. No network, no DB.
"""
import types
import uuid
from datetime import datetime, timedelta, timezone

import pytest

from app.core.errors import ValidationAppError
from app.domains.calendar.service import CalendarService, _event_body, _exdate_entries
from app.domains.planner.recurrence import expand_rule, normalize_exceptions, parse_rrule

UTC = timezone.utc


def make_task(*, tz="America/New_York", all_day=False,
              start=datetime(2026, 3, 6, 14, 0, tzinfo=UTC),  # 09:00 EST
              duration_hours=1):
    return types.SimpleNamespace(
        id=uuid.uuid4(), title="Standup", description=None, all_day=all_day,
        start_at=start, due_at=start + timedelta(hours=duration_hours), timezone=tz,
    )


EXC_CANCEL = {"starts_at": "2026-03-09T14:00:00Z", "action": "cancel"}
EXC_RESCHEDULE = {"starts_at": "2026-03-10T14:00:00Z", "action": "reschedule",
                  "new_start_at": "2026-03-10T16:00:00Z"}


def test_timed_series_maps_rrule_and_exdates_with_tzid():
    body = _event_body(make_task(), "FREQ=DAILY;INTERVAL=2", [EXC_CANCEL, EXC_RESCHEDULE])
    assert body["recurrence"][0] == "RRULE:FREQ=DAILY;INTERVAL=2"
    # 14:00Z on Mar 9/10 is 10:00 EDT (DST began Mar 8) — wall clock in task tz.
    assert "EXDATE;TZID=America/New_York:20260309T100000" in body["recurrence"]
    assert "EXDATE;TZID=America/New_York:20260310T100000" in body["recurrence"]


def test_reschedule_is_explicit_not_silent():
    body = _event_body(make_task(), "FREQ=DAILY", [EXC_RESCHEDULE])
    # Original occurrence excluded; moved instance limitation is explicit.
    assert body["extendedProperties"]["private"]["hamsafar_reschedules"] == "1"
    body2 = _event_body(make_task(), "FREQ=DAILY", [EXC_CANCEL])
    assert "hamsafar_reschedules" not in body2["extendedProperties"]["private"]


def test_no_exceptions_no_exdate_lines():
    body = _event_body(make_task(), "FREQ=WEEKLY;BYDAY=MO,WE")
    assert body["recurrence"] == ["RRULE:FREQ=WEEKLY;BYDAY=MO,WE"]


def test_all_day_series_uses_date_exdates():
    task = make_task(all_day=True,
                     start=datetime(2026, 3, 6, 5, 0, tzinfo=UTC), duration_hours=24)
    exc = {"starts_at": "2026-03-09T04:00:00Z", "action": "cancel"}  # Mar 9 00:00 EDT
    body = _event_body(task, "FREQ=DAILY", [exc])
    assert "EXDATE;VALUE=DATE:20260309" in body["recurrence"]
    assert body["start"] == {"date": "2026-03-06"}


def test_dst_spring_forward_and_fall_back_wallclock():
    task = make_task()
    # Spring-forward day 2026-03-08: 07:30Z == 03:30 EDT.
    entries, _ = _exdate_entries(task, [{"starts_at": "2026-03-08T07:30:00Z", "action": "cancel"}])
    assert entries == ["EXDATE;TZID=America/New_York:20260308T033000"]
    # Fall-back day 2026-11-01: 06:30Z == 01:30 EST (second 01:30).
    entries, _ = _exdate_entries(task, [{"starts_at": "2026-11-01T06:30:00Z", "action": "cancel"}])
    assert entries == ["EXDATE;TZID=America/New_York:20261101T013000"]


def test_inbound_exdates_all_forms():
    raw = [
        "RRULE:FREQ=DAILY",
        "EXDATE;TZID=America/New_York:20260309T090000",
        "EXDATE:20260310T140000Z",
        "EXDATE;VALUE=DATE:20260311",
        "RDATE;VALUE=DATE:20260312",
    ]
    out = CalendarService._inbound_exdates(raw, "America/New_York")
    # Mar 9 09:00 is EDT (UTC-4) -> 13:00Z; DATE midnight Mar 11 EDT -> 04:00Z.
    assert out == ["2026-03-09T13:00:00Z", "2026-03-10T14:00:00Z", "2026-03-11T04:00:00Z"]


def test_round_trip_exdates_preserve_occurrences():
    task = make_task()
    rule_id = uuid.uuid4()
    google_lines = ["RRULE:FREQ=DAILY", "EXDATE;TZID=America/New_York:20260309T090000",
                    "EXDATE;TZID=America/New_York:20260310T090000"]
    starts = CalendarService._inbound_exdates(google_lines, "America/New_York")
    normalized = normalize_exceptions(rule_id, starts, "America/New_York")
    entries, reschedules = _exdate_entries(task, normalized)
    assert set(entries) == {
        "EXDATE;TZID=America/New_York:20260309T090000",
        "EXDATE;TZID=America/New_York:20260310T090000",
    }
    assert reschedules == 0


@pytest.mark.parametrize("rrule", [
    "FREQ=DAILY",
    "FREQ=WEEKLY;BYDAY=MO,WE,FR",
    "FREQ=WEEKLY;INTERVAL=2",
    "FREQ=MONTHLY;BYMONTHDAY=1,15,-1",
    "FREQ=MONTHLY;BYDAY=MO",
    "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=29",
    "FREQ=YEARLY;INTERVAL=4;BYMONTH=1;BYMONTHDAY=1",
    "FREQ=DAILY;COUNT=10",
    "FREQ=DAILY;UNTIL=20261231T000000Z",
])
def test_supported_patterns_canonicalize(rrule):
    parsed = parse_rrule(rrule, "America/New_York")
    assert parsed.canonical.startswith("FREQ=")
    # Canonical form is itself a valid outbound Google RRULE line.
    body = _event_body(make_task(), parsed.canonical)
    assert body["recurrence"] == [f"RRULE:{parsed.canonical}"]


@pytest.mark.parametrize("rrule", [
    "FREQ=HOURLY",
    "FREQ=WEEKLY;BYMONTHDAY=5",
    "FREQ=MONTHLY;BYMONTH=3",
    "FREQ=DAILY;BYSETPOS=1",
    "INTERVAL=2",
])
def test_unsupported_combinations_rejected(rrule):
    with pytest.raises(ValidationAppError):
        parse_rrule(rrule, "America/New_York")


def test_stable_occurrence_identity_across_expansion_and_exceptions():
    rule_id = uuid.uuid4()
    task_id = uuid.uuid4()
    parsed = parse_rrule("FREQ=DAILY", "America/New_York")
    # Occurrences keep 09:00 wall clock: Mar 9 is EDT, so 13:00Z.
    exc = normalize_exceptions(rule_id, ["2026-03-09T13:00:00Z"], "America/New_York")
    occs = expand_rule(rule_id, task_id, parsed, "America/New_York",
                       datetime(2026, 3, 6, 14, 0, tzinfo=UTC), None, exc,
                       datetime(2026, 3, 6, tzinfo=UTC), datetime(2026, 3, 13, tzinfo=UTC))
    ids = [o["occurrence_id"] for o in occs]
    assert len(ids) == len(set(ids))
    cancelled = [o for o in occs if o.get("status") == "cancelled"]
    assert len(cancelled) == 1
    assert cancelled[0]["occurrence_id"] == exc[0]["occurrence_id"]
    # Re-expansion is deterministic (stable identity for sync dedupe).
    again = expand_rule(rule_id, task_id, parsed, "America/New_York",
                        datetime(2026, 3, 6, 14, 0, tzinfo=UTC), None, exc,
                        datetime(2026, 3, 6, tzinfo=UTC), datetime(2026, 3, 13, tzinfo=UTC))
    assert [o["occurrence_id"] for o in again] == ids
