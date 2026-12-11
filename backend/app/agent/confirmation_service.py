"""Confirmation Manager (Phase 4, §63 / C-05).

A confirmation is bound to exactly one invocation and the canonical hash
of its exact input. Properties enforced here:
- the raw token is never stored (only its SHA-256 hash);
- approval requires owner match + presented-token match + input-hash
  match + not expired + still pending;
- approve/reject are one-time: consumption is a compare-and-set from
  ``pending`` — replaying an approval (or reusing it for a different
  invocation/hash) fails closed with Conflict;
- a separate one-time *execution consumption* (approved → consumed
  is modeled as approved→approved guard via CAS on expected set plus a
  consumed marker in the invocation status) prevents double dispatch;
  see ToolDispatcher for the invocation-level guard;
- expiration is lazy (checked + persisted on access) and pending
  confirmations are invalidated when their run is cancelled.

Standing/permanent grants are deliberately NOT decided here: the Policy
Engine's GrantChecker interface decides whether confirmation can be
skipped (BLOCKED B-10). This manager only handles per-invocation
confirmations.
"""
from __future__ import annotations

import hashlib
import hmac
import secrets
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone

from app.core.errors import ConflictAppError, ForbiddenError, NotFoundAppError, ValidationAppError
from app.db.models.agent import _now

DEFAULT_TTL_SECONDS = 300


def _hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


class ConfirmationError(ConflictAppError):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code


@dataclass(frozen=True)
class IssuedConfirmation:
    confirmation_id: str
    invocation_id: str
    token: str  # raw token shown once to the user; only its hash is stored
    expires_at: datetime
    bound_input_hash: str


class ConfirmationManager:
    def __init__(self, repository, *, ttl_seconds: int = DEFAULT_TTL_SECONDS):
        self._repo = repository
        self._ttl = ttl_seconds

    async def create(self, *, user_id: str, invocation_id: str, input_hash: str,
                     display_summary: str, ttl_seconds: int | None = None) -> IssuedConfirmation:
        token = secrets.token_urlsafe(32)
        expires_at = _now() + timedelta(seconds=ttl_seconds or self._ttl)
        row = await self._repo.create_confirmation(
            user_id=user_id, invocation_id=invocation_id, token_hash=_hash_token(token),
            requested_action_summary=display_summary, bound_input_hash=input_hash,
            expires_at=expires_at,
        )
        return IssuedConfirmation(
            confirmation_id=row["id"], invocation_id=invocation_id, token=token,
            expires_at=expires_at, bound_input_hash=input_hash,
        )

    async def _load_for_decision(self, *, user_id: str, confirmation_id: str,
                                 presented_token: str, presented_input_hash: str) -> dict:
        row = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
        if row is None:
            # Missing vs another user's confirmation are indistinguishable (404).
            raise NotFoundAppError("Confirmation not found.")
        await self._repo.expire_confirmation_if_due(confirmation_id, now=_now())
        row = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
        assert row is not None
        if row["status"] == "expired":
            raise ConfirmationError("CONFIRMATION_EXPIRED", "This confirmation has expired.")
        if row["status"] != "pending":
            raise ConfirmationError(
                "CONFIRMATION_REPLAYED",
                "This confirmation has already been used and cannot be reused.",
            )
        if not presented_token or not hmac.compare_digest(_hash_token(presented_token), row["confirmation_token_hash"]):
            raise ForbiddenError("Confirmation token does not match.")
        if not presented_input_hash or not hmac.compare_digest(presented_input_hash, row["bound_input_hash"]):
            raise ConfirmationError(
                "CONFIRMATION_HASH_MISMATCH",
                "Confirmation is bound to a different tool input and cannot authorize this action.",
            )
        return row

    async def approve(self, *, user_id: str, confirmation_id: str, presented_token: str,
                      presented_input_hash: str) -> dict:
        row = await self._load_for_decision(
            user_id=user_id, confirmation_id=confirmation_id,
            presented_token=presented_token, presented_input_hash=presented_input_hash)
        moved = await self._repo.cas_confirmation_status(
            confirmation_id, expected={"pending"}, new_status="approved", responded_at=_now())
        if not moved:  # lost a race: someone else consumed it first
            raise ConfirmationError("CONFIRMATION_REPLAYED", "This confirmation has already been used.")
        result = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
        assert result is not None
        return result

    async def reject(self, *, user_id: str, confirmation_id: str, presented_token: str,
                     presented_input_hash: str) -> dict:
        row = await self._load_for_decision(
            user_id=user_id, confirmation_id=confirmation_id,
            presented_token=presented_token, presented_input_hash=presented_input_hash)
        moved = await self._repo.cas_confirmation_status(
            confirmation_id, expected={"pending"}, new_status="rejected", responded_at=_now())
        if not moved:
            raise ConfirmationError("CONFIRMATION_REPLAYED", "This confirmation has already been used.")
        result = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
        assert result is not None
        return result

    async def verify_approved_for_execution(self, *, user_id: str, confirmation_id: str,
                                            invocation_id: str, input_hash: str) -> dict:
        """Check an approved confirmation may authorize *this* execution.

        Does not consume the confirmation row itself; single-use execution
        is enforced by the dispatcher via invocation CAS (queued→dispatched
        exactly once). Calling this twice is safe only because the second
        dispatch CAS fails.
        """
        row = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
        if row is None:
            raise NotFoundAppError("Confirmation not found.")
        if str(row["invocation_id"]) != str(invocation_id):
            raise ConfirmationError(
                "CONFIRMATION_INVOCATION_MISMATCH",
                "Confirmation belongs to a different invocation and cannot authorize this one.")
        if row["status"] != "approved":
            raise ConfirmationError(
                "CONFIRMATION_NOT_APPROVED",
                f"Confirmation status is {row['status']!r}; execution requires an approved confirmation.")
        if not hmac.compare_digest(input_hash, row["bound_input_hash"]):
            raise ConfirmationError(
                "CONFIRMATION_HASH_MISMATCH",
                "Confirmation is bound to a different tool input.")
        expires = row["expires_at"]
        if isinstance(expires, str):
            expires = datetime.fromisoformat(expires)
        if expires is not None and expires.tzinfo is None:
            expires = expires.replace(tzinfo=timezone.utc)
        if expires is not None and expires <= _now():
            raise ConfirmationError("CONFIRMATION_EXPIRED", "This confirmation has expired.")
        return row

    async def invalidate_for_invocation(self, invocation_id: str) -> bool:
        row = await self._repo.get_confirmation_by_invocation(invocation_id)
        if row is None:
            return False
        return await self._repo.cas_confirmation_status(
            row["id"], expected={"pending", "approved"}, new_status="cancelled", responded_at=_now())

