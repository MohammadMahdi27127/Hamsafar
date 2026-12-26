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
from app.providers.sms.base import SmsDeliveryError, SmsProvider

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

    async def get_by_correlation_id(self, correlation_id: uuid.UUID) -> OtpChallenge | None:
        from sqlalchemy import select
        result = await self._session.execute(
            select(OtpChallenge)
            .where(OtpChallenge.correlation_id == correlation_id)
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

    async def increment_attempt(self, challenge: OtpChallenge) -> None:
        challenge.attempt_count += 1
        await self._session.flush()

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

    async def request_otp(
        self,
        *,
        db: AsyncSession,
        canonical_phone: str,
        national_phone: str,
        request_metadata: str | None = None,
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

        # Create the challenge record (digest stored, raw code discarded after).
        challenge = await repo.create(
            phone_fingerprint=fingerprint,
            otp_digest="PLACEHOLDER",  # patched below after we have the id
            max_attempts=self._max_attempts,
            expires_at=expires_at,
            resend_after=resend_after,
            now=now,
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

        # Dispatch SMS.
        await repo.mark_sending(challenge)
        try:
            await self._provider.send_otp(
                recipient_national=national_phone,
                otp_code=otp_code,
            )
        except SmsDeliveryError as exc:
            # Mark the challenge as failed so the user can request another.
            challenge.status = "failed"
            await db.flush()
            logger.warning(
                "otp_service: SMS delivery failed phone_prefix=%s retryable=%s",
                mask_phone(canonical_phone),
                exc.retryable,
            )
            raise SmsSendError(str(exc), retryable=exc.retryable) from exc
        finally:
            # Ensure otp_code is not referenced further (Python GC hint).
            del otp_code

        await repo.mark_sent(challenge, now=now)
        logger.info(
            "otp_service: challenge created phone_prefix=%s correlation_id=%s",
            mask_phone(canonical_phone),
            challenge.correlation_id,
        )

        return OtpRequestResult(
            correlation_id=challenge.correlation_id,
            resend_after=resend_after,
            expires_at=expires_at,
        )

    async def verify_otp(
        self,
        *,
        db: AsyncSession,
        correlation_id: uuid.UUID,
        submitted_code: str,
    ) -> None:
        """Verify the submitted OTP against the challenge.

        On success the challenge is consumed (status=verified) and
        the caller is responsible for creating the user/session.

        Raises:
            OtpChallengeNotFound: correlation_id is unknown or not active.
            OtpExpired: challenge TTL has elapsed.
            OtpMaxAttemptsExceeded: too many incorrect attempts.
            OtpInvalid: code is incorrect.
        """
        now = self._now()
        repo = OtpChallengeRepository(db)
        challenge = await repo.get_by_correlation_id(correlation_id)

        if challenge is None or challenge.status not in ("pending", "sending", "sent"):
            raise OtpChallengeNotFound("OTP challenge not found or already consumed.")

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

        # Increment attempt count before verifying (prevents time-of-check
        # / time-of-use window where concurrent requests both see attempt=0).
        await repo.increment_attempt(challenge)

        correct = verify_otp_digest(
            submitted_code,
            expected_digest=challenge.otp_digest,
            challenge_id=challenge.id,
            hmac_secret=self._hmac_secret,
        )

        if not correct:
            remaining = challenge.max_attempts - challenge.attempt_count
            if remaining <= 0:
                await repo.mark_failed(challenge)
                raise OtpMaxAttemptsExceeded("Too many incorrect OTP attempts.")
            raise OtpInvalid(remaining)

        await repo.mark_verified(challenge, now=now)
        logger.info(
            "otp_service: challenge verified correlation_id=%s", correlation_id
        )
