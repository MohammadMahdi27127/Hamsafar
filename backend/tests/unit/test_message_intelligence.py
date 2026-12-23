"""Phase 6 Part 2 Message Intelligence unit tests.

Deterministic fake data; SQLite/aiosqlite stands in for PostgreSQL.
No network, no real OAuth: pure extraction + proposal conversion logic.
"""
from __future__ import annotations

import json
import uuid
from datetime import datetime, timezone

import pytest
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.core.config import Settings
from app.db.base import Base
from app.db.models import agent as _agent_models  # noqa: F401
from app.db.models import planner as _planner_models  # noqa: F401
from app.db.models.agent import User
from app.domains.message_intelligence import (
    IntelligenceCandidate,
    extract_from_gmail,
    extract_from_sms,
    intelligence_to_proposal_items,
)

USER = str(uuid.uuid4())
OTHER = str(uuid.uuid4())

KEK = "test-kek-value"


def _settings(**overrides) -> Settings:
    kwargs = dict(
        environment="test", database_url=None,
        google_client_id="client-id", google_client_secret="client-secret",
        google_redirect_uri="https://api.example.test/gmail/callback",
        token_kek=KEK, token_kek_version="v1",
    )
    kwargs.update(overrides)
    return Settings(**kwargs)


def _run(coro_fn, tmp_path):
    import asyncio

    async def scenario():
        url = f"sqlite+aiosqlite:///{tmp_path}/mi.db"
        engine = create_async_engine(url, poolclass=NullPool, connect_args={"timeout": 30})
        async with engine.begin() as conn:
            await conn.run_sync(Base.metadata.create_all)
        factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
        async with factory() as session:
            session.add(User(id=uuid.UUID(USER), timezone="UTC", status="active"))
            await session.commit()
        try:
            await coro_fn(factory)
        finally:
            await engine.dispose()

    asyncio.run(scenario())


# ---------------------------------------------------------------------- extractors


def test_extract_from_gmail_basic():
    """Very small happy‑path test: a message with obvious keywords."""
    data = {
        "id": "msg-001",
        "thread_id": "thr-001",
        "subject": "Lunch meeting next week",
        "from": "boss@example.com",
        "date": None,
        "body_text": "Lunch meeting next week on Friday at 1pm. Please call client after.",
        "snippet": "Lunch meeting next week.",
    }
    candidates = extract_from_gmail(data)
    assert len(candidates) >= 1
    # Should find at least a task (call) and maybe a date/event
    types = {c.intelligence_type for c in candidates}
    assert "task" in types or "event" in types


def test_extract_from_gmail_no_match():
    """Message with no date/verb patterns should yield empty list."""
    data = {
        "id": "msg-002",
        "thread_id": "thr-002",
        "subject": "FYI: here is the report",
        "from": "co-worker@example.com",
        "date": None,
        "body_text": "Just FYI, the Q3 report is attached.",
        "snippet": "FYI: here is the report",
    }
    candidates = extract_from_gmail(data)
    assert len(candidates) == 0


def test_extract_from_sms_appointment():
    """SMS with clear appointment pattern."""
    data = {
        "id": "sms-001",
        "body": "Your appointment on 2026-12-23 at 14:00. Call back to confirm.",
        "address": "+15551234567",
    }
    candidates = extract_from_sms(data)
    assert len(candidates) == 1
    assert candidates[0].intelligence_type == "appointment"
    assert "14:00" in candidates[0].title or "14:00" in candidates[0].description


def test_extract_from_sms_task():
    """SMS with action verb."""
    data = {
        "id": "sms-002",
        "body": "Please pay the invoice by Friday.",
        "address": "+15551234567",
    }
    candidates = extract_from_sms(data)
    assert len(candidates) == 1
    assert candidates[0].intelligence_type == "task"


def test_extract_from_sms_no_match():
    """SMS without patterns returns empty."""
    data = {
        "id": "sms-003",
        "body": "Hey, what's up?",
        "address": "+15551234567",
    }
    candidates = extract_from_sms(data)
    assert len(candidates) == 0


# --------------------------------------------------------------------- dedup keys


def test_dedup_key_gmail():
    key1 = IntelligenceCandidate.__dataclass_fields__["deduplication_key"]  # just sanity
    # We'll just check that sha256-based generation is deterministic
    from app.domains.message_intelligence.service import _make_dedup_key
    k = _make_dedup_key("gmail", "msg-123", "some_suffix")
    assert len(k) == 32
    assert _make_dedup_key("gmail", "msg-123", "some_suffix") == k  # deterministic


def test_dedup_key_sms():
    from app.domains.message_intelligence.service import _make_dedup_key
    k = _make_dedup_key("sms", "sms-456", "")
    assert len(k) == 32


# --------------------------------------------------------------------- proposal conversion


def test_intelligence_to_proposal_items_events():
    """Event candidates map to calendar_event proposal items."""
    from app.domains.message_intelligence.service import IntelligenceCandidate
    cand = IntelligenceCandidate(
        intelligence_type="event",
        title="Team sync",
        description="Weekly sync",
        structured_payload={"start_at": datetime(2026, 12, 20, 10, 0, tzinfo=timezone.utc),
                           "end_at": datetime(2026, 12, 20, 11, 0, tzinfo=timezone.utc),
                           "timezone": "UTC"},
        confidence=0.9,
        source_type="gmail",
        source_id="msg-001",
        source_timestamp=datetime(2026, 12, 20, 10, 0, tzinfo=timezone.utc),
        timezone="UTC",
        deduplication_key="abc123",
        provenance={"gmail_message_id": "msg-001"},
    )
    items = intelligence_to_proposal_items([cand])
    assert len(items) == 1
    item = items[0]
    assert item["item_type"] == "calendar_event"
    assert "start_at" in item["payload"]
    assert "end_at" in item["payload"]
    assert item["validation_status"] == "valid"  # has title and timezone


def test_intelligence_to_proposal_items_tasks():
    """Task candidates map to task proposal items."""
    from app.domains.message_intelligence.service import IntelligenceCandidate
    cand = IntelligenceCandidate(
        intelligence_type="task",
        title="Call client",
        description="Follow up call",
        structured_payload={"due_at": datetime(2026, 12, 22, 17, 0, tzinfo=timezone.utc),
                           "timezone": "UTC",
                           "priority": 3},
        confidence=0.8,
        source_type="gmail",
        source_id="msg-002",
        source_timestamp=datetime(2026, 12, 22, 17, 0, tzinfo=timezone.utc),
        timezone="UTC",
        deduplication_key="def456",
        provenance={"gmail_message_id": "msg-002"},
    )
    items = intelligence_to_proposal_items([cand])
    assert len(items) == 1
    item = items[0]
    assert item["item_type"] == "task"
    assert item["payload"]["due_at"] is not None
    assert item["validation_status"] == "valid"


def test_intelligence_to_proposal_items_missing_due():
    """Task without due_at should get needs_clarification."""
    from app.domains.message_intelligence.service import IntelligenceCandidate
    cand = IntelligenceCandidate(
        intelligence_type="task",
        title="Someday task",
        description="No date",
        structured_payload={"timezone": "UTC"},
        confidence=0.3,
        source_type="gmail",
        source_id="msg-003",
        source_timestamp=None,
        timezone="UTC",
        deduplication_key="ghi789",
        provenance={"gmail_message_id": "msg-003"},
    )
    items = intelligence_to_proposal_items([cand])
    assert len(items) == 1
    assert items[0]["validation_status"] == "needs_clarification"


def test_intelligence_to_proposal_items_empty():
    """Empty candidate list returns empty."""
    items = intelligence_to_proposal_items([])
    assert items == []

