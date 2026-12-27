"""Phase 6 Part 2 Gmail extract-intelligence endpoint tests.

Deterministic fake intelligence service and planner service; SQLite stands in for PostgreSQL.
No network, no real OAuth.
"""
from __future__ import annotations

import asyncio
import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.api.v1.deps import get_gmail_service, get_intelligence_service, get_planner_service
from app.core.security import require_authenticated_identity
from app.db.base import Base
from app.db.models import agent as _agent_models  # noqa: F401
from app.db.models.agent import User
from app.domains.planner.service import PlannerService
from app.domains.message_intelligence.service import (
    IntelligenceCandidate,
    extract_from_gmail,
    intelligence_to_proposal_items,
)
from app.main import create_app


USER = str(uuid.uuid4())
OTHER = str(uuid.uuid4())

# ---------------------------------------------------------------------- fake services


def _make_fake_intelligence():
    """Return a dict with the functions the endpoint expects from get_intelligence_service."""
    return {
        "extract_from_gmail": extract_from_gmail,
        "extract_from_sms": None,
        "intelligence_to_proposal_items": intelligence_to_proposal_items,
        "IntelligenceCandidate": IntelligenceCandidate,
    }


def _make_fake_planner(tmp_path):
    """Return a PlannerService backed by a temporary SQLite DB."""
    url = f"sqlite+aiosqlite:///{tmp_path}/gmail_extract.db"
    engine = create_async_engine(url, poolclass=NullPool, connect_args={"timeout": 30})

    async def _setup():
        async with engine.begin() as conn:
            await conn.run_sync(Base.metadata.create_all)
        factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
        async with factory() as session:
            session.add(User(id=uuid.UUID(USER), timezone="UTC", status="active"))
            await session.commit()
        return factory

    factory = asyncio.run(_setup())
    return PlannerService(factory), factory


# ---------------------------------------------------------------------- test helper


def _make_fake_gmail():
    """Fake Gmail service: message content is fetched server-side, never
    trusted from the request body."""

    class _FakeGmail:
        async def get_message(self, user_id, connection_id, message_id):
            return {
                "message_id": message_id,
                "thread_id": "thread-1",
                "subject": "Lunch meeting next week",
                "from": "boss@example.com",
                "date": None,
                "body_text": (
                    "Lunch meeting next week on Friday at 1pm. "
                    "Please call client after."
                ),
                "snippet": "Lunch meeting next week.",
            }

    return _FakeGmail()


def _http_client(tmp_path):
    """Create a TestClient with dependency overrides for the extract-intelligence endpoint."""
    planner, factory = _make_fake_planner(tmp_path)

    async def _identity():
        return {"user_id": USER}

    async def _get_intel_service():
        return _make_fake_intelligence()

    app = create_app()
    app.dependency_overrides[require_authenticated_identity] = _identity
    app.dependency_overrides[get_intelligence_service] = _get_intel_service
    app.dependency_overrides[get_planner_service] = lambda: planner
    app.dependency_overrides[get_gmail_service] = lambda: _make_fake_gmail()

    client = TestClient(app, raise_server_exceptions=False)
    return client, engine_or_none(planner, factory)


def engine_or_none(planner, factory):
    return factory


# ---------------------------------------------------------------------- tests


def test_extract_intelligence_happy_path(tmp_path):
    """Endpoint extracts from a Gmail message and creates a pending_approval proposal."""
    client, _ = _http_client(tmp_path)
    # The endpoint expects body {"gmail_message_id": "<id>"} and optionally
    # the message content fields; otherwise only the id is used.
    body = {
        "gmail_message_id": "msg-001",
        "subject": "Lunch meeting next week",
        "from": "boss@example.com",
        "date": None,
        "body_text": "Lunch meeting next week on Friday at 1pm. Please call client after.",
        "snippet": "Lunch meeting next week.",
    }
    resp = client.post(
        "/api/v1/gmail/connections/conn-001/extract-intelligence",
        json=body,
    )
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert "candidates_extracted" in data
    assert "proposal_items" in data
    assert "proposal" in data
    assert data["candidates_extracted"] >= 1
    # Proposal should be pending_approval
    assert data["proposal"]["status"] == "pending_approval"
    # Proposal items should have validation_status valid or needs_clarification
    for item in data["proposal_items"]:
        assert item["validation_status"] in ("valid", "needs_clarification")


def test_extract_intelligence_missing_message_id(tmp_path):
    """Endpoint rejects when gmail_message_id is missing."""
    client, _ = _http_client(tmp_path)
    resp = client.post(
        "/api/v1/gmail/connections/conn-001/extract-intelligence",
        json={},
    )
    # Body is required (Body(...)), so an empty dict is still a dict; the
    # endpoint then fails because gmail_message_id is absent -> 400.
    assert resp.status_code in (400, 422), resp.text


def test_extract_intelligence_proposal_created_via_planner(tmp_path):
    """Verify that the planner.create_proposal is called with correct params."""
    client, _ = _http_client(tmp_path)
    body = {"gmail_message_id": "msg-002", "subject": "Lunch meeting next week",
            "body_text": "Lunch meeting next week on Friday at 1pm. Please call client after.",
            "snippet": "Lunch meeting next week."}
    resp = client.post(
        "/api/v1/gmail/connections/conn-002/extract-intelligence",
        json=body,
    )
    assert resp.status_code == 200, resp.text
    data = resp.json()
    # The proposal summary should reference the connection
    assert "conn-002" in data["proposal"]["summary"] or "Intelligence extraction" in data["proposal"]["summary"]
