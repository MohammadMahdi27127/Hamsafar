"""Planner time rules: UTC storage, IANA zones, DST-safe handling.

Wire timestamps are RFC 3339 (UTC instant). The accompanying IANA
``timezone`` field states the wall-clock zone the user meant; stored
Timestamps are always tz-aware UTC instants. DST gaps/overlaps at
*creation* time are resolved by zoneinfo conventions and never
silently shifted across users: ``localize_wallclock`` exists for the
Android all-day/date paths and tests, the API accepts absolute
instants. Validation reuses ``zoneinfo.ZoneInfo`` availability —
unknown zones are a 422, never a fallback to UTC.
"""
from __future__ import annotations

from datetime import datetime, timezone
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from app.core.errors import ValidationAppError


def require_timezone(name: str | None) -> str:
    if not name:
        raise ValidationAppError("timezone is required (IANA name).",
                                 details=[{"field": "timezone", "type": "missing"}])
    try:
        ZoneInfo(name)
    except (ZoneInfoNotFoundError, ValueError):
        raise ValidationAppError(f"Unknown IANA timezone: {name!r}.",
                                 details=[{"field": "timezone", "type": "unknown_timezone"}])
    return name


def as_utc(value: datetime) -> datetime:
    """Normalize an aware datetime to UTC; reject naive values."""
    if value.tzinfo is None:
        raise ValidationAppError("Timestamp must carry an offset (RFC 3339).",
                                 details=[{"field": "timestamp", "type": "missing_offset"}])
    return value.astimezone(timezone.utc)


def wallclock_to_utc(wallclock: datetime, tz_name: str) -> datetime:
    """Interpret a naive wall-clock in ``tz_name`` (DST gap/overlap per
    zoneinfo fold=0 semantics) and return the UTC instant."""
    require_timezone(tz_name)
    if wallclock.tzinfo is not None:
        raise ValidationAppError("wallclock must be naive local time.",
                                 details=[{"field": "wallclock", "type": "aware_not_allowed"}])
    return wallclock.replace(tzinfo=ZoneInfo(tz_name)).astimezone(timezone.utc)


def to_wire(value: datetime | None) -> str | None:
    if value is None:
        return None
    # DB-read path: values are stored as UTC instants; SQLite may return
    # them naive, so attach UTC instead of rejecting (input validation
    # stays strict in as_utc).
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")
