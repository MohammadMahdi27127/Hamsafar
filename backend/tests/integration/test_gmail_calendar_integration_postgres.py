"""Real PostgreSQL integration tests for Gmail + Calendar + Durable Worker.

Skipped unless ``HAMSAFAR_TEST_POSTGRES_URL`` points at a disposable
PostgreSQL server. Each test creates a unique database, runs Alembic
migrations to head, and drops it afterwards.
"""
from __future__ import annotations

import asyncio
import base64
import os
import uuid
from datetime import datetime, timezone
from urllib.parse import parse_qs, urlparse

import httpx
import pytest
from alembic import command
from alembic.config import Config
from sqlalchemy import create_engine, select, text
from sqlalchemy.engine import make_url
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

from app.api.v1.deps import get_gmail_service, get_job_service
from app.core.config import Settings
from app.core.security import require_authenticated_identity
from app.core.token_crypto import EnvelopeEncryptor
from app.db.models.agent import User
from app.db.models.gmail import GmailConnection
from app.db.models.outbox import OutboxEvent
from app.db.models.planner import IdempotencyRecord, PlanningProposal
from app.db.models.worker import BackgroundJob
from app.domains.gmail.service import GmailService
from app.main import create_app
from app.providers.gmail.client import (
    SCOPE_GMAIL_READONLY,
    SCOPE_OPENID,
    HistoryPage,
    MessagePage,
    TokenResult,
)
from app.workers.infrastructure import _make_gmail_sync_handler
from app.workers.jobs import JobService
from app.workers.registry import JobRegistry
from app.workers.scheduler import SchedulerService

KEK = base64.b64encode(bytes(range(32))).decode()
USER = str(uuid.uuid4())
OTHER = str(uuid.uuid4())


class _FakeGmailProvider:
    def __init__(self):
        self.history_id = "500"
        body_raw = base64.urlsafe_b64encode(
            b"Important meeting on 2026-12-30. Please submit the budget."
        ).decode().rstrip("=")
        self.msg = {
            "id": "pg-msg-1",
            "threadId": "pg-thread-1",
            "labelIds": ["INBOX", "UNREAD"],
            "snippet": "Important meeting on 2026-12-30.",
            "payload": {
                "mimeType": "text/plain",
                "headers": [
                    {"name": "Subject", "value": "Budget meeting"},
                    {"name": "From", "value": "lead@example.com"},
                    {"name": "Date", "value": "2026-12-28T10:00:00+00:00"},
                ],
                "body": {"data": body_raw},
            },
        }
        self.history_records: list[dict] = []

    async def exchange_code(self, *, code, code_verifier, redirect_uri):
        return TokenResult("pg-access-1", "pg-refresh-1", 3600, [SCOPE_OPENID, SCOPE_GMAIL_READONLY])

    async def refresh_access_token(self, *, refresh_token):
        return TokenResult("pg-access-2", None, 3600, [])

    async def revoke_token(self, *, token):
        return None

    async def get_userinfo(self, *, access_token):
        return {"sub": "pg-acct-1", "email": "pg@example.com"}

    async def get_profile(self, *, access_token):
        return {"historyId": self.history_id}

    async def list_messages(self, *, access_token, page_token=None, include_spam_trash=False, query=None):
        return MessagePage(items=[{"id": "pg-msg-1"}], next_page_token=None)

    async def get_message(self, *, access_token, message_id, format="metadata"):
        return dict(self.msg)

    async def list_history(self, *, access_token, start_history_id, page_token=None):
        return HistoryPage(items=list(self.history_records), history_id=self.history_id)


@pytest.fixture
def pg_urls(monkeypatch):
    raw = os.environ.get("HAMSAFAR_TEST_POSTGRES_URL")
    if not raw:
        pytest.skip("set HAMSAFAR_TEST_POSTGRES_URL to a throwaway PostgreSQL server")
    base = make_url(raw)
    sync_base = base.set(drivername="postgresql+psycopg2")
    db_name = "hamsafar_gc_" + os.urandom(5).hex()
    admin = create_engine(sync_base, isolation_level="AUTOCOMMIT")
    with admin.connect() as conn:
        conn.execute(text(f'CREATE DATABASE "{db_name}"'))
    sync_url = sync_base.set(database=db_name)
    async_url = sync_base.set(drivername="postgresql+asyncpg", database=db_name)
    monkeypatch.setenv("ALEMBIC_DATABASE_URL", async_url.render_as_string(hide_password=False))
    cfg = Config("alembic.ini")
    cfg.set_main_option("script_location", "migrations")
    try:
        command.upgrade(cfg, "head")
        yield sync_url, async_url
    finally:
        with admin.connect() as conn:
            conn.execute(text(f'DROP DATABASE IF EXISTS "{db_name}" WITH (FORCE)'))
        admin.dispose()


def _settings(**over) -> Settings:
    kwargs = dict(
        environment="test",
        database_url=None,
        google_client_id="pg-cid",
        google_client_secret="pg-sec",
        google_gmail_redirect_uri="https://api.example.test/api/v1/gmail/oauth/callback",
        token_kek=KEK,
        token_kek_version="v1",
        scheduler_interval_seconds=1800,
        periodic_health_check_enabled=False,
    )
    kwargs.update(over)
    return Settings(**kwargs)


def test_postgres_gmail_oauth_enqueues_durable_worker_intelligence_and_dedups(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        engine = create_async_engine(async_url, pool_size=8, max_overflow=4)
        factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
        try:
            async with factory() as session:
                session.add(User(id=uuid.UUID(USER), timezone="UTC", status="active"))
                session.add(User(id=uuid.UUID(OTHER), timezone="UTC", status="active"))
                await session.commit()

            settings = _settings()
            job_service = JobService(factory, settings)
            fake = _FakeGmailProvider()
            encryptor = EnvelopeEncryptor(settings.token_kek, version=settings.token_kek_version)
            gmail_service = GmailService(
                factory, settings, encryptor, lambda: fake, job_service=job_service
            )

            # 1. Connect Gmail -> auto-enqueues durable gmail.sync + Outbox row.
            start = await gmail_service.start_oauth(USER)
            state = parse_qs(urlparse(start["authorization_url"]).query)["state"][0]
            conn = await gmail_service.complete_oauth(USER, code="code-1", state=state)
            assert conn["status"] == "connected"

            async with factory() as session:
                jobs = (await session.execute(
                    select(BackgroundJob).where(BackgroundJob.job_type == "gmail.sync")
                )).scalars().all()
                outbox = (await session.execute(
                    select(OutboxEvent).where(OutboxEvent.event_type == "job.requested")
                )).scalars().all()
                assert len(jobs) == 1
                assert len(outbox) == 1
                job_id = str(jobs[0].id)

            # 2. Foreign user cannot trigger sync (404, no orphan job created).
            app = create_app(settings)
            app.dependency_overrides[require_authenticated_identity] = lambda: {"user_id": OTHER}
            app.dependency_overrides[get_gmail_service] = lambda: gmail_service
            app.dependency_overrides[get_job_service] = lambda: job_service
            async with httpx.AsyncClient(
                transport=httpx.ASGITransport(app=app), base_url="http://testserver"
            ) as client:
                r = await client.post(
                    f"/api/v1/gmail/connections/{conn['id']}/sync",
                    headers={"Idempotency-Key": "cross-user-sync"},
                )
                assert r.status_code == 404, r.text
            async with factory() as session:
                jobs_after = (await session.execute(
                    select(BackgroundJob).where(BackgroundJob.job_type == "gmail.sync")
                )).scalars().all()
                assert len(jobs_after) == 1

            # 3. Worker executes gmail.sync -> extracts pending_approval proposal & dedup marker.
            registry = JobRegistry()
            registry.register(
                "gmail.sync",
                _make_gmail_sync_handler(factory, service_factory=lambda: gmail_service),
            )
            exec_res = await job_service.execute_job(job_id, registry=registry, worker_id="pg-w1")
            assert exec_res["outcome"] == "succeeded"

            async with factory() as session:
                db_job = await session.get(BackgroundJob, uuid.UUID(job_id))
                assert db_job.result["intelligence_processed"] == 1
                assert db_job.result["proposals_created"] == 1
                assert db_job.result["history_id"] == "500"
                proposals = (await session.execute(
                    select(PlanningProposal).where(PlanningProposal.user_id == uuid.UUID(USER))
                )).scalars().all()
                assert len(proposals) == 1
                assert proposals[0].status == "pending_approval"
                # Other user sees zero proposals.
                other_props = (await session.execute(
                    select(PlanningProposal).where(PlanningProposal.user_id == uuid.UUID(OTHER))
                )).scalars().all()
                assert other_props == []
                # Raw email body never stored in dedup marker.
                markers = (await session.execute(
                    select(IdempotencyRecord).where(
                        IdempotencyRecord.operation_scope == f"gmail.intelligence:{conn['id']}"
                    )
                )).scalars().all()
                assert len(markers) == 1
                assert "Important meeting" not in str(markers[0].response_reference)

            # 4. Scheduler tick enqueues idempotently (once per interval bucket).
            scheduler = SchedulerService(factory, settings)
            now = datetime.now(timezone.utc)
            tick1 = await scheduler.tick(now=now)
            tick2 = await scheduler.tick(now=now)
            assert len([j for j in tick1["scheduled_jobs"] if j["job_type"] == "gmail.sync"]) == 1
            assert len([j for j in tick2["scheduled_jobs"] if j["job_type"] == "gmail.sync"]) == 0

            # 5. Second worker execution skips duplicate message (no duplicate proposal).
            fake.history_records = [{"messagesAdded": [{"message": {"id": "pg-msg-1"}}]}]
            fake.history_id = "505"
            sched_job_id = [j for j in tick1["scheduled_jobs"] if j["job_type"] == "gmail.sync"][0]["id"]
            exec_res2 = await job_service.execute_job(sched_job_id, registry=registry, worker_id="pg-w2")
            assert exec_res2["outcome"] == "succeeded"

            async with factory() as session:
                db_job2 = await session.get(BackgroundJob, uuid.UUID(sched_job_id))
                assert db_job2.result["intelligence_processed"] == 0
                assert db_job2.result["proposals_created"] == 0
                assert db_job2.result["intelligence_skipped_dedup"] == 1
                proposals_after = (await session.execute(
                    select(PlanningProposal).where(PlanningProposal.user_id == uuid.UUID(USER))
                )).scalars().all()
                assert len(proposals_after) == 1
        finally:
            await engine.dispose()

    asyncio.run(scenario())
