"""Proposal item payload v1 validation (STATE_MACHINES/C-01 payloads).

Canonical shape is *schema-versioned opaque JSON* (DATA_DICTIONARY:
"payload JSONB NN schema-versioned, not yet a real Task"). v1 fields
mirror TaskCreate/ReminderCreate exactly so approval is a mechanical,
lossless materialization:

- task item: {title, description?, priority?, start_at?, due_at?,
  timezone, all_day?}
- reminder item: {task_item_position, remind_at, timezone,
  delivery_channel?, reminder_type?} — ``task_item_position`` is the
  index (in proposal ``position`` order) of the task item it attaches
  to; approval materializes items in position order.

``validation_status``: ``valid`` | ``invalid`` (malformed/missing
required) | ``needs_clarification`` (well-formed but no time anchor:
task with neither start_at nor due_at and not all_day).
"""
from __future__ import annotations

from datetime import datetime

from app.domains.planner.timeutil import as_utc, require_timezone

PAYLOAD_SCHEMA_VERSION = "1.0"
DELIVERY_CHANNELS = ("android_local", "push", "in_app")
REMINDER_TYPES = ("before_due", "at_start", "custom")


def _parse_ts(value: object) -> datetime:
    if not isinstance(value, str):
        raise ValueError("timestamp must be an RFC 3339 string")
    text = value.strip()
    if text.endswith("Z"):
        text = text[:-1] + "+00:00"
    return as_utc(datetime.fromisoformat(text))


def validate_item_payload(item_type: str, payload: dict) -> tuple[dict, str, list[str]]:
    """Return (normalized_payload, validation_status, error_strings)."""
    errors: list[str] = []
    if not isinstance(payload, dict):
        return {}, "invalid", ["payload must be an object"]
    out: dict = {}
    try:
        if item_type == "task":
            title = payload.get("title")
            if not isinstance(title, str) or not title.strip() or len(title) > 240:
                errors.append("title required (1..240 chars)")
            else:
                out["title"] = title
            if payload.get("description") is not None:
                if not isinstance(payload["description"], str):
                    errors.append("description must be a string")
                else:
                    out["description"] = payload["description"]
            priority = payload.get("priority", 3)
            if not isinstance(priority, int) or isinstance(priority, bool) or not 1 <= priority <= 5:
                errors.append("priority must be an integer 1..5")
            else:
                out["priority"] = priority
            out["timezone"] = require_timezone(payload.get("timezone"))
            start = due = None
            if payload.get("start_at") is not None:
                start = _parse_ts(payload["start_at"])
                out["start_at"] = start.isoformat().replace("+00:00", "Z")
            if payload.get("due_at") is not None:
                due = _parse_ts(payload["due_at"])
                out["due_at"] = due.isoformat().replace("+00:00", "Z")
            if start is not None and due is not None and due < start:
                errors.append("due_at must be >= start_at")
            all_day = payload.get("all_day", False)
            if not isinstance(all_day, bool):
                errors.append("all_day must be a boolean")
            else:
                out["all_day"] = all_day
            if errors:
                return out, "invalid", errors
            if start is None and due is None and not out["all_day"]:
                return out, "needs_clarification", []
            return out, "valid", []
        if item_type == "reminder":
            pos = payload.get("task_item_position")
            if not isinstance(pos, int) or isinstance(pos, bool) or pos < 0:
                errors.append("task_item_position required (int >= 0)")
            else:
                out["task_item_position"] = pos
            if payload.get("remind_at") is None:
                errors.append("remind_at required")
            else:
                remind = _parse_ts(payload["remind_at"])
                out["remind_at"] = remind.isoformat().replace("+00:00", "Z")
            out["timezone"] = require_timezone(payload.get("timezone"))
            channel = payload.get("delivery_channel", "android_local")
            if channel not in DELIVERY_CHANNELS:
                errors.append(f"delivery_channel must be one of {DELIVERY_CHANNELS}")
            else:
                out["delivery_channel"] = channel
            rtype = payload.get("reminder_type", "custom")
            if rtype not in REMINDER_TYPES:
                errors.append(f"reminder_type must be one of {REMINDER_TYPES}")
            else:
                out["reminder_type"] = rtype
            if errors:
                return out, "invalid", errors
            return out, "valid", []
        return {}, "invalid", [f"unknown item_type {item_type!r}"]
    except Exception as exc:  # ValueError from tz/ts parsing surfaces as invalid
        return out, "invalid", errors or [str(exc)]
