"""RFC 5545 subset recurrence validation and wall-clock expansion.

Supported rule parts: FREQ (DAILY/WEEKLY/MONTHLY/YEARLY), INTERVAL,
BYDAY, BYMONTHDAY, BYMONTH, COUNT, UNTIL. Local wall-clock times are
expanded in the rule's IANA timezone (zoneinfo fold=0 for DST overlaps
and gaps) and returned as UTC instants. Occurrence identity is stable
across expansions and edits.
"""
from __future__ import annotations

import uuid
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta, timezone
from zoneinfo import ZoneInfo

from app.core.errors import ValidationAppError
from app.domains.planner.timeutil import as_utc, require_timezone

FREQUENCIES = ("DAILY", "WEEKLY", "MONTHLY", "YEARLY")
WEEKDAYS = ("MO", "TU", "WE", "TH", "FR", "SA", "SU")
_WEEKDAY_INDEX = {name: i for i, name in enumerate(WEEKDAYS)}
_SUPPORTED_KEYS = ("FREQ", "INTERVAL", "BYDAY", "BYMONTHDAY", "BYMONTH", "COUNT", "UNTIL")
_MAX_DAYS = 366 * 200
_MAX_OCCURRENCES = 1000
_WIRE_KEYS = ("FREQ", "INTERVAL", "BYDAY", "BYMONTHDAY", "BYMONTH", "COUNT", "UNTIL")


@dataclass(frozen=True)
class RecurrenceRule:
    freq: str
    interval: int = 1
    byday: tuple[int, ...] = ()
    bymonthday: tuple[int, ...] = ()
    bymonth: tuple[int, ...] = ()
    count: int | None = None
    until: datetime | None = None
    canonical: str = ""

    def to_dict(self) -> dict:
        out: dict = {"freq": self.freq, "interval": self.interval}
        if self.byday:
            out["byday"] = [WEEKDAYS[i] for i in self.byday]
        if self.bymonthday:
            out["bymonthday"] = list(self.bymonthday)
        if self.bymonth:
            out["bymonth"] = list(self.bymonth)
        if self.count is not None:
            out["count"] = self.count
        if self.until is not None:
            out["until"] = self.until.isoformat().replace("+00:00", "Z")
        return out


def _soft_utc(value: datetime) -> datetime:
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc)


def _invalid(field: str, message: str) -> ValidationAppError:
    return ValidationAppError(message, details=[{"field": field, "type": "invalid"}])


def _parse_until(value: str, tz_name: str) -> tuple[datetime, str]:
    text = value.strip()
    if len(text) == 8 and text.isdigit():
        try:
            day = date(int(text[:4]), int(text[4:6]), int(text[6:8]))
        except ValueError as exc:
            raise _invalid("rrule.UNTIL", "UNTIL is not a valid date.") from exc
        local = datetime.combine(day, time(23, 59, 59, 999999), tzinfo=ZoneInfo(tz_name))
        return local.astimezone(timezone.utc), text
    try:
        if text.endswith("Z"):
            text = text[:-1] + "+00:00"
        parsed = datetime.fromisoformat(text)
        if parsed.tzinfo is None:
            raise ValueError("naive")
    except ValueError as exc:
        raise _invalid("rrule.UNTIL", "UNTIL must be YYYYMMDD or RFC 3339 with offset.") from exc
    return parsed.astimezone(timezone.utc), parsed.isoformat().replace("+00:00", "Z")


def parse_rrule(rrule: str, timezone_name: str) -> RecurrenceRule:
    require_timezone(timezone_name)
    if not isinstance(rrule, str) or not rrule.strip():
        raise _invalid("rrule", "rrule is required.")
    text = rrule.strip()
    if text.upper().startswith("RRULE:"):
        text = text[6:]
    parts: dict[str, str] = {}
    for chunk in text.split(";"):
        if not chunk.strip():
            continue
        if "=" not in chunk:
            raise _invalid("rrule", "Each RRULE part must be KEY=VALUE.")
        key, value = chunk.split("=", 1)
        key = key.strip().upper()
        value = value.strip().upper()
        if key not in _SUPPORTED_KEYS:
            raise _invalid(f"rrule.{key}", f"Unsupported RRULE part: {key}.")
        if key in parts:
            raise _invalid(f"rrule.{key}", f"Duplicate RRULE part: {key}.")
        if not value:
            raise _invalid(f"rrule.{key}", f"RRULE part {key} requires a value.")
        parts[key] = value
    if "FREQ" not in parts:
        raise _invalid("rrule.FREQ", "FREQ is required.")
    freq = parts["FREQ"]
    if freq not in FREQUENCIES:
        raise _invalid("rrule.FREQ", f"FREQ must be one of {FREQUENCIES}.")
    interval = 1
    if "INTERVAL" in parts:
        if not parts["INTERVAL"].isdigit() or int(parts["INTERVAL"]) < 1 or int(parts["INTERVAL"]) > 1000:
            raise _invalid("rrule.INTERVAL", "INTERVAL must be an integer 1..1000.")
        interval = int(parts["INTERVAL"])
    byday: tuple[int, ...] = ()
    if "BYDAY" in parts:
        tokens = parts["BYDAY"].split(",")
        values: list[int] = []
        for token in tokens:
            if token not in _WEEKDAY_INDEX:
                raise _invalid("rrule.BYDAY", "BYDAY supports MO,TU,WE,TH,FR,SA,SU.")
            if _WEEKDAY_INDEX[token] not in values:
                values.append(_WEEKDAY_INDEX[token])
        byday = tuple(sorted(values))
    bymonthday: tuple[int, ...] = ()
    if "BYMONTHDAY" in parts:
        tokens = parts["BYMONTHDAY"].split(",")
        values = []
        for token in tokens:
            if not token.lstrip("+-").isdigit():
                raise _invalid("rrule.BYMONTHDAY", "BYMONTHDAY must be integers.")
            number = int(token)
            if number == 0 or number < -31 or number > 31:
                raise _invalid("rrule.BYMONTHDAY", "BYMONTHDAY must be in 1..31 or -31..-1.")
            if number not in values:
                values.append(number)
        bymonthday = tuple(values)
    bymonth: tuple[int, ...] = ()
    if "BYMONTH" in parts:
        tokens = parts["BYMONTH"].split(",")
        values = []
        for token in tokens:
            if not token.isdigit() or not 1 <= int(token) <= 12:
                raise _invalid("rrule.BYMONTH", "BYMONTH must be in 1..12.")
            if int(token) not in values:
                values.append(int(token))
        bymonth = tuple(sorted(values))
    count = None
    until = None
    until_text = None
    if "COUNT" in parts and "UNTIL" in parts:
        raise _invalid("rrule", "COUNT and UNTIL are mutually exclusive.")
    if "COUNT" in parts:
        if not parts["COUNT"].isdigit() or not 1 <= int(parts["COUNT"]) <= 10000:
            raise _invalid("rrule.COUNT", "COUNT must be an integer 1..10000.")
        count = int(parts["COUNT"])
    if "UNTIL" in parts:
        until, until_text = _parse_until(parts["UNTIL"], timezone_name)
    if freq == "DAILY" and bymonthday and bymonth:
        raise _invalid("rrule", "Unsupported DAILY BYMONTHDAY/BYMONTH combination.")
    if freq == "WEEKLY" and (bymonthday or bymonth):
        raise _invalid("rrule", "WEEKLY does not support BYMONTHDAY or BYMONTH.")
    if freq == "MONTHLY" and bymonth:
        raise _invalid("rrule", "MONTHLY does not support BYMONTH.")
    if freq == "YEARLY" and byday and (bymonthday or bymonth):
        raise _invalid("rrule", "YEARLY BYDAY cannot be combined with BYMONTHDAY/BYMONTH.")
    canonical_parts = [f"FREQ={freq}"]
    if interval != 1:
        canonical_parts.append(f"INTERVAL={interval}")
    if byday:
        canonical_parts.append("BYDAY=" + ",".join(WEEKDAYS[i] for i in byday))
    if bymonthday:
        canonical_parts.append("BYMONTHDAY=" + ",".join(str(v) for v in bymonthday))
    if bymonth:
        canonical_parts.append("BYMONTH=" + ",".join(str(v) for v in bymonth))
    if count is not None:
        canonical_parts.append(f"COUNT={count}")
    if until is not None:
        canonical_parts.append(f"UNTIL={until_text}")
    canonical = ";".join(canonical_parts)
    if len(canonical) > 500:
        raise _invalid("rrule", "rrule is too long.")
    return RecurrenceRule(
        freq=freq, interval=interval, byday=byday, bymonthday=bymonthday,
        bymonth=bymonth, count=count, until=until, canonical=canonical)


def occurrence_id(rule_id, starts_at: datetime) -> str:
    return f"{rule_id}:{as_utc(starts_at).strftime('%Y%m%dT%H%M%SZ')}"


def _month_days(year: int, month: int, bymonthday: tuple[int, ...]) -> set[int]:
    import calendar
    last = calendar.monthrange(year, month)[1]
    days: set[int] = set()
    for value in bymonthday:
        day = value if value > 0 else last + value + 1
        if 1 <= day <= last:
            days.add(day)
    return days


def _matches(rule: RecurrenceRule, day: date, start_day: date) -> bool:
    if rule.freq == "DAILY":
        if (day - start_day).days % rule.interval != 0:
            return False
        if rule.byday and day.weekday() not in rule.byday:
            return False
        return not rule.bymonthday or day.day in rule.bymonthday
    if rule.freq == "WEEKLY":
        start_week = start_day - timedelta(days=start_day.weekday())
        day_week = day - timedelta(days=day.weekday())
        if ((day_week - start_week).days // 7) % rule.interval != 0:
            return False
        allowed = rule.byday or (start_day.weekday(),)
        return day.weekday() in allowed
    if rule.freq == "MONTHLY":
        month_diff = (day.year - start_day.year) * 12 + (day.month - start_day.month)
        if month_diff < 0 or month_diff % rule.interval != 0:
            return False
        if rule.bymonthday:
            if day.day not in _month_days(day.year, day.month, rule.bymonthday):
                return False
        elif day.day != start_day.day:
            return False
        return not rule.byday or day.weekday() in rule.byday
    year_diff = day.year - start_day.year
    if year_diff < 0 or year_diff % rule.interval != 0:
        return False
    allowed_months = rule.bymonth or (start_day.month,)
    if day.month not in allowed_months:
        return False
    if rule.bymonthday:
        if day.day not in _month_days(day.year, day.month, rule.bymonthday):
            return False
    elif day.day != start_day.day:
        return False
    return not rule.byday or day.weekday() in rule.byday


def _parse_exception_time(value: object, field: str) -> datetime:
    if not isinstance(value, str):
        raise _invalid(field, "Exception timestamp must be RFC 3339.")
    try:
        text = value.strip()
        if text.endswith("Z"):
            text = text[:-1] + "+00:00"
        parsed = datetime.fromisoformat(text)
        if parsed.tzinfo is None:
            raise ValueError("naive")
    except ValueError as exc:
        raise _invalid(field, "Exception timestamp must be RFC 3339 with offset.") from exc
    return parsed.astimezone(timezone.utc)


def normalize_exceptions(rule_id, raw: object, timezone_name: str) -> list[dict]:
    require_timezone(timezone_name)
    if raw is None:
        return []
    if not isinstance(raw, list):
        raise _invalid("exceptions", "exceptions must be a list.")
    out: list[dict] = []
    seen: set[str] = set()
    for index, item in enumerate(raw):
        if isinstance(item, str):
            original = _parse_exception_time(item, f"exceptions[{index}]")
            entry = {
                "occurrence_id": occurrence_id(rule_id, original),
                "starts_at": original.isoformat().replace("+00:00", "Z"),
                "action": "cancel",
            }
        elif isinstance(item, dict):
            action = item.get("action", "cancel")
            if action not in ("cancel", "reschedule"):
                raise _invalid(f"exceptions[{index}].action", "action must be cancel or reschedule.")
            original = _parse_exception_time(
                item.get("starts_at"), f"exceptions[{index}].starts_at")
            entry = {
                "occurrence_id": item.get("occurrence_id") or occurrence_id(rule_id, original),
                "starts_at": original.isoformat().replace("+00:00", "Z"),
                "action": action,
            }
            if action == "reschedule":
                if item.get("new_start_at") is None:
                    raise _invalid(f"exceptions[{index}].new_start_at",
                                   "reschedule requires new_start_at.")
                new_start = _parse_exception_time(
                    item.get("new_start_at"), f"exceptions[{index}].new_start_at")
                entry["new_start_at"] = new_start.isoformat().replace("+00:00", "Z")
                if item.get("new_due_at") is not None:
                    new_due = _parse_exception_time(
                        item.get("new_due_at"), f"exceptions[{index}].new_due_at")
                    if new_due < new_start:
                        raise _invalid(f"exceptions[{index}].new_due_at",
                                       "new_due_at must be >= new_start_at.")
                    entry["new_due_at"] = new_due.isoformat().replace("+00:00", "Z")
        else:
            raise _invalid(f"exceptions[{index}]", "Exception must be a timestamp or object.")
        if entry["occurrence_id"] in seen:
            raise _invalid(f"exceptions[{index}]", "Duplicate occurrence exception.")
        seen.add(entry["occurrence_id"])
        out.append(entry)
    return out


def expand_rule(rule_id, task_id, rule: RecurrenceRule, timezone_name: str,
                starts_at: datetime, ends_at: datetime | None,
                exceptions: list[dict] | None, from_dt: datetime, to_dt: datetime,
                *, duration: timedelta = timedelta(0), all_day: bool = False,
                include_cancelled: bool = True) -> list[dict]:
    tz = ZoneInfo(require_timezone(timezone_name))
    starts_at = _soft_utc(starts_at)
    from_dt = _soft_utc(from_dt)
    to_dt = _soft_utc(to_dt)
    if to_dt <= from_dt:
        return []
    if ends_at is not None:
        ends_at = _soft_utc(ends_at)
        if ends_at < starts_at:
            raise _invalid("ends_at", "ends_at must be >= starts_at.")
    local_start = starts_at.astimezone(tz)
    start_day = local_start.date()
    wall_time = local_start.time().replace(tzinfo=None)
    local_to_day = to_dt.astimezone(tz).date()
    local_until_day = rule.until.astimezone(tz).date() if rule.until else local_to_day
    last_day = min(local_to_day, local_until_day, start_day + timedelta(days=_MAX_DAYS))
    exceptions = exceptions or []
    by_occ = {e.get("occurrence_id"): e for e in exceptions}
    by_start = {as_utc(_parse_exception_time(e.get("starts_at"), "exceptions.starts_at")): e
                for e in exceptions}
    generated: list[dict] = []
    seen_occ: set[str] = set()
    count = 0
    day = start_day
    while day <= last_day:
        if _matches(rule, day, start_day):
            local_candidate = datetime.combine(day, wall_time, tzinfo=tz)
            candidate = local_candidate.astimezone(timezone.utc)
            if candidate >= starts_at and (ends_at is None or candidate <= ends_at) \
                    and (rule.until is None or candidate <= rule.until):
                count += 1
                if rule.count is not None and count > rule.count:
                    break
                if from_dt <= candidate < to_dt:
                    occ_id = occurrence_id(rule_id, candidate)
                    exception = by_occ.get(occ_id) or by_start.get(candidate)
                    seen_occ.add(occ_id)
                    status = "scheduled"
                    occ_start = candidate
                    occ_end = candidate + duration
                    if exception is not None:
                        if exception.get("action") == "cancel":
                            status = "cancelled"
                        elif exception.get("action") == "reschedule":
                            status = "rescheduled"
                            occ_start = _parse_exception_time(
                                exception.get("new_start_at"), "exceptions.new_start_at")
                            if exception.get("new_due_at") is not None:
                                occ_end = _parse_exception_time(
                                    exception.get("new_due_at"), "exceptions.new_due_at")
                            else:
                                occ_end = occ_start + duration
                    if status == "cancelled" and not include_cancelled:
                        pass
                    else:
                        generated.append({
                            "occurrence_id": occ_id,
                            "rule_id": str(rule_id),
                            "task_id": str(task_id),
                            "original_starts_at": candidate.isoformat().replace("+00:00", "Z"),
                            "starts_at": occ_start.isoformat().replace("+00:00", "Z"),
                            "ends_at": occ_end.isoformat().replace("+00:00", "Z"),
                            "timezone": timezone_name,
                            "all_day": bool(all_day),
                            "status": status,
                        })
        day += timedelta(days=1)
        if len(generated) >= _MAX_OCCURRENCES:
            break
    for exception in exceptions:
        if exception.get("action") != "reschedule":
            continue
        occ_id = exception.get("occurrence_id")
        if occ_id in seen_occ:
            continue
        new_start = _parse_exception_time(exception.get("new_start_at"), "exceptions.new_start_at")
        if not (from_dt <= new_start < to_dt):
            continue
        new_end = (_parse_exception_time(exception.get("new_due_at"), "exceptions.new_due_at")
                   if exception.get("new_due_at") is not None else new_start + duration)
        original = _parse_exception_time(exception.get("starts_at"), "exceptions.starts_at")
        generated.append({
            "occurrence_id": occ_id,
            "rule_id": str(rule_id),
            "task_id": str(task_id),
            "original_starts_at": original.isoformat().replace("+00:00", "Z"),
            "starts_at": new_start.isoformat().replace("+00:00", "Z"),
            "ends_at": new_end.isoformat().replace("+00:00", "Z"),
            "timezone": timezone_name,
            "all_day": bool(all_day),
            "status": "rescheduled",
        })
    generated.sort(key=lambda item: (item["starts_at"], item["occurrence_id"]))
    return generated


def normalize_rule_data(data: dict, timezone_name: str) -> dict:
    if not isinstance(data, dict):
        raise _invalid("body", "Recurrence body must be an object.")
    rrule = parse_rrule(data.get("rrule"), timezone_name)
    starts_at = data.get("starts_at")
    if starts_at is None:
        raise _invalid("starts_at", "starts_at is required.")
    if isinstance(starts_at, str):
        starts_at = _parse_exception_time(starts_at, "starts_at")
    elif isinstance(starts_at, datetime):
        starts_at = _soft_utc(starts_at)
    else:
        raise _invalid("starts_at", "starts_at must be RFC 3339.")
    ends_at = data.get("ends_at")
    if ends_at is not None:
        if isinstance(ends_at, str):
            ends_at = _parse_exception_time(ends_at, "ends_at")
        elif isinstance(ends_at, datetime):
            ends_at = _soft_utc(ends_at)
        else:
            raise _invalid("ends_at", "ends_at must be RFC 3339.")
        if ends_at < starts_at:
            raise _invalid("ends_at", "ends_at must be >= starts_at.")
    return {
        "rule": rrule, "rrule": rrule.canonical, "timezone": timezone_name,
        "starts_at": starts_at, "ends_at": ends_at,
    }


def rule_wire(rule, task_id=None) -> dict:
    parsed = parse_rrule(rule.rrule, rule.timezone)
    return {
        "id": str(rule.id),
        "task_id": str(task_id or rule.task_id),
        "rrule": parsed.canonical,
        "timezone": rule.timezone,
        "starts_at": rule.starts_at.isoformat().replace("+00:00", "Z")
        if rule.starts_at.tzinfo else rule.starts_at.isoformat() + "Z",
        "ends_at": rule.ends_at.isoformat().replace("+00:00", "Z")
        if rule.ends_at and rule.ends_at.tzinfo else (rule.ends_at.isoformat() + "Z" if rule.ends_at else None),
        "exceptions": list(rule.exceptions or []),
        "version": int(getattr(rule, "version", 1) or 1),
        "created_at": rule.created_at.isoformat().replace("+00:00", "Z")
        if rule.created_at.tzinfo else rule.created_at.isoformat() + "Z",
        "updated_at": rule.updated_at.isoformat().replace("+00:00", "Z")
        if rule.updated_at.tzinfo else rule.updated_at.isoformat() + "Z",
    }

