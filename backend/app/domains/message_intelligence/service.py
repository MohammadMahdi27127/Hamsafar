"""Message Intelligence shared extraction service (Phase 6 Part 2).

Provider-neutral intelligence extraction for Gmail and SMS sources.
Extracts structured candidates with confidence, provenance and dedup keys.
Actual persistence is caller-responsible (agent_memory_items, preference_observations).

TODOs: Expand pattern extraction (calendar events, tasks from SMS), integrate
with Planner proposal generation, and configure OAuth-enabled Gmail extraction.
"""
from __future__ import annotations

import hashlib
import json
import re
import uuid
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _iso(value: datetime | None) -> str | None:
    if value is None:
        return None
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return value.isoformat()


def _make_dedup_key(source: str, source_id: str | None, suffix: str = "") -> str:
    """Generate a stable deduplication key from provider, message id, and suffix."""
    raw = f"{source}:{source_id or ''}:{suffix}"
    return hashlib.sha256(raw.encode()).hexdigest()[:32]


def _parse_ts(value: Any) -> datetime | None:
    if not value:
        return None
    try:
        if isinstance(value, datetime):
            return value.replace(tzinfo=timezone.utc) if value.tzinfo is None else value
        return datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    except (ValueError, TypeError, AttributeError):
        return None


# ---------------------------------------------------------------------------
# Extraction result
# ---------------------------------------------------------------------------

@dataclass(frozen=True)
class IntelligenceCandidate:
    """Normalized intelligence candidate from any provider."""
    intelligence_type: str
    title: str
    description: str | None
    structured_payload: dict[str, Any]
    confidence: float
    source_type: str  # "gmail" or "sms" (pre-filtered, OTP-free)
    source_id: str | None
    source_timestamp: datetime | None
    timezone: str
    deduplication_key: str
    provenance: dict[str, Any]


# ---------------------------------------------------------------------------
# Gmail extraction
# ---------------------------------------------------------------------------

def _extract_calendar_events_from_gmail(data: dict) -> list[dict]:
    """Parse Gmail message for calendar event patterns.

    Look for date/time patterns, structured data attachments, or
    explicit calendar invites (ICS). Return empty list if none found.
    """
    candidates = []
    text = (data.get("body_text") or data.get("snippet") or "").lower()

    # Very simple: if message contains date-like patterns with event keywords
    date_patterns = re.findall(
        r"\b(?:\d{1,2}[/\-]\d{1,2}[/\-]\d{2,4}|\d{4}[/\-]\d{1,2}[/\-]\d{1,2})\b", text,
    )
    event_keywords = ["meeting", "appointment", "lunch", "dinner", "call", "session", "event"]
    for p in date_patterns:
        for kw in event_keywords:
            if kw in text:
                start = _parse_ts(data.get("date"))
                candidates.append({
                    "intelligence_type": "event",
                    "title": f"{kw.title()} from email",
                    "description": f"Calendar event detected in Gmail message {data.get('subject', 'N/A')}",
                    "structured_payload": {
                        "start_at": start,
                        "end_at": start,  # placeholder; real impl would parse duration
                        "timezone": "UTC",
                        "location": data.get("from"),
                    },
                    "confidence": 0.45,  # low confidence for pattern-only extraction
                    "source_type": "gmail",
                    "source_id": data.get("id"),
                    "source_timestamp": start,
                    "timezone": "UTC",
                    "deduplication_key": _make_dedup_key("gmail", data.get("id"), p),
                    "provenance": {
                        "gmail_message_id": data.get("id"),
                        "gmail_thread_id": data.get("thread_id"),
                        "subject": data.get("subject"),
                    },
                })
    return candidates


def _extract_tasks_from_gmail(data: dict) -> list[dict]:
    """Parse Gmail message for task/action-item patterns.

    Heuristic: sentence fragments with verbs + due-date-like tokens.
    """
    candidates = []
    text = (data.get("body_text") or data.get("snippet") or "").lower()
    verbs = ["call", "send", "submit", "pay", "book", "reserve", "attend"]
    for v in verbs:
        if v in text:
            # Simple heuristic: find a near-future date token
            date_token = re.search(r"\b(\d{1,2}[/\-]\d{1,2})\b", text)
            start = _parse_ts(date_token.group(1) if date_token else None)
            candidates.append({
                "intelligence_type": "task",
                "title": f"Action item: {v} from email",
                "description": f"Task detected in Gmail: {v}.{date_token.group(1) if date_token else ''}",
                "structured_payload": {
                    "due_at": start,
                    "timezone": "UTC",
                    "priority": 3,
                },
                "confidence": 0.4,
                "source_type": "gmail",
                "source_id": data.get("id"),
                "source_timestamp": start,
                "timezone": "UTC",
                "deduplication_key": _make_dedup_key("gmail", data.get("id"), v),
                "provenance": {
                    "gmail_message_id": data.get("id"),
                    "gmail_thread_id": data.get("thread_id"),
                    "subject": data.get("subject"),
                },
            })
    return candidates


def _extract_entities_from_gmail(data: dict) -> list[dict]:
    """Extract notable entities and dates from Gmail content."""
    candidates = []
    text = (data.get("body_text") or data.get("snippet") or "")
    # Simple date extraction
    dates = re.findall(r"\b\d{1,2}[/\-]\d{1,2}[/\-]\d{2,4}\b", text)
    for d in dates[:3]:
        candidates.append({
            "intelligence_type": "important_date",
            "title": "Important date from email",
            "description": f"Date found: {d}",
            "structured_payload": {"date": d},
            "confidence": 0.35,
            "source_type": "gmail",
            "source_id": data.get("id"),
            "source_timestamp": _parse_ts(d),
            "timezone": "UTC",
            "deduplication_key": _make_dedup_key("gmail", data.get("id"), d),
            "provenance": {"gmail_message_id": data.get("id")},
        })
    return candidates


def extract_from_gmail(data: dict) -> list[IntelligenceCandidate]:
    """Extract IntelligenceCandidate[] from a Gmail message dict.

    data dict keys expected: id, thread_id, subject, from, date,
    body_text, snippet, labels.
    """
    raw = []
    raw.extend(_extract_calendar_events_from_gmail(data))
    raw.extend(_extract_tasks_from_gmail(data))
    raw.extend(_extract_entities_from_gmail(data))
    return [IntelligenceCandidate(**item) for item in raw]


# ---------------------------------------------------------------------------
# SMS extraction
# ---------------------------------------------------------------------------

def _extract_appointment_from_sms(data: dict) -> dict | None:
    """Detect appointment/confirmation patterns in a locally processed SMS.

    The SMS content should already have had OTP/verification codes filtered out
    by the Android connector. We look for pattern: "Your appointment on DATE at TIME".
    """
    text = data.get("body", "")
    if not text:
        return None

    # Common appointment patterns
    patterns = [
        r"appointment.*?on\s+([^\.,;]+)",
        r"scheduled.*?([^\.,;]+)\s+at\s+([^\.,;]+)",
        r"confirmation.*?for\s+([^\.,;]+)",
    ]
    for pat in patterns:
        m = re.search(pat, text, re.IGNORECASE)
        if m:
            date_str = m.group(1).strip() if len(m.groups()) >= 1 else None
            time_str = m.group(2).strip() if len(m.groups()) >= 2 else None
            try:
                parsed_dt = None
                if date_str:
                    # Very simple date parse
                    parsed_dt = _parse_ts(date_str)
                return {
                    "intelligence_type": "appointment",
                    "title": f"Appointment from SMS",
                    "description": f"SMS appointment detected: {text[:80]}...",
                    "structured_payload": {
                        "start_at": parsed_dt,
                        "end_at": parsed_dt,
                        "timezone": "UTC",
                        "location": None,
                    },
                    "confidence": 0.65,
                    "source_type": "sms",
                    "source_id": data.get("id"),
                    "source_timestamp": parsed_dt,
                    "timezone": "UTC",
                    "deduplication_key": _make_dedup_key("sms", data.get("id"), ""),
                    "provenance": {
                        "sms_id": data.get("id"),
                        "sms_thread_id": data.get("thread_id"),
                        "address": data.get("address"),
                    },
                }
            except (ValueError, TypeError):
                continue
    return None


def _extract_task_from_sms(data: dict) -> dict | None:
    """Detect task/actionable patterns in a locally processed SMS."""
    text = data.get("body", "")
    if not text:
        return None

    # Look for action verbs + dates
    verbs = ["pay", "book", "reserve", "attend", "register", " RSVP"]
    for v in verbs:
        if v in text.lower():
            # Try to find a date nearby
            date_match = re.search(r"(\d{1,2}[/\-]\d{1,2})", text)
            start = _parse_ts(date_match.group(1)) if date_match else None
            return {
                "intelligence_type": "task",
                "title": f"Action item from SMS",
                "description": f"SMS task detected: {text[:60]}...",
                "structured_payload": {
                    "due_at": start,
                    "timezone": "UTC",
                    "priority": 3,
                },
                "confidence": 0.55,
                "source_type": "sms",
                "source_id": data.get("id"),
                "source_timestamp": start,
                "timezone": "UTC",
                "deduplication_key": _make_dedup_key("sms", data.get("id"), "_task"),
                "provenance": {
                    "sms_id": data.get("id"),
                    "address": data.get("address"),
                },
            }
    return None


def extract_from_sms(data: dict) -> list[IntelligenceCandidate]:
    """Extract IntelligenceCandidate[] from a locally processed SMS dict.

    data dict keys expected: id, body, address, date, thread_id.
    OTP codes must already be filtered out by the Android connector.
    """
    candidates = []
    appointment = _extract_appointment_from_sms(data)
    if appointment:
        candidates.append(IntelligenceCandidate(**appointment))
    task = _extract_task_from_sms(data)
    if task:
        candidates.append(IntelligenceCandidate(**task))
    return candidates


# ---------------------------------------------------------------------------
# Planner proposal generation (minimal integration)
# ---------------------------------------------------------------------------

def intelligence_to_proposal_items(candidates: list[IntelligenceCandidate]) -> list[dict]:
    """Convert IntelligenceCandidate[] into Planner proposal-ready dicts.

    Each dict has: item_type, payload, schema_version, position, validation_status.
    Callers should then use the PlannerService.create_proposal flow.
    """
    results = []
    for i, cand in enumerate(candidates):
        if cand.intelligence_type == "event":
            raw_start = cand.structured_payload.get("start_at")
            raw_end = cand.structured_payload.get("end_at")
            payload = {
                "title": cand.title,
                "description": cand.description,
                "start_at": _iso(raw_start) if isinstance(raw_start, datetime) else raw_start,
                "end_at": _iso(raw_end) if isinstance(raw_end, datetime) else raw_end,
                "timezone": cand.timezone,
            }
            results.append({
                "item_type": "calendar_event",
                "payload": payload,
                "schema_version": "1.0",
                "position": i,
                "validation_status": "valid" if payload.get("title") and payload.get("timezone") else "needs_clarification",
            })
        elif cand.intelligence_type == "task":
            raw_due = cand.structured_payload.get("due_at")
            payload = {
                "title": cand.title,
                "description": cand.description,
                "due_at": _iso(raw_due) if isinstance(raw_due, datetime) else raw_due,
                "timezone": cand.timezone,
                "priority": cand.structured_payload.get("priority", 3),
            }
            results.append({
                "item_type": "task",
                "payload": payload,
                "schema_version": "1.0",
                "position": i,
                "validation_status": "valid" if payload.get("title") and payload.get("due_at") else "needs_clarification",
            })
        elif cand.intelligence_type == "appointment":
            raw_start = cand.structured_payload.get("start_at")
            payload = {
                "title": cand.title,
                "description": cand.description,
                "start_at": _iso(raw_start) if isinstance(raw_start, datetime) else raw_start,
                "timezone": cand.timezone,
            }
            results.append({
                "item_type": "calendar_event",
                "payload": payload,
                "schema_version": "1.0",
                "position": i,
                "validation_status": "valid" if payload.get("title") and payload.get("timezone") else "needs_clarification",
            })
        else:
            continue
    return results
