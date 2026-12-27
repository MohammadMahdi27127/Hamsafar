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
        self.last_query = query
        offset = int(page_token) if page_token else 0
        page = self.messages[offset:offset + self.page_size]
        next_offset = offset + self.page_size
        has_more = next_offset < len(self.messages)
        return MessagePage(items=list(page),
                           next_page_token=str(next_offset) if has_more else None)

    async def get_message(self, *, access_token, message_id, format="metadata"):
        return {"id": message_id}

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
    }
    executors = make_gmail_executors(_Svc())
    executor = executors[("gmail.get_connection_status", GMAIL_TOOL_VERSION)]
    import asyncio

    result = asyncio.run(executor({}, {"user_id": "ctx-user"}))
    assert result["status"] == "ok" and result["user_seen"] == "ctx-user"
