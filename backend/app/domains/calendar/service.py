"""Google Calendar service (Phase 6): OAuth, token custody, two-way sync.

Mandatory rules implemented here (Phase 6 brief + canonical Â§40
transaction boundaries):

- Connecting never by itself grants write: the initial authorize URL
  requests the read-only scope only; the write scope is requested only
  through ``enable_write`` reauthorization after the user explicitly
  opts in, and outbound writes additionally check
  ``connection.write_enabled`` + granted write scope on every run.
- Google API calls happen OUTSIDE database transactions. Every sync
  phase is: short DB read/claim transaction -> provider calls ->
  short DB write transaction with the idempotent result (canonical
  "Calendar sync" row, architecture Â§40).
- An unapproved Proposal is never touched: only persisted Tasks
  (which exist only after approval or manual creation) are pushed,
  and tombstoned/completed/cancelled tasks are never pushed.
- Inbound sync cursors (provider sync tokens) are saved ONLY in the
  same transaction that commits the fully applied batch, after every
  page was fetched successfully.
- External deletion never deletes a local Task: the record is marked
  ``deleted``/``external_deleted`` for an explicit user decision.
- Conflicts (ETag mismatch with local edits) are recorded, never
  silently overwritten; resolution is an explicit user action.
- Tokens exist in plaintext only in memory; at rest they are
  AES-256-GCM envelope ciphertexts (see app.core.token_crypto). Sync
  tokens are likewise encrypted in calendar_sync_state.

Provider configuration (client id/secret/redirect URI) is
environment-only (B-06); without it every entry point fails closed
with 503 â€” no fake connection is ever created.
"""
from __future__ import annotations

import base64
import hashlib
import json
import secrets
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
from app.db.models.calendar import CalendarConnection, CalendarSyncRecord, CalendarSyncState
from app.db.models.planner import IdempotencyRecord, Task
from app.db.models.task_recurrence_rules import TaskRecurrenceRule
from app.domains.planner.recurrence import normalize_exceptions, parse_rrule
from app.domains.calendar import repository as repo
from app.domains.planner.repository import append_change, get_task
from app.domains.planner.timeutil import require_timezone
from app.providers.google.client import (
    GOOGLE_AUTH_URL,
    SCOPE_EMAIL,
    SCOPE_OPENID,
    SCOPE_READONLY,
    SCOPE_WRITE,
    GoogleApiError,
    GoogleCalendarClient,
    TokenResult,
)

_EXT_PROP = "hamsafar_task_id"
_STATE_TTL = timedelta(minutes=10)
_STATE_CLAIM_SCOPE = "calendar.oauth.state"
_STATE_PROVIDER = "google_calendar"
_SYNC_CLAIM_STALE = timedelta(minutes=10)
_TOKEN_SKEW = timedelta(seconds=60)
_PUSHABLE_STATUSES = {"pending", "todo", "in_progress"}
_FULL_SYNC_WINDOW = timedelta(days=30)


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _uid(value) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))


def _b64url(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).decode("ascii").rstrip("=")


def _parse_dt(value: str | None) -> datetime | None:
    if not value:
        return None
    text = value.strip()
    if text.endswith("Z"):
        text = text[:-1] + "+00:00"
    parsed = datetime.fromisoformat(text)
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=timezone.utc)
    return parsed


def _aware(value: datetime) -> datetime:
    """SQLite returns naive datetimes in tests/dev; stored values are
    UTC by construction, so naive means UTC here (never for wire data)."""
    return value if value.tzinfo is not None else value.replace(tzinfo=timezone.utc)


def _task_snapshot(task: Task) -> dict:
    return {
        "title": task.title, "status": task.status, "version": task.version,
        "start_at": task.start_at.isoformat() if task.start_at else None,
        "due_at": task.due_at.isoformat() if task.due_at else None,
    }


def _event_fields(event: dict) -> dict | None:
    """Google event -> internal task fields. None if unschedulable."""
    start = event.get("start") or {}
    end = event.get("end") or {}
    tz_name = start.get("timeZone") or event.get("timeZone") or "UTC"
    try:
        tz_name = require_timezone(tz_name)
    except Exception:  # noqa: BLE001 - unknown provider tz falls back to UTC
        tz_name = "UTC"
    if start.get("dateTime"):
        start_at = _parse_dt(start["dateTime"])
        due_at = _parse_dt(end.get("dateTime")) or start_at
        all_day = False
    elif start.get("date"):
        start_at = _parse_dt(start["date"] + "T00:00:00+00:00")
        end_text = end.get("date")
        if not end_text or _parse_dt(end_text + "T00:00:00+00:00") <= start_at:
            end_text = (start_at.date() + timedelta(days=1)).isoformat()
        due_at = _parse_dt(end_text + "T00:00:00+00:00")
        all_day = True
    else:
        return None
    if start_at is None:
        return None
    return {
        "title": (event.get("summary") or "(untitled)").strip()[:240] or "(untitled)",
        "description": event.get("description"),
        "start_at": start_at, "due_at": due_at,
        "timezone": tz_name, "all_day": all_day,
    }


def _exdate_entries(task: Task, exceptions: list | None) -> tuple[list[str], int]:
    """Google EXDATE lines for Hamsafar recurrence exceptions.

    Every exception (cancel or reschedule) excludes the original
    occurrence from the Google series — never silently dropped. A
    rescheduled occurrence additionally needs a detached instance,
    which a single series event cannot carry; that limitation is made
    explicit via the returned reschedule count (surfaced in extended
    properties by [_event_body]) instead of pretending equivalence.
    """
    from zoneinfo import ZoneInfo

    entries: list[str] = []
    reschedules = 0
    if not exceptions:
        return entries, reschedules
    zone = ZoneInfo(task.timezone)
    for exc in exceptions:
        if not isinstance(exc, dict):
            continue
        original = _parse_dt(exc.get("starts_at"))
        if original is None:
            continue
        if exc.get("action") == "reschedule":
            reschedules += 1
        local = original.astimezone(zone)
        if task.all_day:
            entries.append(f"EXDATE;VALUE=DATE:{local.date():%Y%m%d}")
        else:
            entries.append(f"EXDATE;TZID={task.timezone}:{local:%Y%m%dT%H%M%S}")
    return entries, reschedules


def _event_body(task: Task, rrule: str | None = None,
                exceptions: list | None = None) -> dict:
    start_at = task.start_at or task.due_at
    due_at = task.due_at or task.start_at
    body: dict = {
        "summary": task.title,
        "description": task.description,
        "extendedProperties": {"private": {_EXT_PROP: str(task.id)}},
    }
    if task.all_day:
        start_date = start_at.date()
        end_date = due_at.date()
        if end_date <= start_date:
            end_date = start_date + timedelta(days=1)
        body["start"] = {"date": start_date.isoformat()}
        body["end"] = {"date": end_date.isoformat()}
    else:
        body["start"] = {"dateTime": start_at.isoformat(), "timeZone": task.timezone}
        body["end"] = {"dateTime": due_at.isoformat(), "timeZone": task.timezone}
    if rrule:
        recurrence_lines = [f"RRULE:{rrule.removeprefix('RRULE:')}"]
        exdates, reschedules = _exdate_entries(task, exceptions)
        recurrence_lines.extend(exdates)
        body["recurrence"] = recurrence_lines
        if reschedules:
            # Explicit, not silent: moved occurrences are excluded from
            # the series above but their detached Google instances are
            # not created by this mapping.
            body["extendedProperties"]["private"]["hamsafar_reschedules"] = str(reschedules)
    return body


def _serialize_connection(conn: CalendarConnection, *,
                          sync_state: CalendarSyncState | None = None) -> dict:
    """OPENAPI CalendarConnection shape (+ additive calendar_id /
    write_enabled / account_email / sync metadata / capabilities the
    client needs to drive selection, write opt-in, and status UI).
    Token material is never serialized."""
    scopes = list(conn.granted_scopes or [])
    can_read = conn.status == "connected" and (
        SCOPE_READONLY in scopes or SCOPE_WRITE in scopes
    )
    can_write = (
        conn.status == "connected"
        and bool(conn.write_enabled)
        and SCOPE_WRITE in scopes
    )
    return {
        "id": str(conn.id),
        "provider": conn.provider,
        "status": conn.status,
        "account_email": conn.account_email,
        "granted_scopes": scopes,
        "connected_at": conn.connected_at.isoformat() if conn.connected_at else None,
        "calendar_id": conn.calendar_id,
        "write_enabled": bool(conn.write_enabled),
        "sync_status": sync_state.status if sync_state is not None else "idle",
        "last_synced_at": (
            sync_state.last_synced_at.isoformat()
            if sync_state is not None and sync_state.last_synced_at
            else None
        ),
        "last_error_code": sync_state.last_error_code if sync_state is not None else None,
        "capabilities": {
            "read": can_read,
            "write": can_write,
        },
    }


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


def _serialize_record(record: CalendarSyncRecord) -> dict:
    return {
        "id": str(record.id),
        "task_id": str(record.task_id) if record.task_id else None,
        "remote_event_id": record.remote_event_id,
        "direction": record.direction,
        "status": record.status,
        "provider_version": record.provider_version,
        "error_code": record.error_code,
        "last_synced_at": record.last_synced_at.isoformat() if record.last_synced_at else None,
    }


def _conn_snapshot(conn):
    """Detached connection fields needed outside a transaction (ORM
    instances expire on commit; provider calls run between sessions)."""
    import types as _types
    return _types.SimpleNamespace(
        id=conn.id, token_dek_ciphertext=conn.token_dek_ciphertext,
        granted_scopes=list(conn.granted_scopes or []),
        write_enabled=bool(conn.write_enabled), calendar_id=conn.calendar_id)


def _task_ns(task):
    """Detached task fields for provider calls outside a transaction."""
    import types as _types
    return _types.SimpleNamespace(
        id=task.id, title=task.title, description=task.description,
        start_at=task.start_at, due_at=task.due_at, timezone=task.timezone,
        all_day=task.all_day, version=task.version)


class CalendarService:
    def __init__(self, session_factory, settings: Settings,
                 encryptor: EnvelopeEncryptor | None,
                 client_factory):
        self._factory = session_factory
        self._settings = settings
        self._crypto = encryptor
        self._client_factory = client_factory  # () -> GoogleCalendarClient

    # -- configuration guards -------------------------------------------------
    def _require_configured(self) -> None:
        if self._crypto is None:
            raise DependencyUnavailableError(
                "Token encryption is not configured (set HAMSAFAR_TOKEN_KEK).")
        if self._settings.google_client_id_malformed:
            raise DependencyUnavailableError(
                "GOOGLE_CLIENT_ID is malformed (must not contain angle brackets, quotes, or whitespace).")
        if not self._settings.calendar_configured:
            raise DependencyUnavailableError(
                "Google Calendar is not configured (GOOGLE_CLIENT_ID / "
                "GOOGLE_CLIENT_SECRET / GOOGLE_CALENDAR_REDIRECT_URI).")

    def _client(self) -> GoogleCalendarClient:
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
        user mismatch fails closed. (Stateless by design: Google codes
        are single-use, and replays cannot create a second connection â€”
        complete_oauth upserts by provider account.)"""
        payload = self.decode_callback_state(state)
        if user_id is not None and str(payload.get("uid")) != str(user_id):
            raise ValidationAppError("OAuth state does not belong to this user.")
        return payload

    def decode_callback_state(self, state: str) -> dict:
        """Decrypt/validate state WITHOUT a caller identity.

        Used by the backend-owned GET callback, where the browser holds no
        Bearer token: the user identity is recovered from the authenticated
        (AES-GCM) state itself. Provider binding prevents a Gmail state from
        being spent on the Calendar callback and vice versa.
        """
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
                conn = await repo.get_connection(session, user_id, connection_id)
                if conn is None:
                    raise NotFoundAppError("Calendar connection not found.")
                if expected_email is None and conn.account_email:
                    expected_email = conn.account_email.lower()
        code_verifier = secrets.token_urlsafe(48)
        challenge = _b64url(hashlib.sha256(code_verifier.encode("ascii")).digest())
        scope = SCOPE_WRITE if write else SCOPE_READONLY
        params = {
            "client_id": self._settings.google_client_id,
            "redirect_uri": self._settings.calendar_redirect_uri,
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
        return {"authorization_url": f"{GOOGLE_AUTH_URL}?{urlencode(params)}"}

    async def enable_write(self, user_id, connection_id) -> dict:
        """Explicit user opt-in: issues a reauthorization URL asking for
        the write scope. ``write_enabled`` flips only when Google grants
        it in the callback â€” starting the flow grants nothing."""
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Connection is revoked; reconnect first.",
                                       code="CONNECTION_REVOKED")
        return await self.start_oauth(user_id, write=True, connection_id=str(connection_id))

    def _store_tokens(self, conn: CalendarConnection, tokens: TokenResult,
                      *, requested_scopes: list[str]) -> None:
        """Encrypt (or re-encrypt) token fields on ``conn`` in place."""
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

    def _decrypt(self, conn: CalendarConnection) -> tuple[str | None, str | None]:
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
        authenticated, single-use, provider-bound state, not a Bearer token.

        Returns a connection dict; raises ValidationAppError for replay,
        tamper, cross-provider, cross-user or expired state.
        """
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
                redirect_uri=self._settings.calendar_redirect_uri)
        except GoogleApiError as exc:
            if exc.code == "invalid_grant":
                raise ValidationAppError(
                    "Authorization code exchange failed; restart the connection flow.") from exc
            raise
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
        granted_write = SCOPE_WRITE in (tokens.scopes or [])
        requested = [SCOPE_OPENID, SCOPE_EMAIL, SCOPE_WRITE if payload.get("write") else SCOPE_READONLY]
        async with self._factory() as session:
            conn = None
            if payload.get("conn"):
                conn = await repo.get_connection(session, user_id, payload["conn"])
                if conn is None:
                    raise NotFoundAppError("Calendar connection not found.")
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
                conn = await repo.find_connection_by_account(session, user_id, str(account_id))
            if conn is None:
                conn = CalendarConnection(
                    user_id=_uid(user_id), provider="google",
                    provider_account_id=str(account_id) if account_id else None,
                    account_email=verified_email,
                    status="connected", granted_scopes=[],
                    connected_at=_now())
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
            granted_write = SCOPE_WRITE in (conn.granted_scopes or [])
            conn.write_enabled = bool(
                granted_write and (prior_write_enabled or bool(payload.get("write"))))
            await session.commit()
            await session.refresh(conn)
            serialized = _serialize_connection(conn)
            if account_mismatch:
                serialized["account_mismatch"] = True
                serialized["expected_email"] = expected_email
            return serialized

    async def list_connections(self, user_id) -> dict:
        async with self._factory() as session:
            conns = await repo.list_connections(session, user_id)
            items = []
            for c in conns:
                sync_state = None
                if c.calendar_id:
                    sync_state = (await session.execute(
                        select(CalendarSyncState).where(
                            CalendarSyncState.user_id == _uid(user_id),
                            CalendarSyncState.connection_id == c.id,
                            CalendarSyncState.calendar_id == c.calendar_id,
                        )
                    )).scalar_one_or_none()
                items.append(_serialize_connection(c, sync_state=sync_state))
            return {"items": items}

    async def assert_connection(self, user_id, connection_id) -> None:
        """Ownership guard used by the durable-sync endpoint before a job
        is enqueued (no provider call, no state change)."""
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Calendar connection is revoked.",
                                       code="CONNECTION_REVOKED")

    async def disconnect(self, user_id, connection_id) -> dict:
        """Revoke at the provider (best effort) and wipe local token
        material. Local wipe always happens: a network failure must not
        leave usable tokens behind."""
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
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
            conn = await repo.get_connection(session, user_id, connection_id)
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
        """Return a usable access token, refreshing outside any DB
        transaction when expiry is near. invalid_grant marks the
        connection ``expired`` (reauthorization required)."""
        if self._crypto is None:
            raise DependencyUnavailableError(
                "Token encryption is not configured (set HAMSAFAR_TOKEN_KEK).")
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Calendar connection is revoked.",
                                       code="CONNECTION_REVOKED")
            try:
                access, refresh = self._decrypt(conn)
            except TokenCryptoError as exc:
                raise DependencyUnavailableError(
                    "Stored calendar credentials are unreadable; reconnect required.") from exc
            expires_at = _aware(conn.token_expires_at) if conn.token_expires_at else None
        if access and expires_at and expires_at > _now() + _TOKEN_SKEW:
            return access
        if not refresh:
            raise ConflictAppError("Calendar connection needs reauthorization.",
                                   code="REAUTHORIZATION_REQUIRED")
        try:
            fresh = await self._client().refresh_access_token(refresh_token=refresh)
        except GoogleApiError as exc:
            if exc.code == "invalid_grant":
                async with self._factory() as session:
                    conn = await repo.get_connection(session, user_id, connection_id)
                    if conn is not None and conn.status != "revoked":
                        conn.status = "expired"
                        await session.commit()
                raise ConflictAppError("Calendar connection needs reauthorization.",
                                       code="REAUTHORIZATION_REQUIRED") from exc
            raise
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Calendar connection is revoked.",
                                       code="CONNECTION_REVOKED")
            self._store_tokens(conn, fresh, requested_scopes=list(conn.granted_scopes or []))
            await session.commit()
        return fresh.access_token

    async def _selected_calendar(self, user_id, connection_id, access_token: str) -> str:
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Calendar connection is revoked.",
                                       code="CONNECTION_REVOKED")
            selected = conn.calendar_id
        if selected:
            return selected
        calendars = await self._client().list_calendars(access_token=access_token)
        primary = next((c for c in calendars if c.get("primary")), calendars[0] if calendars else None)
        if primary is None:
            raise ConflictAppError("No Google calendar is available for this account.",
                                   code="NO_CALENDAR")
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Calendar connection is revoked.",
                                       code="CONNECTION_REVOKED")
            conn.calendar_id = primary["id"]
            await repo.ensure_sync_state(session, user_id, connection_id, primary["id"])
            await session.commit()
        return primary["id"]

    # -- calendar selection -------------------------------------------------------
    async def list_calendars(self, user_id, connection_id) -> dict:
        access = await self._resolve_access_token(user_id, connection_id)
        calendars = await self._client().list_calendars(access_token=access)
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            selected = conn.calendar_id if conn else None
        return {"items": [
            {"id": c["id"], "summary": c.get("summary"),
             "primary": bool(c.get("primary")),
             "selected": c["id"] == selected}
            for c in calendars]}

    async def select_calendar(self, user_id, connection_id, calendar_id: str) -> dict:
        access = await self._resolve_access_token(user_id, connection_id)
        calendars = await self._client().list_calendars(access_token=access)
        if calendar_id not in {c["id"] for c in calendars}:
            raise ValidationAppError("Unknown calendar_id for this connection.",
                                     details=[{"field": "calendar_id", "type": "not_found"}])
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Calendar connection is revoked.",
                                       code="CONNECTION_REVOKED")
            conn.calendar_id = calendar_id
            await repo.ensure_sync_state(session, user_id, connection_id, calendar_id)
            await session.commit()
            await session.refresh(conn)
            return _serialize_connection(conn)

    async def list_records(self, user_id, connection_id, *, status: str | None = None) -> dict:
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            records = await repo.list_records(session, user_id, connection_id, status=status)
            return {"items": [_serialize_record(r) for r in records]}

    # -- inbound sync ---------------------------------------------------------------
    async def _inbound_phase(self, user_id, conn, access: str,
                             calendar_id: str, summary: dict) -> None:
        client = self._client()
        async with self._factory() as session:
            state = await repo.ensure_sync_state(session, user_id, conn.id, calendar_id)
            await session.commit()
            sync_token = None
            if state.sync_token_ciphertext and conn.token_dek_ciphertext:
                try:
                    dek = self._crypto.unwrap_dek(conn.token_dek_ciphertext)
                    sync_token = self._crypto.decrypt_with_dek(dek, state.sync_token_ciphertext)
                except TokenCryptoError:
                    sync_token = None
        events: list[dict] = []
        next_sync_token: str | None = None
        try:
            page_token = None
            first = True
            while True:
                page = await client.list_events(
                    access_token=access, calendar_id=calendar_id,
                    sync_token=sync_token if first else None,
                    page_token=page_token,
                    time_min=None if (sync_token or page_token) else (_now() - _FULL_SYNC_WINDOW).isoformat())
                events.extend(page.items)
                summary["inbound_pages"] += 1
                first = False
                if page.next_sync_token:
                    next_sync_token = page.next_sync_token
                page_token = page.next_page_token
                if not page_token:
                    break
        except GoogleApiError as exc:
            if exc.code == "sync_token_invalid":
                # Provider expired the cursor: full resync next run.
                async with self._factory() as session:
                    state = await repo.ensure_sync_state(session, user_id, conn.id, calendar_id)
                    state.sync_token_ciphertext = None
                    state.status = "needs_full_sync"
                    state.last_error_code = "sync_token_invalid"
                    await session.commit()
                raise
            async with self._factory() as session:
                state = await repo.ensure_sync_state(session, user_id, conn.id, calendar_id)
                state.status = "error"
                state.last_error_code = exc.code
                await session.commit()
            raise
        # Apply the complete batch + save cursor in ONE transaction: the
        # cursor becomes visible only with the fully committed batch.
        dek = self._crypto.unwrap_dek(conn.token_dek_ciphertext)
        async with self._factory() as session:
            live_conn = await repo.get_connection(session, user_id, conn.id)
            if live_conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            if live_conn.status == "revoked":
                raise ConflictAppError("Calendar connection is revoked.",
                                       code="CONNECTION_REVOKED")
            for event in events:
                await self._apply_inbound_event(session, user_id, conn, calendar_id, event, summary)
            state = await repo.ensure_sync_state(session, user_id, conn.id, calendar_id)
            state.sync_token_ciphertext = (
                self._crypto.encrypt_with_dek(dek, next_sync_token) if next_sync_token else None)
            state.last_synced_at = _now()
            state.status = "running"
            state.last_error_code = None
            await session.commit()

    @staticmethod
    def _inbound_exdates(raw_list: list, tz_name: str) -> list[str]:
        """EXDATE lines -> UTC RFC3339 strings for normalize_exceptions.

        Supports VALUE=DATE (all-day, midnight in the event timezone),
        TZID=... local times, and UTC (Z) times. Unparseable entries are
        skipped rather than crashing the batch (the rule itself is
        still applied; only that exclusion is lost, and callers treat a
        non-empty result mismatch as a recurrence conflict).
        """
        from zoneinfo import ZoneInfo

        out: list[str] = []
        zone = ZoneInfo(tz_name)
        for raw in raw_list:
            text = str(raw).strip()
            if not text.upper().startswith("EXDATE"):
                continue
            head, _, values = text.partition(":")
            if not values:
                continue
            params = head.upper()
            for value in values.split(","):
                value = value.strip()
                if not value:
                    continue
                try:
                    if "VALUE=DATE" in params and "T" not in value:
                        local = datetime.strptime(value, "%Y%m%d").replace(tzinfo=zone)
                    elif value.endswith("Z"):
                        local = datetime.strptime(value, "%Y%m%dT%H%M%SZ").replace(tzinfo=timezone.utc)
                    else:
                        local = datetime.strptime(value, "%Y%m%dT%H%M%S").replace(tzinfo=zone)
                except ValueError:
                    continue
                out.append(local.astimezone(timezone.utc).isoformat().replace("+00:00", "Z"))
        return out

    async def _apply_inbound_recurrence(self, session, user_id, task, event,
                                        record, summary: dict) -> None:
        raw_list = event.get("recurrence") or []
        if not isinstance(raw_list, list) or not raw_list:
            return
        raw = next((str(r) for r in raw_list if str(r).upper().startswith(("RRULE:", "FREQ="))), None)
        if raw is None:
            return
        try:
            parsed = parse_rrule(raw, task.timezone)
        except ValidationAppError:
            record.error_code = "unsupported_recurrence"
            summary["recurrence_unsupported"] = summary.get("recurrence_unsupported", 0) + 1
            return
        existing = (await session.execute(select(TaskRecurrenceRule).where(
            TaskRecurrenceRule.user_id == _uid(user_id),
            TaskRecurrenceRule.task_id == task.id))).scalar_one_or_none()
        exdate_starts = self._inbound_exdates(raw_list, task.timezone)
        if existing is not None:
            try:
                existing_parsed = parse_rrule(existing.rrule, existing.timezone)
            except ValidationAppError:
                existing_parsed = None
            existing_starts = {
                str(e.get("starts_at")) for e in (existing.exceptions or []) if isinstance(e, dict)
            }
            if (existing_parsed is None or existing_parsed.canonical != parsed.canonical
                    or set(exdate_starts) != existing_starts):
                record.error_code = "recurrence_conflict"
                summary["recurrence_conflicts"] = summary.get("recurrence_conflicts", 0) + 1
            return
        starts_at = task.start_at or task.due_at
        if starts_at is None:
            record.error_code = "unsupported_recurrence"
            summary["recurrence_unsupported"] = summary.get("recurrence_unsupported", 0) + 1
            return
        rule_id = uuid.uuid4()
        rule = TaskRecurrenceRule(
            id=rule_id,
            user_id=_uid(user_id), task_id=task.id, rrule=parsed.canonical,
            timezone=task.timezone, starts_at=starts_at, ends_at=None,
            exceptions=normalize_exceptions(rule_id, exdate_starts, task.timezone)
            if exdate_starts else [], version=1)
        session.add(rule)
        await session.flush()
        summary["recurrence_created"] = summary.get("recurrence_created", 0) + 1

    async def _apply_inbound_event(self, session, user_id, conn, calendar_id,
                                   event: dict, summary: dict) -> None:
        remote_id = event.get("id")
        if not remote_id:
            return
        etag = event.get("etag")
        record = await repo.get_record_by_remote(session, user_id, conn.id, remote_id)
        ext_task_id = ((event.get("extendedProperties") or {}).get("private") or {}).get(_EXT_PROP)
        task = None
        if record is not None and record.task_id:
            task = await get_task(session, user_id, record.task_id, include_deleted=True)
        elif ext_task_id:
            task = await get_task(session, user_id, ext_task_id, include_deleted=True)
            if task is not None and record is None:
                record = await repo.get_record_by_task(session, user_id, conn.id, task.id)

        if event.get("status") == "cancelled":
            if record is not None:
                # External deletion: explicit state, local Task untouched.
                record.status = "deleted"
                record.direction = "from_google"
                record.error_code = "external_deleted"
                record.provider_version = etag or record.provider_version
                record.last_synced_at = _now()
                summary["external_deletions"] += 1
            return

        fields = _event_fields(event)
        if fields is None:
            return  # unschedulable remote event; ignored, never crashes the batch
        if task is None:
            task = Task(
                user_id=_uid(user_id), title=fields["title"],
                description=fields["description"], status="pending",
                start_at=fields["start_at"], due_at=fields["due_at"],
                timezone=fields["timezone"], all_day=fields["all_day"],
                source_type="calendar",
                source_reference={"google_event_id": remote_id, "calendar_id": calendar_id})
            session.add(task)
            await session.flush()
            await append_change(session, user_id=user_id, entity_type="task",
                                entity_id=task.id, entity_version=task.version,
                                operation="upsert", payload=_task_snapshot(task))
            if record is None:
                record = CalendarSyncRecord(
                    user_id=_uid(user_id), connection_id=conn.id, task_id=task.id,
                    remote_event_id=remote_id, direction="from_google",
                    status="synced", provider_version=etag,
                    local_version_at_sync=task.version, last_synced_at=_now())
                session.add(record)
            else:
                record.task_id = task.id
                record.remote_event_id = remote_id
                record.status = "synced"
                record.provider_version = etag
                record.local_version_at_sync = task.version
                record.direction = "from_google"
                record.error_code = None
                record.last_synced_at = _now()
            await self._apply_inbound_recurrence(
                session, user_id, task, event, record, summary)
            summary["inbound_created"] += 1
            return

        if task.deleted_at is not None:
            return  # local tombstone wins inbound; never resurrect silently
        if record is not None and record.remote_event_id == remote_id and record.status == "conflict":
            return  # awaiting explicit user resolution; do not re-apply
        local_changed = (record is not None and record.local_version_at_sync is not None
                         and task.version != record.local_version_at_sync)
        remote_changed = record is not None and record.provider_version != etag
        if local_changed and remote_changed:
            record.status = "conflict"
            record.error_code = "etag_conflict"
            record.last_synced_at = _now()
            summary["conflicts"] += 1
            return
        if local_changed and not remote_changed:
            return  # echo of our own push / no remote movement
        task.title = fields["title"]
        task.description = fields["description"]
        task.start_at = fields["start_at"]
        task.due_at = fields["due_at"]
        task.timezone = fields["timezone"]
        task.all_day = fields["all_day"]
        task.version += 1
        task.updated_at = _now()
        await session.flush()
        await append_change(session, user_id=user_id, entity_type="task",
                            entity_id=task.id, entity_version=task.version,
                            operation="upsert", payload=_task_snapshot(task))
        if record is None:
            record = CalendarSyncRecord(
                user_id=_uid(user_id), connection_id=conn.id, task_id=task.id,
                remote_event_id=remote_id, direction="from_google",
                status="synced", provider_version=etag,
                local_version_at_sync=task.version, last_synced_at=_now())
            session.add(record)
        else:
            record.remote_event_id = remote_id
            record.status = "synced"
            record.provider_version = etag
            record.local_version_at_sync = task.version
            if record.direction == "to_google":
                record.direction = "bidirectional"
            record.error_code = None
            record.last_synced_at = _now()
        await self._apply_inbound_recurrence(session, user_id, task, event, record, summary)
        summary["inbound_updated"] += 1

    # -- outbound sync ----------------------------------------------------------------
    async def _push_one(self, access: str, calendar_id: str, task: Task,
                        record: CalendarSyncRecord | None,
                        rrule: str | None = None,
                        exceptions: list | None = None) -> tuple[str, str | None]:
        """Provider calls for one task (outside any transaction).
        Returns (remote_event_id, new_etag). Duplicate-safe: before a
        create, an existing event carrying our task id in its private
        extended properties is adopted instead of duplicated."""
        client = self._client()
        body = _event_body(task, rrule, exceptions)
        if record is not None and record.remote_event_id:
            updated = await client.update_event(
                access_token=access, calendar_id=calendar_id,
                event_id=record.remote_event_id, etag=record.provider_version, body=body)
            return str(updated.get("id") or record.remote_event_id), updated.get("etag")
        found = await client.list_events(
            access_token=access, calendar_id=calendar_id,
            private_extended_property=f"{_EXT_PROP}={task.id}")
        existing = next((e for e in found.items
                         if e.get("status") != "cancelled" and e.get("id")), None)
        if existing is not None:
            updated = await client.update_event(
                access_token=access, calendar_id=calendar_id,
                event_id=str(existing["id"]), etag=existing.get("etag"), body=body)
            return str(updated.get("id") or existing["id"]), updated.get("etag")
        created = await client.create_event(access_token=access, calendar_id=calendar_id, body=body)
        return str(created["id"]), created.get("etag")

    # -- sync orchestration ------------------------------------------------------------
    async def run_idempotent(self, user_id, *, scope: str, key: str | None,
                             request_obj: dict, producer):
        """Delegate to the Phase 5 idempotency machinery (same
        idempotency_records store and replay/conflict semantics)."""
        from app.domains.planner.service import PlannerService
        return await PlannerService(self._factory).run_idempotent(
            user_id, scope=scope, key=key, request_obj=request_obj, producer=producer)

    async def _claim_sync(self, user_id, connection_id, calendar_id: str) -> None:
        async with self._factory() as session:
            state = await repo.ensure_sync_state(session, user_id, connection_id, calendar_id)
            await session.commit()
            expected_status = state.status
            now = _now()
            if expected_status == "running" and _aware(state.updated_at) > now - _SYNC_CLAIM_STALE:
                raise ConflictAppError("Calendar sync is already running for this calendar.",
                                       code="SYNC_IN_PROGRESS")
            result = await session.execute(
                update(CalendarSyncState).where(
                    CalendarSyncState.id == state.id,
                    CalendarSyncState.status == expected_status,
                ).values(status="running", last_error_code=None, updated_at=now)
            )
            await session.commit()
            if result.rowcount != 1:
                raise ConflictAppError("Calendar sync is already running for this calendar.",
                                       code="SYNC_IN_PROGRESS")

    async def _release_sync(self, user_id, conn_id, calendar_id: str) -> None:
        async with self._factory() as session:
            result = await session.execute(
                update(CalendarSyncState).where(
                    CalendarSyncState.user_id == _uid(user_id),
                    CalendarSyncState.connection_id == conn_id,
                    CalendarSyncState.calendar_id == calendar_id,
                    CalendarSyncState.status == "running",
                ).values(status="idle")
            )
            await session.commit()

    async def sync_connection(self, user_id, connection_id) -> dict:
        self._require_configured()
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Calendar connection is revoked.",
                                       code="CONNECTION_REVOKED")
            conn_snapshot = _conn_snapshot(conn)
            await session.commit()
        summary = {
            "inbound_created": 0, "inbound_updated": 0, "inbound_pages": 0,
            "external_deletions": 0, "conflicts": 0,
            "pushed": 0, "failed": 0, "skipped_unchanged": 0,
            "write_blocked": False, "status": "idle", "error_code": None,
        }
        try:
            access = await self._resolve_access_token(user_id, connection_id)
        except ConflictAppError as exc:
            if exc.code == "REAUTHORIZATION_REQUIRED":
                summary["status"] = "error"
                summary["error_code"] = "reauthorization_required"
                return summary
            raise
        calendar_id = await self._selected_calendar(user_id, connection_id, access)
        await self._claim_sync(user_id, connection_id, calendar_id)
        try:
            async with self._factory() as session:
                conn = await repo.get_connection(session, user_id, connection_id)
                if conn is None:
                    raise NotFoundAppError("Calendar connection not found.")
                if conn.status == "revoked":
                    raise ConflictAppError("Calendar connection is revoked.",
                                           code="CONNECTION_REVOKED")
                conn_snapshot = _conn_snapshot(conn)
            try:
                await self._inbound_phase(user_id, conn_snapshot, access, calendar_id, summary)
            except GoogleApiError as exc:
                summary["status"] = "error"
                summary["error_code"] = exc.code
                return summary
            await self._outbound_phase_impl(user_id, conn_snapshot, access, calendar_id, summary)
            summary["status"] = "idle"
            return summary
        finally:
            await self._release_sync(user_id, conn_snapshot.id, calendar_id)

    async def _outbound_phase_impl(self, user_id, conn, access: str,
                                   calendar_id: str, summary: dict) -> None:
        granted = list(conn.granted_scopes or [])
        if not conn.write_enabled or SCOPE_WRITE not in granted:
            summary["write_blocked"] = True
            return
        client = self._client()
        # Local deletions -> remote deletions (explicit record state).
        async with self._factory() as session:
            result = await session.execute(select(CalendarSyncRecord).where(
                CalendarSyncRecord.user_id == _uid(user_id),
                CalendarSyncRecord.connection_id == conn.id,
                CalendarSyncRecord.remote_event_id.is_not(None),
                CalendarSyncRecord.status != "deleted"))
            records = list(result.scalars().all())
            deletions = []
            for record in records:
                task = await get_task(session, user_id, record.task_id, include_deleted=True) \
                    if record.task_id else None
                if task is not None and task.deleted_at is not None:
                    deletions.append((record.id, record.remote_event_id, record.provider_version))
        for record_id, remote_id, etag in deletions:
            try:
                await client.delete_event(access_token=access, calendar_id=calendar_id,
                                          event_id=remote_id, etag=etag)
            except GoogleApiError:
                continue  # remains for the next retry round
            async with self._factory() as session:
                record = await repo.get_record(session, user_id, conn.id, record_id)
                if record is not None:
                    record.status = "deleted"
                    record.error_code = "local_deleted"
                    record.last_synced_at = _now()
                    await session.commit()
            summary["pushed"] += 1

        # Pushable tasks snapshot.
        async with self._factory() as session:
            result = await session.execute(select(Task).where(
                Task.user_id == _uid(user_id)).order_by(Task.created_at))
            tasks = list(result.scalars().all())
            work = []
            for task in tasks:
                if task.deleted_at is not None or task.status not in _PUSHABLE_STATUSES:
                    continue
                record = await repo.get_record_by_task(session, user_id, conn.id, task.id)
                if record is not None and record.status == "conflict":
                    continue
                if record is not None and record.status == "deleted":
                    # External deletion awaiting the user's decision (or
                    # already deleted remotely): never resurrect silently.
                    summary["skipped_deleted_record"] = summary.get("skipped_deleted_record", 0) + 1
                    continue
                if (record is not None and record.status == "synced"
                        and record.remote_event_id
                        and record.local_version_at_sync == task.version):
                    summary["skipped_unchanged"] += 1
                    continue
                recurrence = (await session.execute(select(TaskRecurrenceRule).where(
                    TaskRecurrenceRule.user_id == _uid(user_id),
                    TaskRecurrenceRule.task_id == task.id))).scalar_one_or_none()
                work.append((task.id, task.start_at is None and task.due_at is None,
                             recurrence.rrule if recurrence is not None else None,
                             list(recurrence.exceptions or []) if recurrence is not None else None))
        for task_id, unschedulable, rrule, exceptions in work:
            if unschedulable:
                async with self._factory() as session:
                    record = await repo.get_record_by_task(session, user_id, conn.id, task_id)
                    if record is None:
                        record = CalendarSyncRecord(
                            user_id=_uid(user_id), connection_id=conn.id, task_id=task_id,
                            direction="to_google", status="failed",
                            error_code="missing_schedule")
                        session.add(record)
                    else:
                        record.status = "failed"
                        record.error_code = "missing_schedule"
                    await session.commit()
                summary["failed"] += 1
                continue
            # Claim: pending record with the local version snapshot.
            async with self._factory() as session:
                live_conn = await repo.get_connection(session, user_id, conn.id)
                if live_conn is None:
                    raise NotFoundAppError("Calendar connection not found.")
                if live_conn.status == "revoked":
                    raise ConflictAppError("Calendar connection is revoked.",
                                           code="CONNECTION_REVOKED")
                task = await get_task(session, user_id, task_id)
                if task is None:
                    continue
                record = await repo.get_record_by_task(session, user_id, conn.id, task_id)
                if record is None:
                    record = CalendarSyncRecord(
                        user_id=_uid(user_id), connection_id=conn.id, task_id=task.id,
                        direction="to_google", status="pending",
                        local_version_at_sync=task.version)
                    session.add(record)
                else:
                    record.status = "pending"
                    record.local_version_at_sync = task.version
                    record.error_code = None
                await session.commit()
                task_snapshot = _task_ns(task)
                record_remote = record.remote_event_id
                record_etag = record.provider_version
            try:
                remote_id, new_etag = await self._push_one(
                    access, calendar_id, task_snapshot,
                    _RecordShim(remote_id=record_remote, etag=record_etag), rrule=rrule,
                    exceptions=exceptions)
            except GoogleApiError as exc:
                async with self._factory() as session:
                    record = await repo.get_record_by_task(session, user_id, conn.id, task_id)
                    if record is not None:
                        if exc.code == "etag_conflict":
                            record.status = "conflict"
                        else:
                            record.status = "failed"
                        record.error_code = exc.code
                        await session.commit()
                if exc.code == "etag_conflict":
                    summary["conflicts"] += 1
                else:
                    summary["failed"] += 1
                continue
            async with self._factory() as session:
                record = await repo.get_record_by_task(session, user_id, conn.id, task_id)
                if record is None:
                    continue
                task = await get_task(session, user_id, task_id)
                record.remote_event_id = remote_id
                record.provider_version = new_etag
                # If the task moved while the provider call ran, the next
                # round will push again; keep the claim-time version.
                record.local_version_at_sync = task.version if task else record.local_version_at_sync
                record.status = "synced"
                record.error_code = None
                record.last_synced_at = _now()
                if record.direction == "from_google":
                    record.direction = "bidirectional"
                await session.commit()
            summary["pushed"] += 1
    # -- conflict / deletion resolution ---------------------------------------------------
    async def _fetch_remote_event(self, access: str, calendar_id: str,
                                  remote_id: str | None, task_id) -> dict:
        client = self._client()
        if task_id:
            page = await client.list_events(
                access_token=access, calendar_id=calendar_id,
                private_extended_property=f"{_EXT_PROP}={task_id}")
            hit = next((e for e in page.items if e.get("id") == remote_id), None)
            if hit is not None:
                return hit
        page_token = None
        while True:
            page = await client.list_events(
                access_token=access, calendar_id=calendar_id, page_token=page_token,
                time_min=(_now() - timedelta(days=366)).isoformat())
            hit = next((e for e in page.items if e.get("id") == remote_id), None)
            if hit is not None:
                return hit
            page_token = page.next_page_token
            if not page_token:
                raise NotFoundAppError("Remote calendar event not found.")

    async def resolve_record(self, user_id, connection_id, record_id, action: str) -> dict:
        if action not in {"keep_local", "keep_remote", "delete_local", "keep_deleted"}:
            raise ValidationAppError("Unknown resolution action.",
                                     details=[{"field": "action", "type": "invalid"}])
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            record = await repo.get_record(session, user_id, connection_id, record_id)
            if record is None:
                raise NotFoundAppError("Sync record not found.")
            record_snapshot = (record.id, record.task_id, record.remote_event_id,
                               record.provider_version, record.status, record.error_code)
            conn_snapshot = _conn_snapshot(conn)
        if action == "keep_deleted":
            async with self._factory() as session:
                record = await repo.get_record(session, user_id, connection_id, record_id)
                record.error_code = None  # user acknowledged the external deletion
                await session.commit()
                return _serialize_record(record)
        access = await self._resolve_access_token(user_id, connection_id)
        calendar_id = await self._selected_calendar(user_id, connection_id, access)
        rec_id, task_id, remote_id, etag, _status, _err = record_snapshot

        if action == "delete_local":
            if remote_id and conn_snapshot.write_enabled:
                try:
                    await self._client().delete_event(
                        access_token=access, calendar_id=calendar_id,
                        event_id=remote_id, etag=etag)
                except GoogleApiError as exc:
                    if exc.code != "not_found":
                        raise
            async with self._factory() as session:
                record = await repo.get_record(session, user_id, connection_id, rec_id)
                if task_id:
                    task = await get_task(session, user_id, task_id, include_deleted=True)
                    if task is not None and task.deleted_at is None:
                        task.deleted_at = _now()
                        task.version += 1
                        task.updated_at = _now()
                        await session.flush()
                        await append_change(session, user_id=user_id, entity_type="task",
                                            entity_id=task.id, entity_version=task.version,
                                            operation="delete", payload=_task_snapshot(task))
                record.status = "deleted"
                record.error_code = "local_deleted_acknowledged"
                record.last_synced_at = _now()
                await session.commit()
                return _serialize_record(record)

        if action == "keep_local":
            if not conn_snapshot.write_enabled or SCOPE_WRITE not in list(conn_snapshot.granted_scopes or []):
                raise ConflictAppError(
                    "Write synchronization is not enabled for this connection.",
                    code="WRITE_NOT_ENABLED")
            async with self._factory() as session:
                task = await get_task(session, user_id, task_id) if task_id else None
                if task is None:
                    raise NotFoundAppError("Linked task not found.")
                task_snapshot = _task_ns(task)
                rule = (await session.execute(select(TaskRecurrenceRule).where(
                    TaskRecurrenceRule.user_id == _uid(user_id),
                    TaskRecurrenceRule.task_id == task.id))).scalar_one_or_none()
                rrule = rule.rrule if rule is not None else None
                rule_exceptions = list(rule.exceptions or []) if rule is not None else None
            if remote_id:
                # keep_local is an explicit user decision to win: push
                # against the CURRENT remote ETag, not the stale one
                # captured when the conflict was detected.
                fresh = await self._fetch_remote_event(access, calendar_id, remote_id, task_id)
                etag = fresh.get("etag") or etag
            new_remote, new_etag = await self._push_one(
                access, calendar_id, task_snapshot,
                _RecordShim(remote_id=remote_id, etag=etag), rrule=rrule,
                exceptions=rule_exceptions)
            async with self._factory() as session:
                record = await repo.get_record(session, user_id, connection_id, rec_id)
                record.remote_event_id = new_remote
                record.provider_version = new_etag
                record.local_version_at_sync = task_snapshot.version
                record.status = "synced"
                record.error_code = None
                record.last_synced_at = _now()
                await session.commit()
                return _serialize_record(record)

        # keep_remote
        event = await self._fetch_remote_event(access, calendar_id, remote_id, task_id)
        fields = _event_fields(event)
        if fields is None:
            raise ConflictAppError("Remote event has no usable schedule.",
                                   code="REMOTE_EVENT_UNSCHEDULABLE")
        async with self._factory() as session:
            task = await get_task(session, user_id, task_id, include_deleted=True) if task_id else None
            if task is None:
                raise NotFoundAppError("Linked task not found.")
            task.title = fields["title"]
            task.description = fields["description"]
            task.start_at = fields["start_at"]
            task.due_at = fields["due_at"]
            task.timezone = fields["timezone"]
            task.all_day = fields["all_day"]
            task.deleted_at = None
            task.version += 1
            task.updated_at = _now()
            await session.flush()
            await append_change(session, user_id=user_id, entity_type="task",
                                entity_id=task.id, entity_version=task.version,
                                operation="upsert", payload=_task_snapshot(task))
            record = await repo.get_record(session, user_id, connection_id, rec_id)
            record.provider_version = event.get("etag") or record.provider_version
            record.local_version_at_sync = task.version
            record.status = "synced"
            record.error_code = None
            record.last_synced_at = _now()
            await session.commit()
            return _serialize_record(record)

    # -------------------------------------------------------------------------
    # New AI tool methods (calendar_tools.py executors call these)
    # -------------------------------------------------------------------------

    async def _require_write_connection(self, user_id, connection_id) -> None:
        async with self._factory() as session:
            conn = await repo.get_connection(session, user_id, connection_id)
            if conn is None:
                raise NotFoundAppError("Calendar connection not found.")
            if conn.status == "revoked":
                raise ConflictAppError("Calendar connection is revoked.",
                                       code="CONNECTION_REVOKED")
            scopes = list(conn.granted_scopes or [])
            if not conn.write_enabled or SCOPE_WRITE not in scopes:
                raise ConflictAppError(
                    "Write access is not enabled for this connection.",
                    code="WRITE_NOT_ENABLED",
                )

    async def resolve_active_connection_id(self, user_id, connection_id: str | None = None) -> str:
        """Return an explicit connection_id or auto-discover the user's single
        active connected Google Calendar connection."""
        if connection_id:
            return str(connection_id)
        result = await self.list_connections(user_id)
        connected = [c for c in result.get("items", []) if c.get("status") == "connected"]
        if not connected:
            raise ConflictAppError(
                "No active Google Calendar connection found for this user.",
                code="CALENDAR_NOT_CONNECTED",
            )
        if len(connected) > 1:
            raise ConflictAppError(
                "Multiple Google Calendar connections found; specify connection_id.",
                code="AMBIGUOUS_CONNECTION",
            )
        return str(connected[0]["id"])

    async def get_connection_status(self, user_id) -> dict:
        """Return connection metadata without any token material."""
        result = await self.list_connections(user_id)
        items = result.get("items", [])
        connected = next((c for c in items if c.get("status") == "connected"), None)
        last_synced = None
        if connected is not None:
            async with self._factory() as session:
                state = (await session.execute(
                    select(CalendarSyncState).where(
                        CalendarSyncState.user_id == _uid(user_id),
                        CalendarSyncState.connection_id == _uid(connected["id"]),
                    ).order_by(CalendarSyncState.updated_at.desc())
                )).scalars().first()
                if state is not None and state.last_synced_at is not None:
                    last_synced = state.last_synced_at.isoformat()
        if connected:
            scopes = list(connected.get("granted_scopes") or [])
            return {
                "connected": True,
                "connection": connected,
                "capabilities": {
                    "read": (SCOPE_READONLY in scopes or SCOPE_WRITE in scopes),
                    "write": bool(connected.get("write_enabled") and SCOPE_WRITE in scopes),
                },
                "granted_scopes": scopes,
                "last_synced": last_synced,
            }
        elif items:
            return {
                "connected": False,
                "connection": items[0],
                "capabilities": {"read": False, "write": False},
                "granted_scopes": items[0].get("granted_scopes", []),
                "last_synced": last_synced,
            }
        return {
            "connected": False,
            "connection": None,
            "capabilities": {"read": False, "write": False},
            "granted_scopes": [],
            "last_synced": last_synced,
        }

    async def get_events(self, user_id, connection_id: str, *,
                         time_min: str, time_max: str, timezone: str,
                         calendar_id: str | None = None,
                         page_token: str | None = None,
                         max_results: int = 50,
                         search_query: str | None = None) -> dict:
        """Read Google Calendar events for the authenticated user.

        Enforces:
        - max_results <= 250 (Google Calendar API limit).
        - time_max > time_min.
        - Maximum query range of 366 days.
        - Valid IANA timezone.
        """
        from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

        # Validate timezone
        try:
            ZoneInfo(timezone)
        except (ZoneInfoNotFoundError, KeyError) as exc:
            raise ValidationAppError(
                f"Invalid IANA timezone: {timezone!r}",
                details=[{"field": "timezone", "type": "INVALID_TIMEZONE"}],
            ) from exc

        # Clamp/validate max_results
        if max_results > 250:
            raise ValidationAppError(
                "max_results must not exceed 250 (Google Calendar API limit).",
                details=[{"field": "max_results", "type": "INVALID_VALUE"}],
            )
        if max_results < 1:
            max_results = 1

        # Parse and validate time range
        t_min = _parse_dt(time_min)
        t_max = _parse_dt(time_max)
        if t_min is None or t_max is None:
            raise ValidationAppError(
                "time_min and time_max must be RFC3339 strings.",
                details=[{"field": "time_min", "type": "INVALID_TIME_RANGE"}],
            )
        if t_max <= t_min:
            raise ValidationAppError(
                "time_max must be after time_min.",
                details=[{"field": "time_max", "type": "INVALID_TIME_RANGE"}],
            )
        if (t_max - t_min).days > 366:
            raise ValidationAppError(
                "Time range must not exceed 366 days.",
                details=[{"field": "time_max", "type": "INVALID_TIME_RANGE"}],
            )

        access = await self._resolve_access_token(user_id, connection_id)
        cal_id = calendar_id or await self._selected_calendar(user_id, connection_id, access)

        client = self._client()
        page = await client.get_events(
            access_token=access,
            calendar_id=cal_id,
            time_min=time_min,
            time_max=time_max,
            page_token=page_token,
            max_results=max_results,
            search_query=search_query,
        )

        def _normalize(event: dict) -> dict:
            start = event.get("start") or {}
            end = event.get("end") or {}
            all_day = bool(start.get("date") and not start.get("dateTime"))
            return {
                "event_id": event.get("id"),
                "etag": event.get("etag"),
                "summary": event.get("summary"),
                "description": event.get("description"),
                "location": event.get("location"),
                "start": start.get("dateTime") or start.get("date"),
                "end": end.get("dateTime") or end.get("date"),
                "timezone": start.get("timeZone") or timezone,
                "all_day": all_day,
                "status": event.get("status"),
                "recurrence": event.get("recurrence"),
                "recurring_event_id": event.get("recurringEventId"),
            }

        events = [_normalize(e) for e in page.items]
        return {
            "events": events,
            "total": len(events),
            "has_more": page.next_page_token is not None,
            "next_page_token": page.next_page_token,
        }

    async def get_events_for_range(self, user_id, connection_id: str, *,
                                    range_name: str, timezone: str) -> dict:
        """Resolve a named relative date range and call get_events.

        Supported ranges: today, tomorrow, this_week, next_week, this_month.
        Uses ``zoneinfo.ZoneInfo(timezone)`` to compute actual boundaries.
        """
        from datetime import date
        from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

        try:
            tz = ZoneInfo(timezone)
        except (ZoneInfoNotFoundError, KeyError) as exc:
            raise ValidationAppError(
                f"Invalid IANA timezone: {timezone!r}",
                details=[{"field": "timezone", "type": "INVALID_TIMEZONE"}],
            ) from exc

        today_local = _now().astimezone(tz).date()

        if range_name == "today":
            start_date = today_local
            end_date = today_local + timedelta(days=1)
        elif range_name == "tomorrow":
            start_date = today_local + timedelta(days=1)
            end_date = today_local + timedelta(days=2)
        elif range_name == "this_week":
            # Monday-based week
            start_date = today_local - timedelta(days=today_local.weekday())
            end_date = start_date + timedelta(days=7)
        elif range_name == "next_week":
            start_of_this = today_local - timedelta(days=today_local.weekday())
            start_date = start_of_this + timedelta(days=7)
            end_date = start_date + timedelta(days=7)
        elif range_name == "this_month":
            start_date = today_local.replace(day=1)
            # First day of next month
            if today_local.month == 12:
                end_date = date(today_local.year + 1, 1, 1)
            else:
                end_date = date(today_local.year, today_local.month + 1, 1)
        else:
            raise ValidationAppError(
                f"Unknown range name: {range_name!r}. "
                "Supported: today, tomorrow, this_week, next_week, this_month.",
                details=[{"field": "range", "type": "INVALID_VALUE"}],
            )

        # Convert to UTC ISO 8601 strings
        from datetime import datetime as _dt, timezone as _timezone
        time_min = _dt(start_date.year, start_date.month, start_date.day,
                        tzinfo=tz).astimezone(_timezone.utc).isoformat()
        time_max = _dt(end_date.year, end_date.month, end_date.day,
                        tzinfo=tz).astimezone(_timezone.utc).isoformat()

        return await self.get_events(
            user_id, connection_id,
            time_min=time_min, time_max=time_max, timezone=timezone,
        )

    async def search_events(self, user_id, connection_id: str, *,
                             query: str, timezone: str,
                             time_min: str | None = None,
                             time_max: str | None = None,
                             max_results: int = 25) -> dict:
        """Search Google Calendar events by query string."""
        if not query or not query.strip():
            raise ValidationAppError(
                "query must not be empty.",
                details=[{"field": "query", "type": "INVALID_VALUE"}],
            )
        if len(query) > 500:
            raise ValidationAppError(
                "query must not exceed 500 characters.",
                details=[{"field": "query", "type": "INVALID_VALUE"}],
            )
        # Default to a 90-day window centred around now when no range given
        if not time_min:
            time_min = (_now() - timedelta(days=30)).isoformat()
        if not time_max:
            time_max = (_now() + timedelta(days=60)).isoformat()

        return await self.get_events(
            user_id, connection_id,
            time_min=time_min, time_max=time_max, timezone=timezone,
            max_results=min(max_results, 100),
            search_query=query,
        )

    async def get_free_busy(self, user_id, connection_id: str, *,
                             time_min: str, time_max: str, timezone: str,
                             calendar_ids: list[str] | None = None) -> dict:
        """Query the Google FreeBusy API and return busy/free intervals.

        Validates the range, rejects a provider error per calendar instead
        of reporting a false "free", and merges overlapping busy intervals
        across calendars so free windows are computed on an aware,
        non-overlapping timeline.
        """
        from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

        try:
            ZoneInfo(timezone)
        except (ZoneInfoNotFoundError, KeyError) as exc:
            raise ValidationAppError(
                f"Invalid IANA timezone: {timezone!r}",
                details=[{"field": "timezone", "type": "INVALID_TIMEZONE"}],
            ) from exc

        t_min = _parse_dt(time_min)
        t_max = _parse_dt(time_max)
        if t_min is None or t_max is None:
            raise ValidationAppError(
                "time_min and time_max must be RFC3339 strings.",
                details=[{"field": "time_min", "type": "INVALID_TIME_RANGE"}],
            )
        if t_max <= t_min:
            raise ValidationAppError(
                "time_max must be after time_min.",
                details=[{"field": "time_max", "type": "INVALID_TIME_RANGE"}],
            )
        if (t_max - t_min).days > 366:
            raise ValidationAppError(
                "Time range must not exceed 366 days.",
                details=[{"field": "time_max", "type": "INVALID_TIME_RANGE"}],
            )

        access = await self._resolve_access_token(user_id, connection_id)
        if not calendar_ids:
            cal_id = await self._selected_calendar(user_id, connection_id, access)
            calendar_ids = [cal_id]
        if len(calendar_ids) > 50:
            raise ValidationAppError(
                "At most 50 calendars may be queried at once.",
                details=[{"field": "calendar_ids", "type": "INVALID_VALUE"}],
            )

        raw = await self._client().get_free_busy(
            access_token=access,
            time_min=time_min,
            time_max=time_max,
            calendar_ids=calendar_ids,
        )

        errors: dict[str, list] = {}
        per_calendar: dict[str, list] = {}
        intervals: list[tuple[datetime, datetime]] = []
        for cal_id, cal_data in (raw or {}).items():
            if not isinstance(cal_data, dict):
                continue
            cal_errors = cal_data.get("errors")
            if cal_errors:
                errors[cal_id] = [dict(e) if isinstance(e, dict) else {"error": str(e)}
                                  for e in cal_errors]
                continue
            busy_list: list[dict] = []
            for interval in (cal_data.get("busy") or []):
                start = _parse_dt(interval.get("start"))
                end = _parse_dt(interval.get("end"))
                if start is None or end is None or end <= start:
                    continue
                entry = {"start": interval.get("start"), "end": interval.get("end"),
                         "calendar_id": cal_id}
                busy_list.append({"start": interval.get("start"), "end": interval.get("end")})
                intervals.append((start, end))
            per_calendar[cal_id] = busy_list

        # Provider returned an error for at least one requested calendar:
        # never report availability as if the timeline were complete.
        if errors:
            return {
                "time_min": time_min,
                "time_max": time_max,
                "timezone": timezone,
                "calendars_checked": list(per_calendar.keys()),
                "busy": [],
                "free_windows": [],
                "per_calendar": per_calendar,
                "errors": errors,
                "complete": False,
            }

        # Merge overlapping/adjacent intervals across calendars.
        intervals.sort(key=lambda pair: pair[0])
        merged: list[list[datetime]] = []
        for start, end in intervals:
            if merged and start <= merged[-1][1]:
                if end > merged[-1][1]:
                    merged[-1][1] = end
            else:
                merged.append([start, end])

        busy = [{"start": s.isoformat(), "end": e.isoformat()} for s, e in merged]
        free_windows: list[dict] = []
        cursor = t_min
        for start, end in merged:
            if start > cursor:
                free_windows.append({"start": cursor.isoformat(), "end": start.isoformat()})
            if end > cursor:
                cursor = end
        if cursor < t_max:
            free_windows.append({"start": cursor.isoformat(), "end": t_max.isoformat()})

        return {
            "time_min": time_min,
            "time_max": time_max,
            "timezone": timezone,
            "calendars_checked": list(per_calendar.keys()),
            "busy": busy,
            "free_windows": free_windows,
            "per_calendar": per_calendar,
            "errors": {},
            "complete": True,
        }

    async def create_event(self, user_id, connection_id: str, *,
                            summary: str, start: str, end: str, timezone: str,
                            description: str | None = None,
                            location: str | None = None,
                            all_day: bool = False,
                            calendar_id: str | None = None) -> dict:
        """Create a Google Calendar event.

        Verifies write_enabled, validates start < end and timezone.
        """
        from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

        # Validate timezone
        try:
            ZoneInfo(timezone)
        except (ZoneInfoNotFoundError, KeyError) as exc:
            raise ValidationAppError(
                f"Invalid IANA timezone: {timezone!r}",
                details=[{"field": "timezone", "type": "INVALID_TIMEZONE"}],
            ) from exc

        # Validate summary length
        if len(summary) > 240:
            raise ValidationAppError(
                "summary must not exceed 240 characters.",
                details=[{"field": "summary", "type": "INVALID_VALUE"}],
            )

        # Check write opt-in AND actual granted write scope.
        await self._require_write_connection(user_id, connection_id)

        # Validate start/end order (and that timestamps actually parse).
        if all_day:
            from datetime import date as _date
            try:
                start_date = _date.fromisoformat(str(start))
                end_date = _date.fromisoformat(str(end))
            except ValueError as exc:
                raise ValidationAppError(
                    "all-day start/end must be YYYY-MM-DD dates.",
                    details=[{"field": "start", "type": "INVALID_DATE"}],
                ) from exc
            if end_date <= start_date:
                raise ValidationAppError(
                    "all-day end date must be after the start date.",
                    details=[{"field": "end", "type": "INVALID_TIME_RANGE"}],
                )
        else:
            t_start = _parse_dt(start)
            t_end = _parse_dt(end)
            if t_start is None or t_end is None:
                raise ValidationAppError(
                    "start and end must be RFC3339 strings.",
                    details=[{"field": "start", "type": "INVALID_TIME_RANGE"}],
                )
            if t_end <= t_start:
                raise ValidationAppError(
                    "end must be after start.",
                    details=[{"field": "end", "type": "INVALID_TIME_RANGE"}],
                )

        access = await self._resolve_access_token(user_id, connection_id)
        cal_id = calendar_id or await self._selected_calendar(user_id, connection_id, access)

        # Build event body
        if all_day:
            body: dict = {
                "summary": summary,
                "start": {"date": start},
                "end": {"date": end},
            }
        else:
            body = {
                "summary": summary,
                "start": {"dateTime": start, "timeZone": timezone},
                "end": {"dateTime": end, "timeZone": timezone},
            }
        if description is not None:
            body["description"] = description
        if location is not None:
            body["location"] = location

        result = await self._client().create_event(
            access_token=access, calendar_id=cal_id, body=body
        )
        return {
            "provider_event_id": result.get("id"),
            "etag": result.get("etag"),
            "summary": result.get("summary"),
            "start": (result.get("start") or {}).get("dateTime") or (result.get("start") or {}).get("date"),
            "end": (result.get("end") or {}).get("dateTime") or (result.get("end") or {}).get("date"),
            "calendar_id": cal_id,
            "html_link": result.get("htmlLink"),
        }

    async def patch_event(self, user_id, connection_id: str, *,
                          event_id: str, patch_fields: dict,
                          calendar_id: str | None = None,
                          etag: str | None = None) -> dict:
        """Partial update: only fields in patch_fields are modified.

        Implementation:
        1. Fetches the current event from Google API (GET).
        2. Applies patch_fields over the fetched event.
        3. Builds PATCH body with only the modified fields.
        4. Calls client.patch_event() with If-Match etag.
        5. On 412 ETag conflict, returns error_code="ETAG_CONFLICT".
        """
        # Check write opt-in AND actual granted write scope.
        await self._require_write_connection(user_id, connection_id)

        access = await self._resolve_access_token(user_id, connection_id)
        cal_id = calendar_id or await self._selected_calendar(user_id, connection_id, access)

        # A PATCH must actually change at least one field.
        if not patch_fields:
            raise ValidationAppError(
                "At least one field must be provided to update.",
                details=[{"field": "patch_fields", "type": "empty"}],
            )

        # Validate the timezone if supplied.
        tz = patch_fields.get("timezone")
        if tz is not None:
            from zoneinfo import ZoneInfo, ZoneInfoNotFoundError
            try:
                ZoneInfo(str(tz))
            except (ZoneInfoNotFoundError, KeyError) as exc:
                raise ValidationAppError(
                    f"Invalid IANA timezone: {tz!r}",
                    details=[{"field": "timezone", "type": "INVALID_TIMEZONE"}],
                ) from exc

        # Validate start/end whenever either is supplied. Without a timezone
        # in the patch the values must still be valid RFC3339 themselves.
        for field in ("start", "end"):
            if field in patch_fields and _parse_dt(patch_fields.get(field)) is None:
                raise ValidationAppError(
                    f"{field} must be an RFC3339 string.",
                    details=[{"field": field, "type": "INVALID_TIME_RANGE"}],
                )
        if "start" in patch_fields and "end" in patch_fields:
            t_start = _parse_dt(patch_fields["start"])
            t_end = _parse_dt(patch_fields["end"])
            if t_start is not None and t_end is not None and t_end <= t_start:
                raise ValidationAppError(
                    "end must be after start.",
                    details=[{"field": "end", "type": "INVALID_TIME_RANGE"}],
                )

        # Build PATCH body from only the fields in patch_fields
        patch_body: dict = {}
        if "summary" in patch_fields:
            patch_body["summary"] = patch_fields["summary"]
        if "description" in patch_fields:
            patch_body["description"] = patch_fields["description"]
        if "location" in patch_fields:
            patch_body["location"] = patch_fields["location"]

        # Handle time fields — build start/end sub-dicts only if changed
        if "start" in patch_fields:
            start_val = patch_fields["start"]
            if tz:
                patch_body["start"] = {"dateTime": start_val, "timeZone": tz}
            else:
                patch_body["start"] = {"dateTime": start_val}
        if "end" in patch_fields:
            end_val = patch_fields["end"]
            if tz:
                patch_body["end"] = {"dateTime": end_val, "timeZone": tz}
            else:
                patch_body["end"] = {"dateTime": end_val}

        try:
            result = await self._client().patch_event(
                access_token=access,
                calendar_id=cal_id,
                event_id=event_id,
                etag=etag,
                body=patch_body,
            )
        except GoogleApiError as exc:
            if exc.code == "not_found":
                return {
                    "error_code": "EVENT_NOT_FOUND",
                    "message": "The event was not found (it may have been deleted).",
                    "event_id": event_id,
                }
            if exc.code == "etag_conflict":
                return {
                    "error_code": "ETAG_CONFLICT",
                    "message": "The event was modified by another client. "
                               "Fetch the latest etag and retry.",
                    "event_id": event_id,
                }
            raise

        return {
            "provider_event_id": result.get("id"),
            "etag": result.get("etag"),
            "summary": result.get("summary"),
            "start": (result.get("start") or {}).get("dateTime") or (result.get("start") or {}).get("date"),
            "end": (result.get("end") or {}).get("dateTime") or (result.get("end") or {}).get("date"),
            "calendar_id": cal_id,
        }

    async def delete_event(self, user_id, connection_id: str, *,
                           event_id: str,
                           calendar_id: str | None = None,
                           etag: str | None = None) -> dict:
        """Delete a Google Calendar event.

        Uses If-Match when etag is provided.
        Returns structured errors for 412 (ETAG_CONFLICT) and 404 (EVENT_NOT_FOUND).
        """
        # Check write opt-in AND actual granted write scope.
        await self._require_write_connection(user_id, connection_id)

        access = await self._resolve_access_token(user_id, connection_id)
        cal_id = calendar_id or await self._selected_calendar(user_id, connection_id, access)

        try:
            await self._client().delete_event(
                access_token=access,
                calendar_id=cal_id,
                event_id=event_id,
                etag=etag,
            )
        except GoogleApiError as exc:
            if exc.code == "etag_conflict":
                return {
                    "error_code": "ETAG_CONFLICT",
                    "message": "The event was modified by another client. "
                               "Fetch the latest etag and retry.",
                    "event_id": event_id,
                }
            if exc.code == "not_found":
                return {
                    "error_code": "EVENT_NOT_FOUND",
                    "message": "The event was not found (may already be deleted).",
                    "event_id": event_id,
                }
            raise

        return {"status": "deleted", "event_id": event_id, "calendar_id": cal_id}

    async def move_event(self, user_id, connection_id: str, *,
                          event_id: str, new_start: str, new_end: str, timezone: str,
                          calendar_id: str | None = None,
                          etag: str | None = None) -> dict:
        """Move event to a new time slot.

        Validates new_start < new_end, then delegates to patch_event with
        only start/end/timezone.
        """
        from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

        try:
            ZoneInfo(timezone)
        except (ZoneInfoNotFoundError, KeyError) as exc:
            raise ValidationAppError(
                f"Invalid IANA timezone: {timezone!r}",
                details=[{"field": "timezone", "type": "INVALID_TIMEZONE"}],
            ) from exc

        t_start = _parse_dt(new_start)
        t_end = _parse_dt(new_end)
        if t_start is None or t_end is None:
            raise ValidationAppError(
                "new_start and new_end must be RFC3339 strings.",
                details=[{"field": "new_start", "type": "INVALID_TIME_RANGE"}],
            )
        if t_end <= t_start:
            raise ValidationAppError(
                "new_end must be after new_start.",
                details=[{"field": "new_end", "type": "INVALID_TIME_RANGE"}],
            )

        patch_fields = {
            "start": new_start,
            "end": new_end,
            "timezone": timezone,
        }
        return await self.patch_event(
            user_id, connection_id,
            event_id=event_id,
            patch_fields=patch_fields,
            calendar_id=calendar_id,
            etag=etag,
        )

    async def sync_approved_plan(self, user_id, connection_id: str,
                                  proposal_id: str) -> dict:
        """Write approved Planner tasks to Google Calendar.

        - Verifies the proposal belongs to user_id.
        - Verifies proposal.status == "approved".
        - Verifies write_enabled.
        - Skips already-synced tasks (idempotent per task).
        - Creates CalendarSyncRecord for each pushed task.
        - Returns summary: total, pushed, skipped, errors.
        """
        # Check write opt-in AND actual granted write scope.
        await self._require_write_connection(user_id, connection_id)

        # Load the proposal and verify ownership / status
        async with self._factory() as session:
            from app.db.models.planner import PlanningProposal
            proposal = (await session.execute(
                select(PlanningProposal).where(
                    PlanningProposal.id == _uid(proposal_id),
                    PlanningProposal.user_id == _uid(user_id),
                )
            )).scalar_one_or_none()
            if proposal is None:
                raise NotFoundAppError("Planning proposal not found.")
            if proposal.status != "approved":
                raise ValidationAppError(
                    f"Proposal must be in 'approved' status to sync to calendar "
                    f"(current status: {proposal.status!r}).",
                    details=[{"field": "proposal_id", "type": "INVALID_VALUE"}],
                )
            # Find tasks created from this proposal
            tasks_result = await session.execute(
                select(Task).where(
                    Task.user_id == _uid(user_id),
                    Task.source_type == "agent_proposal",
                ).order_by(Task.created_at, Task.id)
            )
            all_proposal_tasks = tasks_result.scalars().all()
            task_ids = [
                t.id for t in all_proposal_tasks
                if isinstance(t.source_reference, dict)
                and t.source_reference.get("proposal_id") == str(_uid(proposal_id))
            ]

        access = await self._resolve_access_token(user_id, connection_id)
        calendar_id = await self._selected_calendar(user_id, connection_id, access)

        summary = {"total": len(task_ids), "pushed": 0, "skipped": 0, "errors": 0}

        for task_id in task_ids:
            try:
                async with self._factory() as session:
                    # Check if already synced
                    existing_record = await repo.get_record_by_task(
                        session, user_id, connection_id, task_id
                    )
                    if existing_record is not None and existing_record.status == "synced" \
                            and existing_record.remote_event_id:
                        summary["skipped"] += 1
                        continue

                    task = await get_task(session, user_id, task_id)
                    if task is None or task.start_at is None and task.due_at is None:
                        summary["errors"] += 1
                        continue

                    task_snap = _task_ns(task)
                    record = existing_record

                try:
                    remote_id, new_etag = await self._push_one(
                        access, calendar_id, task_snap,
                        _RecordShim(
                            remote_id=record.remote_event_id if record else None,
                            etag=record.provider_version if record else None,
                        ),
                    )
                except GoogleApiError:
                    summary["errors"] += 1
                    continue

                async with self._factory() as session:
                    rec = await repo.get_record_by_task(session, user_id, connection_id, task_id)
                    if rec is None:
                        rec = CalendarSyncRecord(
                            user_id=_uid(user_id),
                            connection_id=_uid(connection_id),
                            task_id=task_id,
                            remote_event_id=remote_id,
                            direction="to_google",
                            status="synced",
                            provider_version=new_etag,
                            local_version_at_sync=task_snap.version,
                            last_synced_at=_now(),
                        )
                        session.add(rec)
                    else:
                        rec.remote_event_id = remote_id
                        rec.provider_version = new_etag
                        rec.local_version_at_sync = task_snap.version
                        rec.status = "synced"
                        rec.error_code = None
                        rec.last_synced_at = _now()
                    await session.commit()

                summary["pushed"] += 1

            except Exception:  # noqa: BLE001
                summary["errors"] += 1

        return summary


class _RecordShim:
    """Minimal record view for provider calls made outside a transaction
    (remote id + etag snapshot read in the claim transaction)."""

    def __init__(self, *, remote_id: str | None, etag: str | None):
        self.remote_event_id = remote_id
        self.provider_version = etag

