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


def _norm_id(value: str) -> str:
    """Return a normalised UUID string for safe equality comparison.

    Both UUIDs coming from the database row (which may be a uuid.UUID object
    serialised to string) and from the caller (a plain str) need to be in
    the same canonical form before comparing.  Using str(uuid.UUID(v)) handles
    both "xxxxxxxx-xxxx-..." and plain hex forms consistently.
    """
    import uuid as _uuid_mod
    try:
        return str(_uuid_mod.UUID(str(value)))
    except (ValueError, AttributeError):
        return str(value)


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


@dataclass(frozen=True)
class RecoveredConfirmation:
    """Result of recovering a pending confirmation after process death.

    ``token`` is a freshly rotated one-time token and is non-null only while
    ``status == "pending"``; the previous token's hash was replaced by this
    rotation. For any non-pending status (expired/approved/rejected/cancelled)
    the client receives the status and no token, so it can render the true
    state without ever being handed a usable secret.
    """
    confirmation_id: str
    invocation_id: str
    status: str
    bound_input_hash: str
    requested_action_summary: str
    expires_at: datetime
    token: str | None


def _as_datetime(value) -> datetime:
    if isinstance(value, str):
        parsed = datetime.fromisoformat(value)
    else:
        parsed = value
    if parsed is not None and parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=timezone.utc)
    return parsed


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

    async def recover_pending(self, *, user_id: str, confirmation_id: str,
                              invocation_id: str) -> RecoveredConfirmation:
        """Recover a user's own pending confirmation and rotate its token.

        The raw token is never stored, so recovery cannot return the original
        secret. Instead it atomically rotates the stored hash to a fresh
        one-time token (invalidating the previous one) and returns the new
        token exactly once. Ownership (via the user-scoped lookup), invocation
        binding, pending status and expiry are all enforced here; a rotation
        that races an expiry/consumption fails closed and reports the real
        status. This is the only sanctioned way to obtain a usable token after
        process death — it deliberately reuses the same guards as approve/reject.
        """
        row = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
        if row is None:
            # Missing vs another user's confirmation are indistinguishable.
            raise NotFoundAppError("Confirmation not found.")
        if _norm_id(row["invocation_id"]) != _norm_id(invocation_id):
            raise ConfirmationError(
                "CONFIRMATION_INVOCATION_MISMATCH",
                "Confirmation belongs to a different invocation and cannot be recovered here.")
        await self._repo.expire_confirmation_if_due(confirmation_id, now=_now())
        row = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
        if row is None:
            raise NotFoundAppError("Confirmation not found.")

        status = str(row["status"])
        expires_at = _as_datetime(row["expires_at"])
        summary = row["requested_action_summary"]
        bound_hash = row["bound_input_hash"]
        if status != "pending":
            return RecoveredConfirmation(
                confirmation_id=row["id"], invocation_id=str(row["invocation_id"]),
                status=status, bound_input_hash=bound_hash,
                requested_action_summary=summary, expires_at=expires_at, token=None)

        token = secrets.token_urlsafe(32)
        moved = await self._repo.cas_rotate_confirmation_token(
            confirmation_id,
            new_token_hash=_hash_token(token),
            now=_now(),
            user_id=user_id,
            invocation_id=invocation_id,
        )
        if not moved:
            # Lost the race to an expiry/consumption: report the real state.
            latest = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
            latest_status = str(latest["status"]) if latest is not None else "expired"
            return RecoveredConfirmation(
                confirmation_id=row["id"], invocation_id=str(row["invocation_id"]),
                status=latest_status, bound_input_hash=bound_hash,
                requested_action_summary=summary, expires_at=expires_at, token=None)

        return RecoveredConfirmation(
            confirmation_id=row["id"], invocation_id=str(row["invocation_id"]),
            status="pending", bound_input_hash=bound_hash,
            requested_action_summary=summary, expires_at=expires_at, token=token,
        )

    async def _load_for_decision(self, *, user_id: str, confirmation_id: str,
                                 presented_token: str, presented_input_hash: str) -> dict:
        """Read and validate a confirmation row in preparation for a decision.

        This method is now used ONLY to fetch diagnostic information when
        ``cas_decision_atomic`` fails (to surface a meaningful error code to
        the caller).  The authoritative validation is performed inside
        ``cas_decision_atomic`` as a single atomic conditional UPDATE, so this
        read is never the gating check.

        Returns the current row (after lazy expiry) so callers can inspect the
        actual status/reason when the atomic decision rejected the operation.
        Raises NotFoundAppError when the row does not exist for this user.
        """
        row = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
        if row is None:
            raise NotFoundAppError("Confirmation not found.")
        await self._repo.expire_confirmation_if_due(confirmation_id, now=_now())
        row = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
        if row is None:
            raise NotFoundAppError("Confirmation not found.")
        return row

    async def approve(self, *, user_id: str, confirmation_id: str, invocation_id: str,
                      presented_token: str, presented_input_hash: str,
                      require_invocation_status: str | None = None) -> dict:
        """Approve a pending confirmation atomically.

        All validation predicates (ownership, invocation binding, status=pending,
        token hash, input hash, expiry) are enforced inside a single conditional
        UPDATE via ``cas_decision_atomic``.

        Adding ``invocation_id`` to the atomic predicate closes the
        cross-invocation binding gap: a confirmation issued for invocation A
        cannot authorize a decision against invocation B, even if the token and
        input hash match, because the ``invocation_id`` column in the row will
        not match the presented path parameter.

        This eliminates the race between token validation and status transition:
        a concurrent token rotation that replaces the hash before the UPDATE
        executes causes the predicate to fail, so a stale token can never
        authorize a decision.
        """
        if not presented_token or not presented_input_hash:
            raise ValidationAppError("Token and input hash are required.")
        now = _now()
        moved = await self._repo.cas_decision_atomic(
            confirmation_id,
            user_id=user_id,
            invocation_id=invocation_id,
            expected_token_hash=_hash_token(presented_token),
            expected_bound_input_hash=presented_input_hash,
            new_status="approved",
            now=now,
            require_invocation_status=require_invocation_status,
        )
        if moved:
            result = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
            assert result is not None
            return result
        # The atomic update rejected the operation.  Fetch the current row to
        # surface a meaningful error code without disclosing which predicate
        # failed (fail-closed: all failures look the same to the caller except
        # for the specific error code).
        row = await self._load_for_decision(
            user_id=user_id, confirmation_id=confirmation_id,
            presented_token=presented_token, presented_input_hash=presented_input_hash)
        status = row["status"]
        if status == "expired":
            raise ConfirmationError("CONFIRMATION_EXPIRED", "This confirmation has expired.")
        if status != "pending":
            raise ConfirmationError("CONFIRMATION_REPLAYED",
                                    "This confirmation has already been used and cannot be reused.")
        # Status is still pending but the atomic update failed — the token was
        # rotated, the input hash does not match, or the invocation binding
        # is wrong.  Distinguish token vs invocation/hash mismatch without
        # revealing which specific predicate caused the failure.
        if not hmac.compare_digest(_hash_token(presented_token), row["confirmation_token_hash"]):
            raise ForbiddenError("Confirmation token does not match.")
        if _norm_id(row.get("invocation_id", "")) != _norm_id(invocation_id):
            raise ConfirmationError(
                "CONFIRMATION_INVOCATION_MISMATCH",
                "Confirmation is bound to a different invocation.",
            )
        if require_invocation_status is not None:
            inv = await self._repo.get_invocation(invocation_id, user_id=user_id)
            if inv is None:
                raise NotFoundAppError("Invocation not found.")
            if inv["status"] != require_invocation_status:
                raise ConfirmationError(
                    "INVOCATION_NOT_AWAITING_CONFIRMATION",
                    f"Invocation is not awaiting confirmation (status={inv['status']!r}).",
                )
        raise ConfirmationError(
            "CONFIRMATION_HASH_MISMATCH",
            "Confirmation is bound to a different tool input and cannot authorize this action.",
        )

    async def reject(self, *, user_id: str, confirmation_id: str, invocation_id: str,
                     presented_token: str, presented_input_hash: str,
                     require_invocation_status: str | None = None) -> dict:
        """Reject a pending confirmation atomically.

        Uses the same atomic conditional UPDATE as ``approve`` (including the
        invocation binding predicate) so the same race-safety and cross-
        invocation guarantees apply.
        """
        if not presented_token or not presented_input_hash:
            raise ValidationAppError("Token and input hash are required.")
        now = _now()
        moved = await self._repo.cas_decision_atomic(
            confirmation_id,
            user_id=user_id,
            invocation_id=invocation_id,
            expected_token_hash=_hash_token(presented_token),
            expected_bound_input_hash=presented_input_hash,
            new_status="rejected",
            now=now,
            require_invocation_status=require_invocation_status,
        )
        if moved:
            result = await self._repo.get_confirmation(confirmation_id, user_id=user_id)
            assert result is not None
            return result
        # Diagnose and surface the reason atomically from the current row.
        row = await self._load_for_decision(
            user_id=user_id, confirmation_id=confirmation_id,
            presented_token=presented_token, presented_input_hash=presented_input_hash)
        status = row["status"]
        if status == "expired":
            raise ConfirmationError("CONFIRMATION_EXPIRED", "This confirmation has expired.")
        if status != "pending":
            raise ConfirmationError("CONFIRMATION_REPLAYED",
                                    "This confirmation has already been used and cannot be reused.")
        if not hmac.compare_digest(_hash_token(presented_token), row["confirmation_token_hash"]):
            raise ForbiddenError("Confirmation token does not match.")
        if _norm_id(row.get("invocation_id", "")) != _norm_id(invocation_id):
            raise ConfirmationError(
                "CONFIRMATION_INVOCATION_MISMATCH",
                "Confirmation is bound to a different invocation.",
            )
        if require_invocation_status is not None:
            inv = await self._repo.get_invocation(invocation_id, user_id=user_id)
            if inv is None:
                raise NotFoundAppError("Invocation not found.")
            if inv["status"] != require_invocation_status:
                raise ConfirmationError(
                    "INVOCATION_NOT_AWAITING_CONFIRMATION",
                    f"Invocation is not awaiting confirmation (status={inv['status']!r}).",
                )
        raise ConfirmationError(
            "CONFIRMATION_HASH_MISMATCH",
            "Confirmation is bound to a different tool input and cannot authorize this action.",
        )

    async def verify_approved_for_execution(self, *, user_id: str, confirmation_id: str,
                                            invocation_id: str, input_hash: str,
                                            approved_at: datetime | None = None) -> dict:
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
        expires = _as_datetime(row["expires_at"])
        now = _now()
        if expires is not None:
            # If the caller is continuing immediately from the atomic approve()
            # call that just committed (within 5s) and the supplied timestamp
            # matches the row's persisted responded_at, honor the atomic
            # pre-expiry decision timestamp so a millisecond clock tick between
            # approve() and execution does not strand the confirmation.
            responded = _as_datetime(row.get("responded_at"))
            check_time = now
            if (
                approved_at is not None
                and responded is not None
                and _as_datetime(approved_at) == responded
                and abs((now - responded).total_seconds()) <= 5.0
            ):
                check_time = responded
            if expires <= check_time:
                raise ConfirmationError("CONFIRMATION_EXPIRED", "This confirmation has expired.")
        return row

    async def invalidate_for_invocation(self, invocation_id: str) -> bool:
        row = await self._repo.get_confirmation_by_invocation(invocation_id)
        if row is None:
            return False
        return await self._repo.cas_confirmation_status(
            row["id"], expected={"pending", "approved"}, new_status="cancelled", responded_at=_now())

