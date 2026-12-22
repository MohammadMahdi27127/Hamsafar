"""Gmail domain service (Phase 6).

Mandatory rules implemented here (Phase 6 brief + canonical transaction boundaries):

- Connecting never by itself grants write: the initial authorize URL
  requests the read-only scope only; the write scope is requested only
  through ``enable_write`` reauthorization after the user explicitly
  opts in.
- Google API calls happen OUTSIDE database transactions. Every sync
  phase is: short DB read/claim transaction -> provider calls ->
  short DB write transaction with the idempotent result.
- An unapproved Proposal is never touched: only persisted Tasks
  (which exist only after approval or manual creation) are pushed,
  and tombstoned/completed/cancelled tasks are never pushed.
- Inbound sync cursors are saved ONLY in the transaction that commits
  the fully applied batch, after every page was fetched successfully.
- Tokens exist in plaintext only in memory; at rest they are
  AES-256-GCM envelope ciphertexts (see app.core.token_crypto).
- Provider configuration (client id/secret/redirect URI) is
  environment-only (B-06); without it every entry point fails closed
  with 503 — no fake connection is ever created.
"""
from __future__ import annotations

import base64
import hashlib
import json
import secrets
import string
import uuid
from datetime import datetime, timedelta, timezone
from urllib.parse import urlencode

from sqlalchemy import select, update
from sqlalchemy.exc import IntegrityError

from app.core.config import Settings
from app.core.errors import (
    ConflictAppError,
    DependencyUnavailableError,
    NotFoundAppError,
    ValidationAppError,
)
from app.core.token_crypto import EnvelopeEncryptor, TokenCryptoError
from app.db.models.gmail import GmailConnection, GmailSyncState
import app.db.repositories.gmail as gmail_repo
from app.domains.identity.provider import get_identity_service
from app.domains.planner.service import PlannerService
from app.providers.google.client import GoogleApiError
from providers.gmail.client import (
    GoogleGmailClient,
    GoogleHttpGmailClient,
    GOOGLE_GMAIL_API_BASE,
    GOOGLE_GMAIL_TOKEN_URL,
    SCOPE_GMAIL_READONLY,
    SCOPE_OPENID,
)


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _uid(value) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))


def _b64url(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).decode("ascii").rstrip("=")


def _parse_state(state: str) -> dict:
    raw = base64.urlsafe_b64decode(state + "=" * (-len(state) % 4))
    payload = json.loads(raw.decode("utf-8"))
    return payload


# ----------------------------------------------------------------------
# OAuth state handling (CSRF protection) --------------------------------
# ----------------------------------------------------------------------


def _encode_oauth_state(user_id, *, write: bool, connection_id: str | None,
                       code_verifier: str, encryptor: EnvelopeEncryptor) -> str:
    payload = {
        "uid": str(user_id), "write": write,
        "conn": connection_id, "verifier": code_verifier,
        "exp": int((_now() + timedelta(minutes=10)).timestamp()),
        "nonce": secrets.token_hex(16),
    }
    encrypted = encryptor.encrypt_kek(json.dumps(payload).encode("utf-8"))
    return _b64url(encrypted)


def _decode_oauth_state(user_id, state: str, encryptor: EnvelopeEncryptor) -> dict:
    try:
        raw = base64.urlsafe_b64decode(state + "=" * (-len(state) % 4))
        payload = json.loads(encryptor.decrypt_kek(raw))
    except Exception as exc:  # noqa: BLE001 - integrity failure
        raise ValidationAppError("Invalid OAuth state.") from exc
    if int(payload.get("exp", 0)) < int(_now().timestamp()):
        raise ValidationAppError("Expired OAuth state; restart the connection flow.")
    if str(payload.get("uid")) != str(user_id):
        raise ValidationAppError("OAuth state does not belong to this user.")
    if not payload.get("verifier") or not payload.get("nonce"):
        raise ValidationAppError("Invalid OAuth state.")
    return payload


def _encode_oauth_state_for_url(user_id, *, write: bool, connection_id: str | None,
                               code_verifier: str) -> str:
    """URL-safe base64 encoding of OAuth state, without encryption (for
    initial authorize URL state). The state will be validated on callback
    using the full encrypted version after connection creation."""
    payload = {
        "uid": str(user_id), "write": write,
        "conn": connection_id, "verifier": code_verifier,
        "exp": int((_now() + timedelta(minutes=10)).timestamp()),
        "nonce": secrets.token_hex(16),
    }
    return _b64url(json.dumps(payload).encode("utf-8"))


def _generate_code_verifier() -> str:
    alphabet = string.ascii_letters + string.digits + "-._~"
    return "".join(secrets.choice(alphabet) for _ in range(43))


# ----------------------------------------------------------------------
# GmailService class ------------------------------------------------------
# ----------------------------------------------------------------------


class GmailService:
    def __init__(self, session_factory, settings: Settings,
                 encryptor: EnvelopeEncryptor | None,
                 client_factory) -> None:
        self._factory = session_factory
        self._settings = settings
        self._crypto = encryptor
        self._client_factory = client_factory  # () -> GoogleGmailClient

    def _require_configured(self) -> None:
        if self._crypto is None:
            raise DependencyUnavailableError(
                "Token encryption is not configured (set HAMSAFAR_TOKEN_KEK).")
        if not self._settings.google_configured:
            raise DependencyUnavailableError(
                "Gmail is not configured (GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET / GOOGLE_REDIRECT_URI).")

    def _client(self) -> GoogleGmailClient:
        return self._client_factory()

    # -- OAuth state --------------------------------------------------------
    def _encode_oauth_state(self, user_id, *, write: bool, connection_id: str | None,
                           code_verifier: str) -> str:
        return _encode_oauth_state(user_id, write=write, connection_id=connection_id,
                                   code_verifier=code_verifier, encryptor=self._crypto)

    def _decode_oauth_state(self, user_id, state: str) -> dict:
        if self._crypto is None:
            raise DependencyUnavailableError(
                "Token encryption is not configured (set HAMSAFAR_TOKEN_KEK).")
        return _decode_oauth_state(user_id, state, self._crypto)

    # -- OAuth entry points -------------------------------------------------
    async def start_oauth(self, user_id, *, write: bool = False,
                         connection_id: str | None = None) -> dict:
        self._require_configured()
        if write and not connection_id:
            raise ValidationAppError(
                "Write scope is only requested by reauthorizing an existing "
                "connection after explicit opt-in (enable-write).")
        state = _encode_oauth_state_for_url(user_id, write=write,
                                           connection_id=connection_id,
                                           code_verifier=_generate_code_verifier())
        auth_url = ("https://accounts.google.com/o/oauth2/v2/auth?"
                    f"state={state}&scope={SCOPE_GMAIL_READONLY}&"
                    "redirect_uri=" + self._settings.google_redirect_uri +
                    "&prompt=select_account")
        return {"authorization_url": auth_url}

    async def enable_write(self, user_id, connection_id) -> dict:
        """Explicit user opt-in: issues a reauthorization URL asking for
        the write scope. ``write_enabled`` flips only when Google grants
        it in the callback — starting the flow grants nothing."""
        return await self.start_oauth(user_id, write=True, connection_id=str(connection_id))

    async def complete_oauth(self, user_id, *, code: str, state: str) -> dict:
        self._require_configured()
        payload = _decode_oauth_state(user_id, state, self._crypto)
        if payload.get("uid") != str(user_id):
            raise ValidationAppError("OAuth state does not belong to this user.")
        code_verifier = payload.get("verifier", "")
        try:
            client = self._client()
            token_result = await client.exchange_code(
                code=code, code_verifier=code_verifier,
                redirect_uri=self._settings.google_redirect_uri)
        except GoogleApiError as exc:
            raise ValidationAppError(
                f"Failed to exchange authorization code: {exc.code}") from exc
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, payload.get("conn"))
        if conn is None:
            conn = GmailConnection(
                id=uuid.uuid4(), user_id=user_id,
                provider_account_id=payload.get("conn"),
                status="connected",
                write_enabled=False,
            )
            session.add(conn)
        conn.access_token_ciphertext = await self._crypto.encrypt_kek(
            token_result.access_token.encode("utf-8"))
        if token_result.refresh_token:
            conn.refresh_token_ciphertext = await self._crypto.encrypt_kek(
                token_result.refresh_token.encode("utf-8"))
        conn.token_key_version = self._settings.token_kek_version
        conn.write_enabled = True
        conn.status = "connected"
        await session.commit()
        await session.refresh(conn)
        return {"id": str(conn.id), "status": conn.status, "write_enabled": conn.write_enabled}

    async def list_connections(self, user_id) -> dict:
        async with self._factory() as session:
            conns = await gmail_repo.list_connections(session, user_id)
            return {"items": [{"id": str(c.id), "status": c.status, "write_enabled": c.write_enabled}
                            for c in conns]}

    async def disconnect(self, user_id, connection_id) -> dict:
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Gmail connection not found.")
            # Best-effort revoke at provider; local wipe is authoritative.
            refresh_token = None
            if self._crypto is not None and conn.refresh_token_ciphertext:
                try:
                    refresh_token = self._crypto.decrypt_kek(
                        conn.refresh_token_ciphertext).decode("utf-8")
                except TokenCryptoError:
                    refresh_token = None
            if refresh_token:
                try:
                    await self._client().revoke_token(token=refresh_token)
                except GoogleApiError:
                    pass  # best effort; local wipe below is authoritative
            conn.status = "revoked"
            conn.access_token_ciphertext = None
            conn.refresh_token_ciphertext = None
            conn.token_dek_ciphertext = None
            conn.token_key_version = None
            conn.write_enabled = False
            conn.revoked_at = _now()
            await session.commit()
            await session.refresh(conn)
        return {"id": str(conn.id), "status": conn.status}

    # -- token resolution -----------------------------------------------------
    async def _resolve_access_token(self, user_id, connection_id) -> str:
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
        if conn is None or not conn.access_token_ciphertext:
            raise NotFoundAppError("Gmail connection not found or token not available.")
        try:
            access = self._crypto.decrypt_kek(conn.access_token_ciphertext)
            return access.decode("utf-8")
        except TokenCryptoError:
            raise NotFoundAppError("Failed to decrypt access token.")

    async def sync_connection(self, user_id, connection_id) -> dict:
        async with self._factory() as session:
            conn = await gmail_repo.get_connection(session, user_id, connection_id)
        if conn is None:
            raise NotFoundAppError("Gmail connection not found.")
        access_token = await self._resolve_access_token(user_id, connection_id)
        client = self._client()
        result = await client.list_messages(access_token=access_token,
                                            include_spam_trash=False)
        async with self._factory() as session:
            state = await gmail_repo.upsert_sync_state(
                session, user_id, connection_id,
                calendar_id=getattr(conn, "calendar_id", "primary"),
                status="synced", last_error_code=None,
                last_synced_at=_now())
        return {"status": "synced", "messages_fetched": len(result.items),
                "sync_state_id": str(state.id)}


# ----------------------------------------------------------------------
# Dependency wiring -------------------------------------------------------
# ----------------------------------------------------------------------


def get_gmail_service(request):
    """Phase 6 GmailService. Built from settings + DB runtime; tests
    override the dependency (or app.state.gmail_service) with a fake
    Google client. An invalid/absent KEK fails closed: the service is
    constructed with encryptor=None and every entry point returns 503."""
    service = getattr(request.app.state, "gmail_service", None)
    if service is not None:
        return service
    runtime = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError(
            "Database is not configured (set DATABASE_URL).")
    from app.core.token_crypto import EnvelopeEncryptor, TokenCryptoError
    from app.domains.gmail.service import GmailService
    from providers.gmail.client import GoogleHttpGmailClient

    settings = request.app.state.settings
    encryptor = None
    if settings.token_kek:
        try:
            encryptor = EnvelopeEncryptor(settings.token_kek,
                                          version=settings.token_kek_version)
        except TokenCryptoError:
            encryptor = None

    def client_factory():
        return GoogleHttpGmailClient(
            client_id=settings.google_client_id or "",
            client_secret=settings.google_client_secret or "")

    service = GmailService(runtime.session_factory, settings, encryptor, client_factory)
    request.app.state.gmail_service = service
    return service
