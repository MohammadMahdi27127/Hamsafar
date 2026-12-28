"""Gmail domain service (Phase 6): secure OAuth, token custody, durable
incremental synchronization.

Mandatory rules implemented here:

- OAuth state is an AES-256-GCM envelope ciphertext bound to the
  initiating authenticated user, short-lived (10 minutes) and single-use
  (claimed through the shared user-scoped idempotency store), so a
  replayed callback fails closed. PKCE (S256) protects the authorization
  code; the verifier never leaves the encrypted state.
- Google identity is verified through the OpenID ``userinfo`` endpoint; a
  connection is upserted by (user, provider, account). A user id supplied
  by the callback is never trusted.
- Connecting never by itself grants write: the initial authorize URL
  requests ``gmail.readonly`` only; ``gmail.modify`` is requested only
  through ``enable_write`` after explicit opt-in, and ``write_enabled``
  is set only when Google actually grants the scope.
- Google API calls happen OUTSIDE database transactions: a short DB
  read/claim transaction -> provider calls -> one short DB write
  transaction that persists the fully applied batch together with the
  new history checkpoint.
- Synchronization is durable and incremental. The initial sync enumerates
  messages with bounded pagination and stores the current ``historyId``;
  later runs use the Gmail History API from that cursor. An expired
  cursor (``history_expired``) triggers a controlled resync. The
  checkpoint advances ONLY in the transaction that commits the whole
  batch.
- Tokens exist in plaintext only in memory; at rest they are AES-256-GCM
  envelope ciphertexts (see app.core.token_crypto).

Provider configuration (client id/secret/redirect URI) is
environment-only (B-06); without it every entry point fails closed with
503 - no fake connection is ever created.
"""
from __future__ import annotations

import base64
import hashlib
import html
import json
import re
import secrets
import uuid
from datetime import datetime, timedelta, timezone
from urllib.parse import urlencode

from sqlalchemy import select
from sqlalchemy.exc import IntegrityError

from app.core.config import Settings
from app.core.errors import (
    ConflictAppError,
    DependencyUnavailableError,
    NotFoundAppError,
    ValidationAppError,
)
from app.core.token_crypto import EnvelopeEncryptor, TokenCryptoError
from app.db.models.gmail import GmailConnection
from app.db.models.planner import IdempotencyRecord
import app.db.repositories.gmail as gmail_repo
from app.providers.gmail.client import (
    GOOGLE_GMAIL_AUTH_URL,
    SCOPE_EMAIL,
    SCOPE_GMAIL_MODIFY,
    SCOPE_GMAIL_READONLY,
    SCOPE_OPENID,
    GoogleApiError,
    GoogleGmailClient,
    TokenResult,
)

#: Single Gmail mailbox per connection: the sync-state partition key.
_SYNC_PARTITION = "primary"
_STATE_TTL = timedelta(minutes=10)
_STATE_CLAIM_SCOPE = "gmail.oauth.state"
_STATE_PROVIDER = "google_gmail"
_TOKEN_SKEW = timedelta(seconds=60)
#: Bounded pagination: at most this many provider pages per sync run so an
#: unbounded mailbox is never loaded into memory in one pass.
_MAX_SYNC_PAGES = 10
_MAX_INTELLIGENCE_MESSAGES = 25
_INTELLIGENCE_DEDUP_RETENTION = timedelta(days=90)
_MAX_LABELS_PER_MODIFY = 10
_FORBIDDEN_MODIFY_LABELS = frozenset({"SENT", "DRAFT", "CHAT"})
#: Agent read-tool bounds (Phase B): never load an unbounded mailbox, and
#: never emit an unbounded message body to the model.
_MAX_LIST_RESULTS = 50
_MAX_THREAD_MESSAGES = 20
_MAX_MESSAGE_CHARS = 20000
_TAG_RE = re.compile(r"<[^>]+>")
_SCRIPT_STYLE_RE = re.compile(r"<(script|style)[^>]*>.*?</\1>", re.IGNORECASE | re.DOTALL)


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _uid(value) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))


def _b64url(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).decode("ascii").rstrip("=")


def _aware(value: datetime) -> datetime:
    return value if value.tzinfo is not None else value.replace(tzinfo=timezone.utc)


def _normalize_login_hint(raw: str | None) -> str | None:
    """Validate an optional user-entered Google email hint.

    Used ONLY to pre-select the account in Google's official UI and to detect
    account mismatch after Google returns the verified identity. Never used
    as authentication proof.
    """
    if raw is None:
        return None
    hint = str(raw).strip().lower()
    if not hint:
        return None
    if len(hint) > 320 or " " in hint or hint.count("@") != 1:
        raise ValidationAppError(
            "login_hint must be a valid email address.",
            details=[{"field": "login_hint", "type": "format"}],
        )
    local, domain = hint.split("@", 1)
    if not local or not domain or "." not in domain or domain.startswith(".") or domain.endswith("."):
        raise ValidationAppError(
            "login_hint must be a valid email address.",
            details=[{"field": "login_hint", "type": "format"}],
        )
    return hint


def _serialize_connection(conn: GmailConnection, *, sync_status: str = "idle") -> dict:
    """OPENAPI GmailConnection shape (+ additive account_email / sync_status /
    last_error_code / capabilities). Token material is never serialized."""
    scopes = list(conn.granted_scopes or [])
    can_read = conn.status == "connected" and (
        SCOPE_GMAIL_READONLY in scopes or SCOPE_GMAIL_MODIFY in scopes
    )
    can_write = (
        conn.status == "connected"
        and bool(conn.write_enabled)
        and SCOPE_GMAIL_MODIFY in scopes
    )
    return {
        "id": str(conn.id),
        "provider": conn.provider,
        "status": conn.status,
        "account_email": conn.account_email,
        "granted_scopes": scopes,
        "connected_at": conn.connected_at.isoformat() if conn.connected_at else None,
        "history_id": conn.history_id,
        "last_synced_at": conn.last_synced_at.isoformat() if conn.last_synced_at else None,
        "last_error_code": conn.last_error_code,
        "sync_status": sync_status,
        "write_enabled": bool(conn.write_enabled),
        "capabilities": {
            "read": can_read,
            "write": can_write,
            "send": False,  # gmail.send is not configured/requested
        },
    }


class GmailService:
    def __init__(self, session_factory, settings: Settings,
                 encryptor: EnvelopeEncryptor | None,
                 client_factory,
                 *,
                 job_service=None) -> None:
        self._factory = session_factory
        self._settings = settings
        self._crypto = encryptor
        self._client_factory = client_factory  # () -> GoogleGmailClient
        self._job_service = job_service

    # -- configuration guards -------------------------------------------------
    def _require_configured(self) -> None:
        if self._crypto is None:
            raise DependencyUnavailableError(
                "Token encryption is not configured (set HAMSAFAR_TOKEN_KEK).")
        if self._settings.google_client_id_malformed:
            raise DependencyUnavailableError(
                "GOOGLE_CLIENT_ID is malformed (must not contain angle brackets, quotes, or whitespace).")
        if not self._settings.gmail_configured:
            raise DependencyUnavailableError(
                "Gmail is not configured (GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET / "
                "GOOGLE_GMAIL_REDIRECT_URI).")

    def _client(self) -> GoogleGmailClient:
        return self._client_factory()

    # -- OAuth state (CSRF) -----------------------------------------------------
    def _encode_state(self, user_id, *, write: bool, connection_id: str | None,
                      code_verifier: str, expected_email: str | None = None) -> str:
        payload = {
            "uid": str(user_id), "write": write, "provider": _STATE_PROVIDER,
            "conn": connection_id, "verifier": code_verifier,
            "exp": int((_now() + _STATE_TTL).timestamp()),
            "nonce": secrets.token_hex(16),
        }
        if expected_email:
            payload["expected_email"] = expected_email
        blob = self._crypto.encrypt_kek(json.dumps(payload).encode("utf-8"))
        return _b64url(blob)

    def _decode_state(self, user_id, state: str) -> dict:
        """AES-GCM integrity is the signature: any tampering, expiry, or
        user mismatch fails closed. Replays are additionally rejected by
        the single-use claim below."""
        payload = self.decode_callback_state(state)
        if user_id is not None and str(payload.get("uid")) != str(user_id):
            raise ValidationAppError("OAuth state does not belong to this user.")
        return payload

    def decode_callback_state(self, state: str) -> dict:
        """Decrypt/validate state WITHOUT a caller identity (backend GET
        callback): the identity is recovered from the authenticated state.
        The provider binding stops a Calendar state being spent here."""
        try:
            raw = base64.urlsafe_b64decode(state + "=" * (-len(state) % 4))
            payload = json.loads(self._crypto.decrypt_kek(raw))
        except (TokenCryptoError, ValueError) as exc:
            raise ValidationAppError("Invalid OAuth state.") from exc
        if int(payload.get("exp", 0)) < int(_now().timestamp()):
            raise ValidationAppError("Expired OAuth state; restart the connection flow.")
        # Provider is MANDATORY and must match exactly: rejects missing,
        # null, empty, and the other Google integration's provider.
        if str(payload.get("provider") or "") != _STATE_PROVIDER:
            raise ValidationAppError("OAuth state does not belong to this provider.")
        if not payload.get("verifier") or not payload.get("nonce") or not payload.get("uid"):
            raise ValidationAppError("Invalid OAuth state.")
        return payload

    async def _claim_oauth_state(self, user_id, payload: dict) -> None:
        """Make an OAuth state single-use across callbacks/processes using
        the shared user-scoped idempotency store (no schema addition)."""
        nonce = str(payload["nonce"])
        expires_at = datetime.fromtimestamp(int(payload["exp"]), tz=timezone.utc)
        async with self._factory() as session:
            session.add(IdempotencyRecord(
                id=uuid.uuid4(), user_id=_uid(user_id),
                operation_scope=_STATE_CLAIM_SCOPE, idempotency_key=nonce,
                request_hash=hashlib.sha256(nonce.encode("utf-8")).hexdigest(),
                status="completed",
                response_reference={"status": 200, "body": {"used": True}},
                expires_at=expires_at))
            try:
                await session.commit()
            except IntegrityError:
                await session.rollback()
                raise ValidationAppError(
                    "OAuth state has already been used; restart the connection flow.")

    # -- OAuth entry points -----------------------------------------------------
    async def start_oauth(self, user_id, *, write: bool = False,
                          connection_id: str | None = None,
                          login_hint: str | None = None) -> dict:
        self._require_configured()
        expected_email = _normalize_login_hint(login_hint)
        if write and not connection_id:
            raise ValidationAppError(
                "Write scope is only requested by reauthorizing an existing "
                "connection after explicit opt-in (enable-write).")
        if connection_id:
            async with self._factory() as session:
                conn = await gmail_repo.get_connection(session, user_id, connection_id)
                if conn is None:
                    raise NotFoundAppError("Gmail connection not found.")
                if expected_email is None and conn.account_email:
                    expected_email = conn.account_email.lower()
        code_verifier = secrets.token_urlsafe(48)
        challenge = _b64url(hashlib.sha256(code_verifier.encode("ascii")).digest())
        scope = SCOPE_GMAIL_MODIFY if write else SCOPE_GMAIL_READONLY
        params = {
            "client_id": self._settings.google_client_id,
            "redirect_uri": self._settings.gmail_redirect_uri,
            "response_type": "code",
            "scope": f"{SCOPE_OPENID} {SCOPE_EMAIL} {scope}",
            "access_type": "offline",
            "prompt": "consent",
            "include_granted_scopes": "true",
            "state": self._encode_state(user_id, write=write,
                                        connection_id=connection_id,
                                        code_verifier=code_verifier,
                                        expected_email=expected_email),
            "code_challenge": challenge,
            "code_challenge_method": "S256",
        }
        if expected_email:
            params["login_hint"] = expected_email
        return {"authorization_url": f"{GOOGLE_GMAIL_AUTH_URL}?{urlencode(params)}"}

    async def enable_write(self, user_id, connection_id) -> dict:
        """Explicit user opt-in: issues a reauthorization URL asking for
        the modify scope. ``write_enabled`` flips only when Google grants
        it in the callback - starting the flow grants nothing."""
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Connection is revoked; reconnect first.",
                                       code="CONNECTION_REVOKED")
        return await self.start_oauth(user_id, write=True, connection_id=str(connection_id))

    def _store_tokens(self, conn: GmailConnection, tokens: TokenResult,
                      *, requested_scopes: list[str]) -> None:
        if conn.token_dek_ciphertext:
            dek = self._crypto.unwrap_dek(conn.token_dek_ciphertext)
            wrapped = conn.token_dek_ciphertext
        else:
            dek = self._crypto.new_dek()
            wrapped = self._crypto.wrap_dek(dek)
        conn.token_dek_ciphertext = wrapped
        conn.token_key_version = self._crypto.version
        conn.access_token_ciphertext = self._crypto.encrypt_with_dek(dek, tokens.access_token)
        if tokens.refresh_token:
            conn.refresh_token_ciphertext = self._crypto.encrypt_with_dek(dek, tokens.refresh_token)
        conn.token_expires_at = _now() + timedelta(seconds=tokens.expires_in)
        conn.granted_scopes = list(tokens.scopes or requested_scopes)

    def _decrypt(self, conn: GmailConnection) -> tuple[str | None, str | None]:
        if not conn.token_dek_ciphertext or not conn.access_token_ciphertext:
            return None, None
        dek = self._crypto.unwrap_dek(conn.token_dek_ciphertext)
        access = self._crypto.decrypt_with_dek(dek, conn.access_token_ciphertext)
        refresh = (self._crypto.decrypt_with_dek(dek, conn.refresh_token_ciphertext)
                   if conn.refresh_token_ciphertext else None)
        return access, refresh

    async def complete_oauth(self, user_id, *, code: str, state: str) -> dict:
        self._require_configured()
        payload = self._decode_state(user_id, state)
        return await self._finish_oauth(payload, code=code)

    async def complete_oauth_from_state(self, *, code: str, state: str) -> dict:
        """Backend-owned GET callback path: identity comes from the
        authenticated, single-use, provider-bound state, not a Bearer token."""
        self._require_configured()
        payload = self.decode_callback_state(state)
        return await self._finish_oauth(payload, code=code)

    async def _finish_oauth(self, payload: dict, *, code: str) -> dict:
        user_id = payload["uid"]
        await self._claim_oauth_state(user_id, payload)
        client = self._client()
        try:
            tokens = await client.exchange_code(
                code=code, code_verifier=payload["verifier"],
                redirect_uri=self._settings.gmail_redirect_uri)
        except GoogleApiError as exc:
            if exc.code == "invalid_grant":
                raise ValidationAppError(
                    "Authorization code exchange failed; restart the connection flow.") from exc
            raise
        # Google identity verification: possession of a token/state does not
        # prove the account. The userinfo subject binds the connection.
        account_id = None
        verified_email = None
        try:
            info = await client.get_userinfo(access_token=tokens.access_token)
            account_id = info.get("sub") or info.get("email")
            raw_email = info.get("email")
            if raw_email and info.get("email_verified") is True:
                verified_email = str(raw_email).strip().lower()[:320] or None
        except GoogleApiError:
            account_id = None  # hint only; never required for custody
        expected_email = str(payload.get("expected_email") or "").strip().lower() or None
        account_mismatch = bool(
            expected_email and verified_email and verified_email != expected_email
        )
        granted_write = SCOPE_GMAIL_MODIFY in (tokens.scopes or [])
        requested = [SCOPE_OPENID, SCOPE_EMAIL, SCOPE_GMAIL_MODIFY if payload.get("write") else SCOPE_GMAIL_READONLY]
        async with self._factory() as session:
            conn = None
            if payload.get("conn"):
                conn = await gmail_repo.get_connection(session, user_id, payload["conn"])
                if conn is None:
                    raise NotFoundAppError("Gmail connection not found.")
                if (
                    conn.provider_account_id
                    and account_id
                    and str(conn.provider_account_id) != str(account_id)
                ):
                    raise ConflictAppError(
                        "Selected Google account does not match the existing connection.",
                        code="ACCOUNT_MISMATCH",
                    )
            elif account_id:
                conn = await gmail_repo.find_connection_by_account(session, user_id, str(account_id))
            if conn is None:
                conn = GmailConnection(
                    user_id=_uid(user_id), provider="gmail",
                    provider_account_id=str(account_id) if account_id else None,
                    account_email=verified_email,
                    status="connected", granted_scopes=[], connected_at=_now())
                session.add(conn)
                await session.flush()
            if account_id:
                conn.provider_account_id = str(account_id)
            if verified_email:
                conn.account_email = verified_email
            prior_write_enabled = bool(conn.write_enabled)
            self._store_tokens(conn, tokens, requested_scopes=requested)
            conn.status = "connected"
            conn.revoked_at = None
            conn.connected_at = conn.connected_at or _now()
            granted_write = SCOPE_GMAIL_MODIFY in (conn.granted_scopes or [])
            conn.write_enabled = bool(
                granted_write and (prior_write_enabled or bool(payload.get("write"))))
            await session.commit()
            await session.refresh(conn)
            serialized = _serialize_connection(conn)
            if account_mismatch:
                serialized["account_mismatch"] = True
                serialized["expected_email"] = expected_email
        if self._job_service is not None:
            # Schedule initial durable sync through the existing JobService/Outbox.
            stamp = serialized.get("connected_at") or _now().isoformat()
            try:
                await self._job_service.create_job(
                    job_type="gmail.sync",
                    payload={"user_id": str(user_id), "connection_id": serialized["id"]},
                    user_id=str(user_id),
                    idempotency_key=f"gmail.initial:{serialized['id']}:{stamp}",
                    queue="default",
                )
            except Exception:  # noqa: BLE001 - never block OAuth completion on enqueue hiccup
                pass
        return serialized

    async def assert_connection(self, user_id, connection_id) -> None:
        """Ownership guard used before enqueueing durable Gmail jobs."""
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Gmail connection is revoked.",
                                       code="CONNECTION_REVOKED")

    async def resolve_active_connection_id(self, user_id, connection_id: str | None = None) -> str:
        """Return explicit connection_id or auto-discover the user's single active connection."""
        if connection_id:
            return str(connection_id)
        items = (await self.list_connections(user_id)).get("items", [])
        connected = [c for c in items if c.get("status") == "connected"]
        if not connected:
            raise ConflictAppError(
                "No active Gmail connection found for this user.",
                code="GMAIL_NOT_CONNECTED",
            )
        if len(connected) > 1:
            raise ConflictAppError(
                "Multiple Gmail connections found; specify connection_id.",
                code="AMBIGUOUS_CONNECTION",
            )
        return str(connected[0]["id"])

    async def list_connections(self, user_id) -> dict:
        async with self._factory() as session:
            conns = await gmail_repo.list_connections(session, user_id)
            items = []
            for c in conns:
                sync_state = await gmail_repo.get_sync_state(
                    session, user_id, c.id, _SYNC_PARTITION
                )
                items.append(_serialize_connection(
                    c,
                    sync_status=sync_state.status if sync_state is not None else "idle",
                ))
            return {"items": items}

    # -- read-only Agent tools (Phase B) --------------------------------------
    async def get_connection_status(self, user_id) -> dict:
        """Connection metadata for the Agent; never returns token material."""
        result = await self.list_connections(user_id)
        items = result.get("items", [])
        connected = next((c for c in items if c.get("status") == "connected"), None)
        chosen = connected or (items[0] if items else None)
        scopes = list((connected or {}).get("granted_scopes") or [])
        can_read = bool(
            connected is not None
            and (SCOPE_GMAIL_READONLY in scopes or SCOPE_GMAIL_MODIFY in scopes)
        )
        can_write = bool(
            connected is not None
            and connected.get("write_enabled")
            and SCOPE_GMAIL_MODIFY in scopes
        )
        return {
            "connected": connected is not None,
            "connection": chosen,
            "capabilities": {
                "read": can_read,
                "write": can_write,
                "send": False,  # gmail.send is not configured/requested
            },
            "granted_scopes": scopes,
            "last_synced": (connected or {}).get("last_synced_at"),
        }

    @staticmethod
    def _header_map(message: dict) -> dict:
        headers = ((message.get("payload") or {}).get("headers") or [])
        return {
            str(h.get("name", "")).lower(): str(h.get("value", ""))
            for h in headers if isinstance(h, dict)
        }

    @classmethod
    def _normalize_metadata(cls, message: dict) -> dict:
        """Bounded metadata only — no message bodies leak from list tools."""
        h = cls._header_map(message)
        label_ids = [str(x) for x in (message.get("labelIds") or []) if x]
        return {
            "message_id": message.get("id"),
            "thread_id": message.get("threadId"),
            "subject": h.get("subject"),
            "from": h.get("from"),
            "date": h.get("date"),
            "snippet": (message.get("snippet") or "")[:280],
            "label_ids": label_ids,
            "is_unread": "UNREAD" in label_ids,
        }

    @staticmethod
    def _decode_part_text(part: dict, *, limit: int) -> str:
        """Best-effort recursive MIME decoding (text/plain preferred, safe
        tag-stripped text/html fallback). Output is truncated to ``limit``
        characters and must always be treated as untrusted data."""
        plain_parts: list[str] = []
        html_parts: list[str] = []

        def decode_body(data_raw: object) -> str:
            try:
                data = str(data_raw)
                padded = data + "=" * (-len(data) % 4)
                return base64.urlsafe_b64decode(padded).decode("utf-8", "replace")
            except (ValueError, TypeError):
                return ""

        def walk(node: dict) -> None:
            if len("".join(plain_parts)) >= limit and plain_parts:
                return
            mime = str(node.get("mimeType") or "").lower().split(";", 1)[0].strip()
            body = node.get("body") or {}
            if mime == "text/plain" and body.get("data"):
                plain_parts.append(decode_body(body["data"]))
            elif mime == "text/html" and body.get("data"):
                raw_html = decode_body(body["data"])
                cleaned = _SCRIPT_STYLE_RE.sub(" ", raw_html)
                cleaned = html.unescape(_TAG_RE.sub(" ", cleaned))
                html_parts.append(" ".join(cleaned.split()))
            for child in node.get("parts") or []:
                if isinstance(child, dict):
                    walk(child)

        walk(part or {})
        if plain_parts:
            return "".join(plain_parts)[:limit]
        return "\n".join(html_parts)[:limit]

    async def _fetch_metadata(self, access: str, message_id: str) -> dict:
        detail = await self._client().get_message(
            access_token=access, message_id=message_id, format="metadata")
        return self._normalize_metadata(detail)

    async def list_recent_messages(self, user_id, connection_id, *,
                                   max_results: int = 20,
                                   query: str | None = None) -> dict:
        """Bounded recent/search listing. Read-only; no confirmation needed."""
        self._require_configured()
        bound = max(1, min(int(max_results or 20), _MAX_LIST_RESULTS))
        if query is not None and len(str(query)) > 500:
            raise ValidationAppError("query must not exceed 500 characters.")
        await self._require_read_connection(user_id, connection_id)
        access = await self._resolve_access_token(user_id, connection_id)
        page = await self._client().list_messages(
            access_token=access, query=(query or None))
        ids = [str(m.get("id")) for m in page.items[:bound] if m.get("id")]
        messages = [await self._fetch_metadata(access, mid) for mid in ids]
        return {
            "messages": messages,
            "total": len(messages),
            "has_more": page.next_page_token is not None or len(page.items) > bound,
        }

    async def _require_read_connection(self, user_id, connection_id) -> None:
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Gmail connection is revoked.",
                                       code="CONNECTION_REVOKED")
            scopes = list(conn.granted_scopes or [])
            if SCOPE_GMAIL_READONLY not in scopes and SCOPE_GMAIL_MODIFY not in scopes:
                raise ConflictAppError(
                    "Gmail read scope is not granted for this connection.",
                    code="MISSING_SCOPE",
                )

    async def _require_write_connection(self, user_id, connection_id) -> None:
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Gmail connection is revoked.",
                                       code="CONNECTION_REVOKED")
            scopes = list(conn.granted_scopes or [])
            if not conn.write_enabled or SCOPE_GMAIL_MODIFY not in scopes:
                raise ConflictAppError(
                    "Gmail modify access (opt-in and granted gmail.modify scope) is not enabled.",
                    code="WRITE_NOT_ENABLED",
                )

    async def get_message(self, user_id, connection_id, message_id: str) -> dict:
        """One message with a bounded, decoded body (marked untrusted)."""
        self._require_configured()
        await self._require_read_connection(user_id, connection_id)
        access = await self._resolve_access_token(user_id, connection_id)
        detail = await self._client().get_message(
            access_token=access, message_id=message_id, format="full")
        payload = self._normalize_metadata(detail)
        payload["body_text"] = self._decode_part_text(
            detail.get("payload") or {}, limit=_MAX_MESSAGE_CHARS)
        payload["untrusted_content"] = True
        return payload

    async def get_thread(self, user_id, connection_id, thread_id: str, *,
                         max_messages: int = 20) -> dict:
        """Bounded thread read with decoded text bodies (untrusted)."""
        self._require_configured()
        await self._require_read_connection(user_id, connection_id)
        bound = max(1, min(int(max_messages or 20), _MAX_THREAD_MESSAGES))
        access = await self._resolve_access_token(user_id, connection_id)
        detail = await self._client().get_thread(
            access_token=access, thread_id=thread_id, format="full")
        raw_messages = list(detail.get("messages") or [])
        normalized: list[dict] = []
        for msg in raw_messages[:bound]:
            item = self._normalize_metadata(msg)
            item["body_text"] = self._decode_part_text(
                msg.get("payload") or {}, limit=max(500, _MAX_MESSAGE_CHARS // max(1, min(len(raw_messages), bound))))
            normalized.append(item)
        return {
            "thread_id": detail.get("id") or thread_id,
            "messages": normalized,
            "total": len(normalized),
            "truncated": len(raw_messages) > bound,
            "untrusted_content": True,
        }

    async def modify_message_labels(
        self,
        user_id,
        connection_id,
        message_id: str,
        *,
        add_label_ids: list[str] | None = None,
        remove_label_ids: list[str] | None = None,
    ) -> dict:
        """Apply/remove Gmail labels (mark read/unread, archive, etc.).

        Requires explicit write_enabled opt-in AND actual gmail.modify scope.
        Never grants or implies gmail.send.
        """
        self._require_configured()
        await self._require_write_connection(user_id, connection_id)
        add = [str(x).strip() for x in (add_label_ids or []) if str(x).strip()]
        rem = [str(x).strip() for x in (remove_label_ids or []) if str(x).strip()]
        if not add and not rem:
            raise ValidationAppError("At least one label to add or remove is required.")
        if len(add) > _MAX_LABELS_PER_MODIFY or len(rem) > _MAX_LABELS_PER_MODIFY:
            raise ValidationAppError(f"At most {_MAX_LABELS_PER_MODIFY} labels may be modified at once.")
        forbidden = (set(add) | set(rem)) & _FORBIDDEN_MODIFY_LABELS
        if forbidden:
            raise ValidationAppError(
                f"Modifying protected Gmail labels is not allowed: {sorted(forbidden)}."
            )
        access = await self._resolve_access_token(user_id, connection_id)
        updated = await self._client().modify_message(
            access_token=access,
            message_id=message_id,
            add_label_ids=add,
            remove_label_ids=rem,
        )
        label_ids = [str(x) for x in (updated.get("labelIds") or []) if x]
        return {
            "message_id": updated.get("id") or message_id,
            "thread_id": updated.get("threadId"),
            "label_ids": label_ids,
            "is_unread": "UNREAD" in label_ids,
        }

    async def disconnect(self, user_id, connection_id) -> dict:
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            if conn.status == "revoked":
                return _serialize_connection(conn)
            refresh_token = None
            if self._crypto is not None and conn.token_dek_ciphertext and conn.refresh_token_ciphertext:
                try:
                    refresh_token = self._decrypt(conn)[1]
                except TokenCryptoError:
                    refresh_token = None
        if refresh_token:
            try:
                await self._client().revoke_token(token=refresh_token)
            except GoogleApiError:
                pass  # best effort; local wipe below is authoritative
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            conn.status = "revoked"
            conn.access_token_ciphertext = None
            conn.refresh_token_ciphertext = None
            conn.token_dek_ciphertext = None
            conn.token_key_version = None
            conn.token_expires_at = None
            conn.write_enabled = False
            conn.revoked_at = _now()
            await session.commit()
            await session.refresh(conn)
            return _serialize_connection(conn)

    # -- token resolution -------------------------------------------------------
    async def _resolve_access_token(self, user_id, connection_id) -> str:
        if self._crypto is None:
            raise DependencyUnavailableError(
                "Token encryption is not configured (set HAMSAFAR_TOKEN_KEK).")
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Gmail connection is revoked.",
                                       code="CONNECTION_REVOKED")
            try:
                access, refresh = self._decrypt(conn)
            except TokenCryptoError as exc:
                raise DependencyUnavailableError(
                    "Stored Gmail credentials are unreadable; reconnect required.") from exc
            expires_at = _aware(conn.token_expires_at) if conn.token_expires_at else None
        if access and expires_at and expires_at > _now() + _TOKEN_SKEW:
            return access
        if not refresh:
            raise ConflictAppError("Gmail connection needs reauthorization.",
                                   code="REAUTHORIZATION_REQUIRED")
        try:
            fresh = await self._client().refresh_access_token(refresh_token=refresh)
        except GoogleApiError as exc:
            if exc.code == "invalid_grant":
                async with self._factory() as session:
                    conn = await gmail_repo.get_connection(session, user_id, connection_id)
                    if conn is not None and conn.status != "revoked":
                        conn.status = "expired"
                        await session.commit()
                raise ConflictAppError("Gmail connection needs reauthorization.",
                                       code="REAUTHORIZATION_REQUIRED") from exc
            raise
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Gmail connection is revoked.",
                                       code="CONNECTION_REVOKED")
            self._store_tokens(conn, fresh, requested_scopes=list(conn.granted_scopes or []))
            await session.commit()
        return fresh.access_token

    # -- durable incremental sync -------------------------------------------------
    async def _load_checkpoint(self, user_id, connection_id) -> str | None:
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            return conn.history_id if conn is not None else None

    async def _initial_sync(self, user_id, connection_id, access: str,
                            client, summary: dict) -> list[str]:
        """Bounded paginated enumeration; stores the current historyId as the
        durable cursor so the next run is incremental."""
        summary["mode"] = "initial"
        seen = 0
        candidate_ids: list[str] = []
        seen_ids: set[str] = set()
        page_token = None
        pages = 0
        try:
            while pages < _MAX_SYNC_PAGES:
                page = await client.list_messages(access_token=access, page_token=page_token)
                pages += 1
                seen += len(page.items)
                for item in page.items:
                    mid = item.get("id") if isinstance(item, dict) else None
                    if mid and mid not in seen_ids and len(candidate_ids) < _MAX_INTELLIGENCE_MESSAGES:
                        seen_ids.add(str(mid))
                        candidate_ids.append(str(mid))
                page_token = page.next_page_token
                if not page_token:
                    break
            profile = await client.get_profile(access_token=access)
        except GoogleApiError as exc:
            async with self._factory() as session:
                await gmail_repo.upsert_sync_state(
                    session, user_id, connection_id, _SYNC_PARTITION,
                    status="error", last_error_code=exc.code)
                await session.commit()
            summary.update(status="error", error_code=exc.code, pages=pages)
            return []
        checkpoint = str(profile.get("historyId") or "") or None
        # Persist the fully enumerated result + cursor in ONE transaction.
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Gmail connection is revoked.",
                                       code="CONNECTION_REVOKED")
            conn.history_id = checkpoint
            conn.last_synced_at = _now()
            conn.last_error_code = None
            await session.flush()
            await gmail_repo.upsert_sync_state(
                session, user_id, connection_id, _SYNC_PARTITION,
                status="synced", last_error_code=None, last_synced_at=_now())
            await session.commit()
        summary.update(messages_seen=seen, pages=pages, history_id=checkpoint, status="synced")
        return candidate_ids

    async def _incremental_sync(self, user_id, connection_id, access: str,
                                client, cursor: str, summary: dict) -> list[str]:
        """History API from the stored cursor; checkpoint advances only with
        the fully applied batch."""
        summary["mode"] = "incremental"
        seen = 0
        candidate_ids: list[str] = []
        seen_ids: set[str] = set()
        pages = 0
        next_history_id: str | None = None
        page_token = None
        try:
            while pages < _MAX_SYNC_PAGES:
                page = await client.list_history(
                    access_token=access, start_history_id=cursor, page_token=page_token)
                pages += 1
                for record in page.items:
                    msgs = record.get("messages") or []
                    added = [a.get("message") for a in (record.get("messagesAdded") or [])
                             if isinstance(a, dict) and isinstance(a.get("message"), dict)]
                    seen += len(msgs)
                    for m in (added or msgs):
                        mid = m.get("id") if isinstance(m, dict) else None
                        if mid and mid not in seen_ids and len(candidate_ids) < _MAX_INTELLIGENCE_MESSAGES:
                            seen_ids.add(str(mid))
                            candidate_ids.append(str(mid))
                if page.history_id:
                    next_history_id = page.history_id
                page_token = page.next_page_token
                if not page_token:
                    break
        except GoogleApiError as exc:
            if exc.code == "history_expired":
                # Controlled resync: drop the cursor; the next run enumerates.
                async with self._factory() as session:
                    conn = await gmail_repo.get_connection(session, user_id, connection_id)
                    if conn is not None and conn.status != "revoked":
                        conn.history_id = None
                        conn.last_error_code = "history_expired"
                        await session.flush()
                        await gmail_repo.upsert_sync_state(
                            session, user_id, connection_id, _SYNC_PARTITION,
                            status="needs_full_sync", last_error_code="history_expired")
                        await session.commit()
                summary.update(status="needs_full_sync", error_code="history_expired", pages=pages)
                return []
            async with self._factory() as session:
                await gmail_repo.upsert_sync_state(
                    session, user_id, connection_id, _SYNC_PARTITION,
                    status="error", last_error_code=exc.code)
                await session.commit()
            summary.update(status="error", error_code=exc.code, pages=pages)
            return []
        new_cursor = next_history_id or cursor
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Gmail connection is revoked.",
                                       code="CONNECTION_REVOKED")
            conn.history_id = new_cursor
            conn.last_synced_at = _now()
            conn.last_error_code = None
            await session.flush()
            await gmail_repo.upsert_sync_state(
                session, user_id, connection_id, _SYNC_PARTITION,
                status="synced", last_error_code=None, last_synced_at=_now())
            await session.commit()
        summary.update(messages_seen=seen, pages=pages, history_id=new_cursor, status="synced")
        return candidate_ids

    async def _run_intelligence_for_messages(
        self,
        user_id,
        connection_id: str,
        access: str,
        client,
        message_ids: list[str],
        *,
        extract_fn,
        to_proposal_items_fn,
        planner_service,
        summary: dict,
    ) -> None:
        """Fetch, deduplicate, and extract pending_approval Planner proposals.

        Uses the shared ``idempotency_records`` table for durable per-user,
        per-connection message deduplication (no raw email bodies stored).
        """
        dedup_scope = f"gmail.intelligence:{connection_id}"
        for message_id in message_ids:
            async with self._factory() as session:
                existing = (await session.execute(
                    select(IdempotencyRecord.id).where(
                        IdempotencyRecord.user_id == _uid(user_id),
                        IdempotencyRecord.operation_scope == dedup_scope,
                        IdempotencyRecord.idempotency_key == message_id,
                    ).limit(1)
                )).scalar_one_or_none()
            if existing is not None:
                summary["intelligence_skipped_dedup"] += 1
                continue
            try:
                detail = await client.get_message(
                    access_token=access, message_id=message_id, format="full"
                )
            except GoogleApiError as exc:
                summary["intelligence_errors"] += 1
                if exc.code in ("rate_limited", "unavailable"):
                    summary["error_code"] = exc.code
                    break
                continue
            norm = self._normalize_metadata(detail)
            message = {
                "id": norm.get("message_id") or message_id,
                "thread_id": norm.get("thread_id"),
                "subject": norm.get("subject"),
                "from": norm.get("from"),
                "date": norm.get("date"),
                "body_text": self._decode_part_text(
                    detail.get("payload") or {}, limit=_MAX_MESSAGE_CHARS
                ),
                "snippet": norm.get("snippet"),
            }
            candidates = list(extract_fn(message))
            raw_items = list(to_proposal_items_fn(candidates))
            # PlannerService persists proposals with item_type in ("task", "reminder").
            # Normalize extracted calendar_event/appointment candidates to task items
            # so they enter pending_approval cleanly without losing schedule fields.
            proposal_items: list[dict] = []
            for idx, item in enumerate(raw_items):
                if not isinstance(item, dict):
                    continue
                item_type = item.get("item_type")
                payload = dict(item.get("payload") or {})
                if item_type not in ("task", "reminder"):
                    item_type = "task"
                    payload.setdefault("kind", "calendar_event")
                    if "due_at" not in payload and payload.get("end_at"):
                        payload["due_at"] = payload["end_at"]
                    elif "due_at" not in payload and payload.get("start_at"):
                        payload["due_at"] = payload["start_at"]
                proposal_items.append({
                    **item,
                    "item_type": item_type,
                    "position": idx,
                    "payload": payload,
                })
            proposal_id = None
            if proposal_items and planner_service is not None:
                async def producer(_session, _items=proposal_items, _mid=message_id):
                    prop = await planner_service.create_proposal(
                        user_id=user_id,
                        summary=f"Email intelligence proposal ({_mid})",
                        items=_items,
                        expires_at=None,
                        status="pending_approval",
                    )
                    return 200, {"proposal_id": prop.get("id")}

                _, prop_res = await planner_service.run_idempotent(
                    user_id,
                    scope=f"gmail.extract_intelligence:{connection_id}",
                    key=f"{connection_id}:{message_id}",
                    request_obj={"connection_id": str(connection_id), "gmail_message_id": str(message_id)},
                    producer=producer,
                )
                proposal_id = prop_res.get("proposal_id")
                summary["proposals_created"] += 1

            # Persist minimal non-secret dedup marker (no email body retained).
            async with self._factory() as session:
                session.add(IdempotencyRecord(
                    id=uuid.uuid4(),
                    user_id=_uid(user_id),
                    operation_scope=dedup_scope,
                    idempotency_key=message_id,
                    request_hash=hashlib.sha256(f"{connection_id}:{message_id}".encode("utf-8")).hexdigest(),
                    status="completed",
                    response_reference={
                        "processed": True,
                        "candidates": len(candidates),
                        "proposal_id": proposal_id,
                    },
                    expires_at=_now() + _INTELLIGENCE_DEDUP_RETENTION,
                ))
                try:
                    await session.commit()
                    summary["intelligence_processed"] += 1
                except IntegrityError:
                    await session.rollback()
                    summary["intelligence_skipped_dedup"] += 1

    async def sync_connection(
        self,
        user_id,
        connection_id,
        *,
        run_intelligence: bool = False,
        extract_fn=None,
        to_proposal_items_fn=None,
        planner_service=None,
    ) -> dict:
        self._require_configured()
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Gmail connection is revoked.",
                                       code="CONNECTION_REVOKED")
        summary = {
            "mode": "initial",
            "messages_seen": 0,
            "pages": 0,
            "history_id": None,
            "status": "idle",
            "error_code": None,
            "intelligence_processed": 0,
            "intelligence_skipped_dedup": 0,
            "proposals_created": 0,
            "intelligence_errors": 0,
        }
        try:
            access = await self._resolve_access_token(user_id, connection_id)
        except ConflictAppError as exc:
            if exc.code == "REAUTHORIZATION_REQUIRED":
                summary.update(status="error", error_code="reauthorization_required")
                return summary
            raise
        client = self._client()
        cursor = await self._load_checkpoint(user_id, connection_id)
        if cursor is None:
            candidate_ids = await self._initial_sync(user_id, connection_id, access, client, summary)
        else:
            candidate_ids = await self._incremental_sync(user_id, connection_id, access, client, cursor, summary)
        if (
            run_intelligence
            and summary.get("status") == "synced"
            and candidate_ids
            and extract_fn is not None
            and to_proposal_items_fn is not None
        ):
            await self._run_intelligence_for_messages(
                user_id,
                str(connection_id),
                access,
                client,
                candidate_ids,
                extract_fn=extract_fn,
                to_proposal_items_fn=to_proposal_items_fn,
                planner_service=planner_service,
                summary=summary,
            )
        return summary

    # -- idempotency ------------------------------------------------------------
    async def run_idempotent(self, user_id, *, scope: str, key: str | None,
                             request_obj: dict, producer):
        """Delegate to the Phase 5 idempotency machinery (same
        idempotency_records store and replay/conflict semantics)."""
        from app.domains.planner.service import PlannerService
        return await PlannerService(self._factory).run_idempotent(
            user_id, scope=scope, key=key, request_obj=request_obj, producer=producer)
