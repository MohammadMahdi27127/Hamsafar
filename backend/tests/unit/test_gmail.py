"""Phase 6 Gmail tests.

Deterministic fake Gmail client (no network, no real account): OAuth
state/CSRF, PKCE, identity verification, envelope encryption, read-only
vs modify scopes, explicit write opt-in, durable initial + incremental
(History API) sync with checkpoint-after-commit, expired-cursor recovery,
ownership, expiry/reauthorization and disconnect/revoke. SQLite test DB only.
"""
import base64
import json
import uuid
from datetime import datetime, timedelta, timezone
from urllib.parse import parse_qs, urlparse

import pytest
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.core.config import Settings
from app.core.errors import (
    ConflictAppError,
    DependencyUnavailableError,
    NotFoundAppError,
    ValidationAppError,
)
from app.core.token_crypto import EnvelopeEncryptor
from app.db.base import Base
from app.db.models import agent as _agent_models  # noqa: F401
from app.db.models import gmail as _gmail_models  # noqa: F401
from app.db.models import planner as _planner_models  # noqa: F401  (metadata completeness)
from app.db.models.agent import User
from app.db.models.gmail import GmailConnection
from app.domains.gmail.service import GmailService
from app.providers.gmail.client import (
    SCOPE_GMAIL_MODIFY,
    SCOPE_GMAIL_READONLY,
    SCOPE_OPENID,
    GoogleApiError,
    HistoryPage,
    MessagePage,
    TokenResult,
)

USER = str(uuid.uuid4())
OTHER = str(uuid.uuid4())
KEK = base64.b64encode(bytes(range(32))).decode()


class FakeGmail:
    """In-memory Gmail API stand-in honoring the protocol: profile
    historyId, message pagination and history records."""

    def __init__(self):
        self.grant_write = False
        self.refresh_invalid = False
        self.history_expired = False
        self.page_size = 2
        self.history_id = "100"
        self.messages = [{"id": f"m{i}"} for i in range(3)]
        self.history_records: list[dict] = []
        self.revoked: list[str] = []
        self.last_verifier: str | None = None
        self.last_redirect_uri: str | None = None
        self.last_query: str | None = None
        self.message_details: dict[str, dict] = {}
        self.threads: dict[str, dict] = {}
        self.modified_calls: list[tuple[str, list[str], list[str]]] = []
        self.fail_list_error: GoogleApiError | None = None

    async def exchange_code(self, *, code, code_verifier, redirect_uri):
        self.last_verifier = code_verifier
        self.last_redirect_uri = redirect_uri
        scope = SCOPE_GMAIL_MODIFY if self.grant_write else SCOPE_GMAIL_READONLY
        return TokenResult("access-1", "refresh-1", 3600, [SCOPE_OPENID, scope])

    async def refresh_access_token(self, *, refresh_token):
        if self.refresh_invalid:
            raise GoogleApiError("invalid_grant", "revoked")
        return TokenResult("access-2", None, 3600, [])

    async def revoke_token(self, *, token):
        self.revoked.append(token)

    async def get_userinfo(self, *, access_token):
        return {"sub": "acct-1", "email": "user@example.com"}

    async def get_profile(self, *, access_token):
        return {"historyId": self.history_id}

    async def list_messages(self, *, access_token, page_token=None, include_spam_trash=False,
                            query=None):
        if self.fail_list_error is not None:
            raise self.fail_list_error
        self.last_query = query
        offset = int(page_token) if page_token else 0
        page = self.messages[offset:offset + self.page_size]
        next_offset = offset + self.page_size
        has_more = next_offset < len(self.messages)
        return MessagePage(items=list(page),
                           next_page_token=str(next_offset) if has_more else None)

    async def get_message(self, *, access_token, message_id, format="metadata"):
        return dict(self.message_details.get(message_id, {"id": message_id}))

    async def get_thread(self, *, access_token, thread_id, format="metadata"):
        return dict(self.threads.get(thread_id, {"id": thread_id, "messages": []}))

    async def modify_message(self, *, access_token, message_id,
                             add_label_ids=None, remove_label_ids=None):
        add = list(add_label_ids or [])
        rem = list(remove_label_ids or [])
        self.modified_calls.append((message_id, add, rem))
        labels = ({"INBOX", "UNREAD"} | set(add)) - set(rem)
        return {"id": message_id, "threadId": "t-1", "labelIds": sorted(labels)}

    async def list_history(self, *, access_token, start_history_id, page_token=None):
        if self.history_expired:
            raise GoogleApiError("history_expired", "too old")
        return HistoryPage(items=list(self.history_records),
                           history_id=self.history_id, next_page_token=None)


def _settings(**overrides) -> Settings:
    kwargs = dict(environment="test", database_url=None,
                  google_client_id="client-id", google_client_secret="client-secret",
                  google_redirect_uri="https://api.example.test/gmail/callback",
                  token_kek=KEK, token_kek_version="v1")
    kwargs.update(overrides)
    return Settings(**kwargs)


def _gmail(factory, fake: FakeGmail, settings: Settings | None = None) -> GmailService:
    settings = settings or _settings()
    encryptor = EnvelopeEncryptor(settings.token_kek, version=settings.token_kek_version)
    return GmailService(factory, settings, encryptor, lambda: fake)


async def _setup(tmp_path):
    url = f"sqlite+aiosqlite:///{tmp_path}/gmail.db"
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
    svc = _gmail(factory, fake)
    start = await svc.start_oauth(user)
    conn = await svc.complete_oauth(
        user, code="code-1", state=_state_from(start["authorization_url"]))
    return svc, conn


async def _enable_write(factory, fake, svc: GmailService, conn: dict, user=USER) -> dict:
    fake.grant_write = True
    start = await svc.enable_write(user, conn["id"])
    return await svc.complete_oauth(
        user, code="code-2", state=_state_from(start["authorization_url"]))


# ------------------------------------------------------------------ oauth

def test_oauth_scopes_pkce_state_csrf_and_identity(tmp_path):
    async def scenario(factory):
        fake = FakeGmail()
        svc = _gmail(factory, fake)
        start = await svc.start_oauth(USER)
        query = parse_qs(urlparse(start["authorization_url"]).query)
        scopes = query["scope"][0]
        assert SCOPE_GMAIL_READONLY in scopes and SCOPE_GMAIL_MODIFY not in scopes
        assert query["code_challenge_method"] == ["S256"]
        assert query["access_type"] == ["offline"]
        assert query["redirect_uri"] == ["https://api.example.test/gmail/callback"]
        state = query["state"][0]
        # CSRF: another user cannot spend this state.
        with pytest.raises(ValidationAppError):
            await svc.complete_oauth(OTHER, code="c", state=state)
        # Tampered state fails closed (AES-GCM integrity).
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
        assert fake.last_redirect_uri == "https://api.example.test/gmail/callback"
        assert conn["status"] == "connected" and conn["write_enabled"] is False
        assert SCOPE_GMAIL_READONLY in conn["granted_scopes"]
        # Identity is verified through userinfo, never trusted from the body.
        async with factory() as session:
            row = await session.get(GmailConnection, uuid.UUID(conn["id"]))
            assert row.provider_account_id == "acct-1"
        # OAuth state is single-use: replaying the same callback is rejected.
        with pytest.raises(ValidationAppError):
            await svc.complete_oauth(USER, code="code-1", state=state)

    _run(scenario, tmp_path)


def test_tokens_encrypted_at_rest_and_disconnect(tmp_path):
    async def scenario(factory):
        fake = FakeGmail()
        svc, conn = await _connect(factory, fake)
        async with factory() as session:
            row = await session.get(GmailConnection, uuid.UUID(conn["id"]))
            assert row.access_token_ciphertext and b"access-1" not in row.access_token_ciphertext
            assert row.refresh_token_ciphertext and b"refresh-1" not in row.refresh_token_ciphertext
            assert row.token_dek_ciphertext and row.token_key_version == "v1"
        out = await svc.disconnect(USER, conn["id"])
        assert out["status"] == "revoked" and fake.revoked == ["refresh-1"]
        async with factory() as session:
            row = await session.get(GmailConnection, uuid.UUID(conn["id"]))
            assert row.access_token_ciphertext is None
            assert row.refresh_token_ciphertext is None
            assert row.token_dek_ciphertext is None and row.revoked_at is not None
        with pytest.raises(ConflictAppError):
            await svc.sync_connection(USER, conn["id"])

    _run(scenario, tmp_path)


def test_unconfigured_gmail_fails_closed(tmp_path):
    async def scenario(factory):
        svc = GmailService(factory, _settings(google_client_id=None), None, FakeGmail)
        with pytest.raises(DependencyUnavailableError):
            await svc.start_oauth(USER)

    _run(scenario, tmp_path)


def test_write_opt_in_requires_explicit_reauthorization(tmp_path):
    async def scenario(factory):
        fake = FakeGmail()
        svc, conn = await _connect(factory, fake)
        assert conn["write_enabled"] is False
        conn = await _enable_write(factory, fake, svc, conn)
        assert conn["write_enabled"] is True
        assert SCOPE_GMAIL_MODIFY in conn["granted_scopes"]
        # Reauthorizing read-only downgrades write.
        fake.grant_write = False
        start = await svc.start_oauth(USER)
        downgraded = await svc.complete_oauth(
            USER, code="code-3", state=_state_from(start["authorization_url"]))
        assert downgraded["write_enabled"] is False

    _run(scenario, tmp_path)


# ------------------------------------------------------------------ sync

def test_initial_then_incremental_sync_and_cursor_reset(tmp_path):
    async def scenario(factory):
        fake = FakeGmail()
        svc, conn = await _connect(factory, fake)
        result = await svc.sync_connection(USER, conn["id"])
        assert result["mode"] == "initial" and result["messages_seen"] == 3
        assert result["pages"] == 2 and result["history_id"] == "100"
        assert result["status"] == "synced"
        async with factory() as session:
            row = await session.get(GmailConnection, uuid.UUID(conn["id"]))
            assert row.history_id == "100" and row.last_synced_at is not None
        # Incremental run advances the checkpoint through the History API.
        fake.history_records = [{"messages": [{"id": "m1"}, {"id": "m2"}]}]
        fake.history_id = "150"
        result = await svc.sync_connection(USER, conn["id"])
        assert result["mode"] == "incremental" and result["messages_seen"] == 2
        assert result["history_id"] == "150"
        # Expired cursor triggers a controlled resync (cursor dropped).
        fake.history_expired = True
        result = await svc.sync_connection(USER, conn["id"])
        assert result["status"] == "needs_full_sync" and result["error_code"] == "history_expired"
        async with factory() as session:
            row = await session.get(GmailConnection, uuid.UUID(conn["id"]))
            assert row.history_id is None and row.last_error_code == "history_expired"

    _run(scenario, tmp_path)


def test_expired_grant_requires_reauthorization(tmp_path):
    async def scenario(factory):
        fake = FakeGmail()
        svc, conn = await _connect(factory, fake)
        async with factory() as session:
            row = await session.get(GmailConnection, uuid.UUID(conn["id"]))
            row.token_expires_at = datetime.now(timezone.utc) - timedelta(minutes=5)
            await session.commit()
        fake.refresh_invalid = True
        result = await svc.sync_connection(USER, conn["id"])
        assert result["status"] == "error" and result["error_code"] == "reauthorization_required"
        async with factory() as session:
            row = await session.get(GmailConnection, uuid.UUID(conn["id"]))
            assert row.status == "expired"

    _run(scenario, tmp_path)


def test_ownership_isolation(tmp_path):
    async def scenario(factory):
        fake = FakeGmail()
        svc, conn = await _connect(factory, fake)
        assert (await svc.list_connections(OTHER))["items"] == []
        with pytest.raises(NotFoundAppError):
            await svc.sync_connection(OTHER, conn["id"])
        with pytest.raises(NotFoundAppError):
            await svc.disconnect(OTHER, conn["id"])
        with pytest.raises(NotFoundAppError):
            await svc.enable_write(OTHER, conn["id"])

    _run(scenario, tmp_path)


def test_agent_read_tools_are_bounded_and_user_scoped(tmp_path):
    async def scenario(factory):
        fake = FakeGmail()
        svc, conn = await _connect(factory, fake)
        status = await svc.get_connection_status(USER)
        assert status["connected"] is True
        assert status["capabilities"]["read"] is True
        listing = await svc.list_recent_messages(USER, conn["id"], max_results=2)
        assert listing["total"] == 2
        assert listing["has_more"] is True
        # Search passes the query through the provider boundary.
        await svc.list_recent_messages(USER, conn["id"], max_results=1, query="from:boss")
        assert fake.last_query == "from:boss"
        message = await svc.get_message(USER, conn["id"], "m0")
        assert message["message_id"] == "m0"
        # Ownership: another user cannot read through this connection.
        with pytest.raises(NotFoundAppError):
            await svc.list_recent_messages(OTHER, conn["id"])
        with pytest.raises(NotFoundAppError):
            await svc.get_message(OTHER, conn["id"], "m0")

    _run(scenario, tmp_path)


def test_gmail_tool_registration_and_user_scoping():
    from app.agent.gmail_tools import (
        TOOL_VERSION as GMAIL_TOOL_VERSION,
        make_gmail_executors,
        register_gmail_tools,
    )
    from app.agent.tool_registry import ToolRegistry

    class _Svc:
        async def get_connection_status(self, user_id):
            return {"connected": False, "user_seen": user_id}

    registry = ToolRegistry()
    manifests = register_gmail_tools(registry)
    names = {m.tool_name for m in manifests}
    assert names == {
        "gmail.get_connection_status",
        "gmail.list_recent_messages",
        "gmail.search_messages",
        "gmail.get_message",
        "gmail.get_thread",
        "gmail.modify_labels",
    }
    by_name = {m.tool_name: m for m in manifests}
    assert by_name["gmail.modify_labels"].confirmation_policy == "always"
    assert by_name["gmail.get_thread"].confirmation_policy == "never"
    assert "gmail.send" not in names
    executors = make_gmail_executors(_Svc())
    executor = executors[("gmail.get_connection_status", GMAIL_TOOL_VERSION)]
    import asyncio

    result = asyncio.run(executor({}, {"user_id": "ctx-user"}))
    assert result["status"] == "ok" and result["user_seen"] == "ctx-user"


def test_gmail_thread_html_fallback_and_untrusted_flag(tmp_path):
    async def scenario(factory):
        fake = FakeGmail()
        html_body = base64.urlsafe_b64encode(
            b"<html><style>.x{}</style><script>alert(1)</script><body>Hello <b>World</b></body></html>"
        ).decode().rstrip("=")
        fake.message_details["m-html"] = {
            "id": "m-html",
            "threadId": "t-html",
            "labelIds": ["INBOX", "UNREAD"],
            "snippet": "Hello World",
            "payload": {
                "mimeType": "multipart/alternative",
                "headers": [{"name": "Subject", "value": "HTML Test"},
                            {"name": "From", "value": "a@example.com"}],
                "parts": [{"mimeType": "text/html", "body": {"data": html_body}}],
            },
        }
        fake.threads["t-html"] = {
            "id": "t-html",
            "messages": [fake.message_details["m-html"]],
        }
        svc, conn = await _connect(factory, fake)
        msg = await svc.get_message(USER, conn["id"], "m-html")
        assert msg["untrusted_content"] is True
        assert msg["is_unread"] is True
        assert "Hello World" in msg["body_text"]
        assert "alert(1)" not in msg["body_text"]
        thread = await svc.get_thread(USER, conn["id"], "t-html")
        assert thread["untrusted_content"] is True
        assert thread["total"] == 1
        assert thread["messages"][0]["subject"] == "HTML Test"

    _run(scenario, tmp_path)


def test_gmail_modify_labels_requires_opt_in_and_scope(tmp_path):
    async def scenario(factory):
        fake = FakeGmail()
        svc, conn = await _connect(factory, fake)
        # Read-only connection cannot modify labels.
        with pytest.raises(ConflictAppError) as exc:
            await svc.modify_message_labels(USER, conn["id"], "m0", remove_label_ids=["UNREAD"])
        assert exc.value.code == "WRITE_NOT_ENABLED"

        # Enable write with gmail.modify granted.
        conn = await _enable_write(factory, fake, svc, conn)
        assert conn["write_enabled"] is True

        # Protected labels are rejected.
        with pytest.raises(ValidationAppError):
            await svc.modify_message_labels(USER, conn["id"], "m0", add_label_ids=["SENT"])

        # Mark read & archive succeed.
        updated = await svc.modify_message_labels(
            USER, conn["id"], "m0", add_label_ids=["STARRED"], remove_label_ids=["UNREAD", "INBOX"]
        )
        assert updated["is_unread"] is False
        assert "STARRED" in updated["label_ids"]
        assert "INBOX" not in updated["label_ids"]
        assert fake.modified_calls[-1] == ("m0", ["STARRED"], ["UNREAD", "INBOX"])

        # Even write_enabled=True in DB without gmail.modify scope fails closed.
        async with factory() as session:
            row = await session.get(GmailConnection, uuid.UUID(conn["id"]))
            row.granted_scopes = [SCOPE_OPENID, SCOPE_GMAIL_READONLY]
            await session.commit()
        with pytest.raises(ConflictAppError) as exc2:
            await svc.modify_message_labels(USER, conn["id"], "m0", remove_label_ids=["UNREAD"])
        assert exc2.value.code == "WRITE_NOT_ENABLED"

    _run(scenario, tmp_path)


def test_provider_specific_redirect_uri_guards():
    cal_only = Settings(
        environment="test",
        database_url=None,
        google_client_id="cid",
        google_client_secret="sec",
        google_calendar_redirect_uri="https://api.example.test/cal/cb",
        token_kek=KEK,
    )
    assert cal_only.calendar_configured is True
    assert cal_only.gmail_configured is False

    gmail_only = Settings(
        environment="test",
        database_url=None,
        google_client_id="cid",
        google_client_secret="sec",
        google_gmail_redirect_uri="https://api.example.test/gmail/cb",
        token_kek=KEK,
    )
    assert gmail_only.gmail_configured is True
    assert gmail_only.calendar_configured is False


def test_gmail_auto_discovery_and_sync_intelligence_dedup(tmp_path):
    async def scenario(factory):
        from app.db.models.planner import IdempotencyRecord
        from app.domains.message_intelligence.service import (
            extract_from_gmail,
            intelligence_to_proposal_items,
        )
        from app.domains.planner.service import PlannerService
        from sqlalchemy import select

        fake = FakeGmail()
        body_raw = base64.urlsafe_b64encode(
            b"Team meeting on 2026-12-30. Please send the report."
        ).decode().rstrip("=")
        fake.messages = [{"id": "m-intel"}]
        fake.message_details["m-intel"] = {
            "id": "m-intel",
            "threadId": "t-intel",
            "snippet": "Team meeting on 2026-12-30.",
            "payload": {
                "mimeType": "text/plain",
                "headers": [
                    {"name": "Subject", "value": "Meeting invite"},
                    {"name": "From", "value": "boss@example.com"},
                    {"name": "Date", "value": "2026-12-28T10:00:00+00:00"},
                ],
                "body": {"data": body_raw},
            },
        }
        svc, conn = await _connect(factory, fake)
        assert await svc.resolve_active_connection_id(USER) == conn["id"]

        planner = PlannerService(factory)
        first = await svc.sync_connection(
            USER,
            conn["id"],
            run_intelligence=True,
            extract_fn=extract_from_gmail,
            to_proposal_items_fn=intelligence_to_proposal_items,
            planner_service=planner,
        )
        assert first["status"] == "synced"
        assert first["intelligence_processed"] == 1
        assert first["proposals_created"] == 1
        assert first["intelligence_skipped_dedup"] == 0

        # Ensure raw body is NOT persisted in idempotency_records.
        async with factory() as session:
            markers = (await session.execute(
                select(IdempotencyRecord).where(
                    IdempotencyRecord.operation_scope == f"gmail.intelligence:{conn['id']}"
                )
            )).scalars().all()
            assert len(markers) == 1
            assert "Team meeting" not in str(markers[0].response_reference)

        # Second incremental run with the same message ID skips duplicate processing.
        fake.history_records = [{"messagesAdded": [{"message": {"id": "m-intel"}}]}]
        fake.history_id = "101"
        second = await svc.sync_connection(
            USER,
            conn["id"],
            run_intelligence=True,
            extract_fn=extract_from_gmail,
            to_proposal_items_fn=intelligence_to_proposal_items,
            planner_service=planner,
        )
        assert second["status"] == "synced"
        assert second["intelligence_processed"] == 0
        assert second["proposals_created"] == 0
        assert second["intelligence_skipped_dedup"] == 1

    _run(scenario, tmp_path)


def test_gmail_worker_handler_maps_retryable_and_terminal_errors(tmp_path):
    async def scenario(factory):
        from app.workers.errors import RetryableJobError, TerminalJobError
        from app.workers.infrastructure import _make_gmail_sync_handler
        from app.workers.registry import JobContext

        fake = FakeGmail()
        svc, conn = await _connect(factory, fake)
        handler = _make_gmail_sync_handler(factory, service_factory=lambda: svc)
        ctx = JobContext(
            job_id=uuid.uuid4(),
            job_type="gmail.sync",
            attempt_no=1,
            worker_id="w-test",
            user_id=uuid.UUID(USER),
            idempotency_key="k1",
            correlation_id=None,
            schedule_name=None,
            payload={"user_id": USER, "connection_id": conn["id"]},
        )

        # Transient rate_limited -> RetryableJobError
        fake.fail_list_error = GoogleApiError("rate_limited", "slow down", retryable=True)
        with pytest.raises(RetryableJobError):
            await handler(ctx)

        # Expired grant -> TerminalJobError (no endless retry loop)
        fake.fail_list_error = None
        async with factory() as session:
            row = await session.get(GmailConnection, uuid.UUID(conn["id"]))
            row.token_expires_at = datetime.now(timezone.utc) - timedelta(minutes=5)
            await session.commit()
        fake.refresh_invalid = True
        with pytest.raises(TerminalJobError):
            await handler(ctx)

    _run(scenario, tmp_path)
