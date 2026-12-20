"""Provisional access-token codec (B-12 remains BLOCKED).

Access tokens are compact HMAC-SHA256-signed tokens carrying only
``session_id``/``user_id``/timestamps. They are never stored server-side;
every request re-validates the server-side session (status, expiry, device)
so revocation is immediate. Refresh tokens are opaque random values stored
only as SHA-256 hashes (``sessions.refresh_token_hash`` and
``session_token_history.token_hash``), with rotation + reuse detection.

Why signed rather than DB-stored opaque access tokens: the locked schema
has no access-token hash column, and completing migrations 0001-0005 must
not be rewritten. The final JWT/opaque policy is still TBD-B12.
"""
from __future__ import annotations

import base64
import hashlib
import hmac
import json
import secrets
import time
from dataclasses import dataclass

_TOKEN_VERSION = "hsa1"


class AccessTokenError(Exception):
    """Access token is malformed, tampered with, or expired."""


@dataclass(frozen=True)
class AccessTokenClaims:
    session_id: str
    user_id: str
    issued_at: int
    expires_at: int
    jti: str


def _b64url_encode(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def _b64url_decode(value: str) -> bytes:
    padding = "=" * (-len(value) % 4)
    return base64.urlsafe_b64decode(value + padding)


def generate_refresh_token() -> str:
    """Opaque high-entropy refresh token (never stored raw)."""
    return secrets.token_urlsafe(48)


def hash_token(token: str) -> str:
    """Stable one-way hash for refresh/access token material at rest."""
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


class AccessTokenCodec:
    def __init__(self, signing_key: bytes) -> None:
        if len(signing_key) < 32:
            raise ValueError("Signing key must be at least 32 bytes.")
        self._key = signing_key

    def issue(
        self,
        *,
        session_id: str,
        user_id: str,
        ttl_seconds: int,
        now: int | None = None,
    ) -> tuple[str, int]:
        issued_at = int(time.time() if now is None else now)
        expires_at = issued_at + int(ttl_seconds)
        payload = {
            "v": 1,
            "sid": str(session_id),
            "uid": str(user_id),
            "iat": issued_at,
            "exp": expires_at,
            "jti": secrets.token_hex(16),
        }
        encoded_payload = _b64url_encode(
            json.dumps(payload, separators=(",", ":"), sort_keys=True).encode("utf-8")
        )
        signature = _b64url_encode(
            hmac.new(self._key, encoded_payload.encode("ascii"), hashlib.sha256).digest()
        )
        return f"{_TOKEN_VERSION}.{encoded_payload}.{signature}", expires_at

    def verify(self, token: str, *, now: int | None = None) -> AccessTokenClaims:
        if not isinstance(token, str):
            raise AccessTokenError("Access token is invalid.")
        parts = token.split(".")
        if len(parts) != 3 or parts[0] != _TOKEN_VERSION:
            raise AccessTokenError("Access token is invalid.")
        encoded_payload, signature = parts[1], parts[2]
        expected = _b64url_encode(
            hmac.new(self._key, encoded_payload.encode("ascii"), hashlib.sha256).digest()
        )
        if not hmac.compare_digest(expected, signature):
            raise AccessTokenError("Access token signature is invalid.")
        try:
            payload = json.loads(_b64url_decode(encoded_payload).decode("utf-8"))
        except Exception as exc:  # noqa: BLE001 - malformed token boundary
            raise AccessTokenError("Access token is invalid.") from exc
        if not isinstance(payload, dict):
            raise AccessTokenError("Access token is invalid.")
        try:
            session_id = str(payload["sid"])
            user_id = str(payload["uid"])
            issued_at = int(payload["iat"])
            expires_at = int(payload["exp"])
            jti = str(payload["jti"])
        except (KeyError, TypeError, ValueError) as exc:
            raise AccessTokenError("Access token is invalid.") from exc
        current = int(time.time() if now is None else now)
        if not session_id or not user_id or expires_at <= current or expires_at <= issued_at:
            raise AccessTokenError("Access token is expired or invalid.")
        return AccessTokenClaims(
            session_id=session_id,
            user_id=user_id,
            issued_at=issued_at,
            expires_at=expires_at,
            jti=jti,
        )
