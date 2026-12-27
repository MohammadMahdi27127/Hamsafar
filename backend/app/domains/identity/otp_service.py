"""OTP challenge lifecycle service.

Responsibilities:
- Generate a cryptographically secure 6-digit OTP.
- Compute an HMAC-SHA-256 digest of the OTP (never store raw OTP).
- Compute a keyed fingerprint of the canonical phone number.
- Create / cancel / verify OTP challenges.
- Enforce expiry, attempt limits, resend cooldown, and per-phone
  rate limits.
- Coordinate with the SMS provider to dispatch the code.

The raw OTP lives only in memory within :meth:`OtpService.request_otp`
for the duration of the call; it is never written to any persistent
store, log, or API response.

SECURITY: :meth:`OtpService.verify_otp` requires the caller to supply the
canonical phone number.  The service recomputes its fingerprint and compares
it in constant-time against the fingerprint stored in the challenge.  An OTP
issued to phone A cannot authenticate phone B.
"""
from __future__ import annotations

import hashlib
import hmac
import logging
import secrets
import uuid
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone

from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import ValidationAppError
from app.db.models.otp import OtpChallenge
from app.domains.identity.phone import mask_phone
from app.providers.sms.base import SmsDeliveryStatus, SmsProvider

logger = logging.getLogger(__name__)


# ---------------------------------------------------------------------------
# Configuration defaults (overridable via Settings)
# ---------------------------------------------------------------------------
DEFAULT_OTP_TTL_SECONDS = 120
DEFAULT_OTP_MAX_ATTEMPTS = 5
DEFAULT_OTP_RESEND_COOLDOWN_SECONDS = 60
OTP_DIGITS = 6


# ---------------------------------------------------------------------------
# Domain errors
# ---------------------------------------------------------------------------
class OtpTooSoon(Exception):
    """A new OTP was requested before the resend cooldown elapsed."""
    def __init__(self, resend_after: datetime) -> None:
        super().__init__("OTP resend cooldown in effect.")
        self.resend_after = resend_after


class OtpInvalid(Exception):
    """The submitted OTP code is incorrect."""
    def __init__(self, attempts_remaining: int) -> None:
        super().__init__("Invalid OTP code.")
        self.attempts_remaining = attempts_remaining


class OtpExpired(Exception):
    """The OTP challenge has expired."""


class OtpMaxAttemptsExceeded(Exception):
    """The OTP challenge is locked after too many incorrect attempts."""


class OtpChallengeNotFound(Exception):
    """The correlation_id does not match any active challenge."""


class OtpPhoneMismatch(Exception):
    """The phone number supplied during verification does not match the challenge.

    This is treated as an authentication failure — the caller must never
    reveal which specific check failed to the client.
    """


class SmsSendError(Exception):
    """The SMS provider could not deliver the OTP."""
    def __init__(self, message: str, *, retryable: bool = False) -> None:
        super().__init__(message)
        self.retryable = retryable


# ---------------------------------------------------------------------------
# Crypto helpers
# ---------------------------------------------------------------------------
def _now_utc() -> datetime:
    return datetime.now(timezone.utc)


def _aware(dt: datetime) -> datetime:
    if dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc)


def compute_phone_fingerprint(canonical_phone: str, *, hmac_secret: bytes) -> str:
    """HMAC-SHA-256 fingerprint of the canonical phone number.

    Uses a server secret so the fingerprint cannot be reversed or brute-
    forced without the key.
    """
    return hmac.new(hmac_secret, canonical_phone.encode("utf-8"), hashlib.sha256).hexdigest()


def compute_otp_digest(otp_code: str, *, challenge_id: uuid.UUID, hmac_secret: bytes) -> str:
    """HMAC-SHA-256 digest of ``otp_code`` bound to ``challenge_id``.

    Binding to the challenge ID prevents a digest from being replayed
    against a different challenge.
    """
    message = f"{challenge_id}:{otp_code}".encode("utf-8")
    return hmac.new(hmac_secret, message, hashlib.sha256).hexdigest()


def verify_otp_digest(
    submitted_code: str,
    *,
    expected_digest: str,
    challenge_id: uuid.UUID,
    hmac_secret: bytes,
) -> bool:
    """Constant-time comparison of the submitted code against the stored digest."""
    candidate = compute_otp_digest(submitted_code, challenge_id=challenge_id, hmac_secret=hmac_secret)
    return hmac.compare_digest(candidate, expected_digest)


def generate_otp_code() -> str:
    """Return a cryptographically random 6-digit OTP string (zero-padded)."""
    return f"{secrets.randbelow(10 ** OTP_DIGITS):0{OTP_DIGITS}d}"


# ---------------------------------------------------------------------------
# Repository
# ---------------------------------------------------------------------------
class OtpChallengeRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def get_active_by_fingerprint(self, phone_fingerprint: str) -> OtpChallenge | None:
        from sqlalchemy import select
        result = await self._session.execute(
            select(OtpChallenge)
            .where(
                OtpChallenge.phone_fingerprint == phone_fingerprint,
                OtpChallenge.status.in_(["pending", "sending", "sent"]),
            )
            .order_by(OtpChallenge.created_at.desc())
            .limit(1)
        )
        return result.scalar_one_or_none()

    async def get_by_correlation_id_for_update(self, correlation_id: uuid.UUID) -> OtpChallenge | None:
        """Fetch with a row-level lock (SELECT … FOR UPDATE).

        PostgreSQL row-level locking prevents concurrent requests from both
        passing the attempt-count check and both incrementing independently.
        On SQLite (unit tests) FOR UPDATE is silently ignored, which is
        acceptable for local unit tests but insufficient evidence for
        PostgreSQL concurrency; integration tests must use PostgreSQL.
        """
        from sqlalchemy import select
        result = await self._session.execute(
            select(OtpChallenge)
            .where(OtpChallenge.correlation_id == correlation_id)
            .with_for_update()
        )
        return result.scalar_one_or_none()

    async def cancel_active_for_fingerprint(
        self,
        phone_fingerprint: str,
        *,
        now: datetime,
    ) -> None:
        from sqlalchemy import update
        await self._session.execute(
            update(OtpChallenge)
            .where(
                OtpChallenge.phone_fingerprint == phone_fingerprint,
                OtpChallenge.status.in_(["pending", "sending", "sent"]),
            )
            .values(status="cancelled")
        )
        await self._session.flush()

    async def create(
        self,
        *,
        phone_fingerprint: str,
        otp_digest: str,
        max_attempts: int,
        expires_at: datetime,
        resend_after: datetime,
        now: datetime,
        purpose: str = "login",
    ) -> OtpChallenge:
        challenge = OtpChallenge(
            phone_fingerprint=phone_fingerprint,
            otp_digest=otp_digest,
            attempt_count=0,
            max_attempts=max_attempts,
            status="pending",
            expires_at=expires_at,
            resend_after=resend_after,
            created_at=now,
            purpose=purpose,
        )
        self._session.add(challenge)
        await self._session.flush()
        return challenge

    async def mark_sending(self, challenge: OtpChallenge) -> None:
        challenge.status = "sending"
        await self._session.flush()

    async def mark_sent(self, challenge: OtpChallenge, *, now: datetime) -> None:
        challenge.status = "sent"
        challenge.sent_at = now
        await self._session.flush()

    async def increment_attempt_atomic(self, challenge: OtpChallenge) -> int:
        """Atomically increment attempt_count and return the new value.

        Uses a SQL UPDATE … RETURNING to avoid the read-modify-write
        race condition present in ORM-only attribute updates.  The object is
        then refreshed from the DB so Python-side state stays consistent.
        """
        from sqlalchemy import update, text as sa_text
        # Atomic increment via UPDATE; the CHECK constraint on the table
        # prevents attempt_count from exceeding max_attempts.
        stmt = (
            update(OtpChallenge)
            .where(OtpChallenge.id == challenge.id)
            .values(attempt_count=OtpChallenge.attempt_count + 1)
            .returning(OtpChallenge.attempt_count)
        )
        result = await self._session.execute(stmt)
        new_count = result.scalar_one()
        # Sync the in-memory object so callers see the updated value.
        challenge.attempt_count = new_count
        await self._session.flush()
        return new_count

    async def mark_failed(self, challenge: OtpChallenge) -> None:
        challenge.status = "failed"
        await self._session.flush()

    async def mark_verified(self, challenge: OtpChallenge, *, now: datetime) -> None:
        challenge.status = "verified"
        challenge.verified_at = now
        await self._session.flush()


# ---------------------------------------------------------------------------
# Result type returned to the endpoint
# ---------------------------------------------------------------------------
@dataclass(frozen=True)
class OtpRequestResult:
    correlation_id: uuid.UUID
    resend_after: datetime
    expires_at: datetime
    # "delivered" — provider confirmed the dispatch; "unknown" — the dispatch
    # outcome is ambiguous (timeout/5xx/malformed) and must NOT be presented
    # to the user as a definite failure.
    delivery_status: str = "delivered"


# ---------------------------------------------------------------------------
# Service
# ---------------------------------------------------------------------------
class OtpService:
    """Orchestrates OTP challenge creation and verification."""

    def __init__(
        self,
        *,
        sms_provider: SmsProvider,
        hmac_secret: bytes,
        ttl_seconds: int = DEFAULT_OTP_TTL_SECONDS,
        max_attempts: int = DEFAULT_OTP_MAX_ATTEMPTS,
        resend_cooldown_seconds: int = DEFAULT_OTP_RESEND_COOLDOWN_SECONDS,
        clock=_now_utc,
    ) -> None:
        self._provider = sms_provider
        self._hmac_secret = hmac_secret
        self._ttl = ttl_seconds
        self._max_attempts = max_attempts
        self._resend_cooldown = resend_cooldown_seconds
        self._clock = clock

    def _now(self) -> datetime:
        return _aware(self._clock())

    def phone_fingerprint(self, canonical_phone: str) -> str:
        """Public keyed fingerprint helper for rate-limit key derivation.

        Uses the same dedicated OTP HMAC secret and canonicalisation rules
        as challenge creation, so rate-limit keys can never be linked to a
        raw phone number by reading Redis.
        """
        return compute_phone_fingerprint(canonical_phone, hmac_secret=self._hmac_secret)

    async def request_otp(
        self,
        *,
        db: AsyncSession,
        canonical_phone: str,
        national_phone: str,
        request_metadata: str | None = None,
        purpose: str = "login",
    ) -> OtpRequestResult:
        """Create a new OTP challenge and dispatch via SMS.

        Cancels any prior active challenge for the same phone.  Enforces
        the resend cooldown: if the most recent challenge was sent fewer
        than ``resend_cooldown_seconds`` ago, raises :class:`OtpTooSoon`.

        The raw OTP is generated here, used to build the SMS payload, and
        then discarded; it is never written to the database or logs.
        """
        now = self._now()
        repo = OtpChallengeRepository(db)
        fingerprint = compute_phone_fingerprint(canonical_phone, hmac_secret=self._hmac_secret)

        # Resend-cooldown check: is the most recent challenge still cooling down?
        existing = await repo.get_active_by_fingerprint(fingerprint)
        if existing is not None and existing.resend_after is not None:
            if _aware(existing.resend_after) > now:
                raise OtpTooSoon(_aware(existing.resend_after))

        # Cancel existing active challenges for this phone.
        await repo.cancel_active_for_fingerprint(fingerprint, now=now)

        # Generate OTP (only lives in memory within this method).
        otp_code = generate_otp_code()

        expires_at = now + timedelta(seconds=self._ttl)
        resend_after = now + timedelta(seconds=self._resend_cooldown)

        # Create the challenge record.  otp_digest requires challenge.id so
        # we insert with a placeholder, then update immediately.
        challenge = await repo.create(
            phone_fingerprint=fingerprint,
            otp_digest="PLACEHOLDER",  # patched below after we have the id
            max_attempts=self._max_attempts,
            expires_at=expires_at,
            resend_after=resend_after,
            now=now,
            purpose=purpose,
        )

        # Compute digest now that we have the stable challenge.id.
        otp_digest = compute_otp_digest(
            otp_code, challenge_id=challenge.id, hmac_secret=self._hmac_secret
        )
        challenge.otp_digest = otp_digest
        await db.flush()

        # Store optional request metadata for audit/rate-limiting.
        if request_metadata:
            challenge.request_metadata = request_metadata
            await db.flush()

        # Dispatch SMS.  The provider returns a classified result; an
        # ambiguous (UNKNOWN) outcome is NOT a definite failure and must not
        # be surfaced as one.
        await repo.mark_sending(challenge)
        try:
            send_result = await self._provider.send_otp(
                recipient_national=national_phone,
                otp_code=otp_code,
            )
        finally:
            # Ensure otp_code is not referenced further (Python GC hint).
            del otp_code

        if send_result.status is SmsDeliveryStatus.REJECTED:
            # Provider explicitly refused: the OTP was definitely not sent.
            challenge.status = "failed"
            await db.flush()
            logger.warning(
                "otp_service: SMS rejected phone_prefix=%s category=%s retryable=%s",
                mask_phone(canonical_phone),
                send_result.failure_category,
                send_result.retryable,
            )
            raise SmsSendError(
                "SMS provider rejected the OTP request.",
                retryable=send_result.retryable,
            )

        # DELIVERED and UNKNOWN both keep the challenge usable: a possibly
        # delivered OTP must remain verifiable, so the challenge stays in the
        # ``sent`` state and the resend cooldown still applies.  UNKNOWN is
        # surfaced to the client so the app shows a neutral state instead of a
        # false failure.
        await repo.mark_sent(challenge, now=now)
        delivery_status = (
            "delivered" if send_result.status is SmsDeliveryStatus.DELIVERED else "unknown"
        )
        logger.info(
            "otp_service: challenge created phone_prefix=%s correlation_id=%s delivery=%s",
            mask_phone(canonical_phone),
            challenge.correlation_id,
            delivery_status,
        )

        return OtpRequestResult(
            correlation_id=challenge.correlation_id,
            resend_after=resend_after,
            expires_at=expires_at,
            delivery_status=delivery_status,
        )

    async def verify_otp(
        self,
        *,
        db: AsyncSession,
        correlation_id: uuid.UUID,
        submitted_code: str,
        canonical_phone: str,
        purpose: str = "login",
    ) -> None:
        """Verify the submitted OTP against the challenge.

        SECURITY: ``canonical_phone`` is mandatory.  The service recomputes
        the phone fingerprint and compares it in constant time against the
        fingerprint stored in the challenge.  A valid OTP for phone A cannot
        authenticate phone B.

        Raises:
            OtpChallengeNotFound: correlation_id is unknown or not active.
            OtpPhoneMismatch: phone fingerprint does not match the challenge.
            OtpExpired: challenge TTL has elapsed.
            OtpMaxAttemptsExceeded: too many incorrect attempts.
            OtpInvalid: code is incorrect.
        """
        now = self._now()
        repo = OtpChallengeRepository(db)

        # Lock the row to prevent concurrent modification of attempt_count.
        challenge = await repo.get_by_correlation_id_for_update(correlation_id)

        if challenge is None or challenge.status not in ("pending", "sending", "sent"):
            raise OtpChallengeNotFound("OTP challenge not found or already consumed.")

        # Validate purpose before any other check.
        if challenge.purpose != purpose:
            # Treat purpose mismatch as not-found (generic response).
            raise OtpChallengeNotFound("OTP challenge not found or already consumed.")

        # ── CRITICAL: Validate phone binding ────────────────────────────────
        # Recompute the fingerprint of the supplied phone and compare in
        # constant time against the stored fingerprint.  This prevents an
        # attacker who obtained a valid OTP for phone A from using it to
        # authenticate as phone B.
        expected_fp = challenge.phone_fingerprint
        submitted_fp = compute_phone_fingerprint(canonical_phone, hmac_secret=self._hmac_secret)
        if not hmac.compare_digest(submitted_fp, expected_fp):
            # Log without revealing which phone was submitted.
            logger.warning(
                "otp_service: phone fingerprint mismatch correlation_id=%s", correlation_id
            )
            raise OtpPhoneMismatch("Phone number does not match the challenge.")

        if _aware(challenge.expires_at) <= now:
            if challenge.status not in ("expired", "verified", "failed", "cancelled"):
                challenge.status = "expired"
                await db.flush()
            raise OtpExpired("OTP has expired.")

        if challenge.attempt_count >= challenge.max_attempts:
            if challenge.status not in ("failed",):
                challenge.status = "failed"
                await db.flush()
            raise OtpMaxAttemptsExceeded("Too many incorrect OTP attempts.")

        # ── Atomic attempt increment ─────────────────────────────────────────
        # Use an atomic UPDATE so concurrent requests cannot both see
        # attempt_count < max_attempts and both proceed.
        new_count = await repo.increment_attempt_atomic(challenge)

        # Re-check after the atomic increment: another concurrent request may
        # have pushed us to max_attempts simultaneously.
        if new_count > challenge.max_attempts:
            await repo.mark_failed(challenge)
            raise OtpMaxAttemptsExceeded("Too many incorrect OTP attempts.")

        correct = verify_otp_digest(
            submitted_code,
            expected_digest=challenge.otp_digest,
            challenge_id=challenge.id,
            hmac_secret=self._hmac_secret,
        )

        if not correct:
            remaining = challenge.max_attempts - new_count
            if remaining <= 0:
                await repo.mark_failed(challenge)
                raise OtpMaxAttemptsExceeded("Too many incorrect OTP attempts.")
            raise OtpInvalid(remaining)

        await repo.mark_verified(challenge, now=now)
        logger.info(
            "otp_service: challenge verified correlation_id=%s", correlation_id
        )
