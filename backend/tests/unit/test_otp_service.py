"""Unit tests for OTP service, phone normalization, and Faraz SMS adapter."""
from __future__ import annotations

import hashlib
import hmac
import secrets
import uuid
from datetime import datetime, timedelta, timezone
from unittest.mock import AsyncMock, MagicMock, patch

import pytest

from app.domains.identity.otp_service import (
    DEFAULT_OTP_MAX_ATTEMPTS,
    DEFAULT_OTP_RESEND_COOLDOWN_SECONDS,
    DEFAULT_OTP_TTL_SECONDS,
    OtpChallengeNotFound,
    OtpExpired,
    OtpInvalid,
    OtpMaxAttemptsExceeded,
    OtpService,
    OtpTooSoon,
    SmsSendError,
    compute_otp_digest,
    compute_phone_fingerprint,
    generate_otp_code,
    verify_otp_digest,
)
from app.domains.identity.phone import (
    normalize_phone_number,
    phone_to_national_format,
    mask_phone,
)
from app.providers.sms.base import SmsDeliveryError
from app.providers.sms.fake import FakeSmsProvider


# ---------------------------------------------------------------------------
# Phone normalization tests
# ---------------------------------------------------------------------------

class TestPhoneNormalization:
    def test_national_format(self):
        assert normalize_phone_number("09121234567") == "+989121234567"

    def test_national_without_zero(self):
        assert normalize_phone_number("9121234567") == "+989121234567"

    def test_e164_format(self):
        assert normalize_phone_number("+989121234567") == "+989121234567"

    def test_idd_prefix_0098(self):
        assert normalize_phone_number("00989121234567") == "+989121234567"

    def test_country_prefix_without_plus(self):
        assert normalize_phone_number("989121234567") == "+989121234567"

    def test_persian_digits(self):
        assert normalize_phone_number("۰۹۱۲۱۲۳۴۵۶۷") == "+989121234567"

    def test_arabic_digits(self):
        assert normalize_phone_number("٠٩١٢١٢٣٤٥٦٧") == "+989121234567"

    def test_whitespace_stripped(self):
        assert normalize_phone_number("  09121234567  ") == "+989121234567"

    def test_dashes_stripped(self):
        assert normalize_phone_number("0912-123-4567") == "+989121234567"

    def test_invalid_number_raises(self):
        from app.core.errors import ValidationAppError
        with pytest.raises(ValidationAppError):
            normalize_phone_number("1234")

    def test_non_mobile_prefix_raises(self):
        from app.core.errors import ValidationAppError
        with pytest.raises(ValidationAppError):
            normalize_phone_number("02112345678")  # landline

    def test_national_format_conversion(self):
        assert phone_to_national_format("+989121234567") == "09121234567"

    def test_mask_phone(self):
        masked = mask_phone("+989121234567")
        assert "***" in masked
        assert "+9891" in masked


# ---------------------------------------------------------------------------
# OTP crypto tests
# ---------------------------------------------------------------------------

_SECRET = secrets.token_bytes(32)
_CHALLENGE_ID = uuid.uuid4()


class TestOtpCrypto:
    def test_generate_otp_is_six_digits(self):
        for _ in range(20):
            code = generate_otp_code()
            assert len(code) == 6
            assert code.isdigit()

    def test_fingerprint_deterministic(self):
        fp1 = compute_phone_fingerprint("+989121234567", hmac_secret=_SECRET)
        fp2 = compute_phone_fingerprint("+989121234567", hmac_secret=_SECRET)
        assert fp1 == fp2

    def test_different_phones_different_fingerprints(self):
        fp1 = compute_phone_fingerprint("+989121234567", hmac_secret=_SECRET)
        fp2 = compute_phone_fingerprint("+989129999999", hmac_secret=_SECRET)
        assert fp1 != fp2

    def test_digest_deterministic(self):
        d1 = compute_otp_digest("123456", challenge_id=_CHALLENGE_ID, hmac_secret=_SECRET)
        d2 = compute_otp_digest("123456", challenge_id=_CHALLENGE_ID, hmac_secret=_SECRET)
        assert d1 == d2

    def test_different_codes_different_digests(self):
        d1 = compute_otp_digest("123456", challenge_id=_CHALLENGE_ID, hmac_secret=_SECRET)
        d2 = compute_otp_digest("654321", challenge_id=_CHALLENGE_ID, hmac_secret=_SECRET)
        assert d1 != d2

    def test_verify_correct_code(self):
        digest = compute_otp_digest("123456", challenge_id=_CHALLENGE_ID, hmac_secret=_SECRET)
        assert verify_otp_digest(
            "123456",
            expected_digest=digest,
            challenge_id=_CHALLENGE_ID,
            hmac_secret=_SECRET,
        )

    def test_verify_wrong_code(self):
        digest = compute_otp_digest("123456", challenge_id=_CHALLENGE_ID, hmac_secret=_SECRET)
        assert not verify_otp_digest(
            "000000",
            expected_digest=digest,
            challenge_id=_CHALLENGE_ID,
            hmac_secret=_SECRET,
        )


# ---------------------------------------------------------------------------
# FakeSmsProvider tests
# ---------------------------------------------------------------------------

class TestFakeSmsProvider:
    @pytest.mark.asyncio
    async def test_records_delivery(self):
        provider = FakeSmsProvider()
        await provider.send_otp(recipient_national="09121234567", otp_code="123456")
        assert len(provider.deliveries) == 1
        recipient, _ = provider.deliveries[0]
        assert recipient == "09121234567"

    @pytest.mark.asyncio
    async def test_simulates_failure(self):
        provider = FakeSmsProvider(should_fail=True)
        with pytest.raises(SmsDeliveryError):
            await provider.send_otp(recipient_national="09121234567", otp_code="123456")

    @pytest.mark.asyncio
    async def test_retryable_failure(self):
        provider = FakeSmsProvider(should_fail=True, fail_retryable=True)
        with pytest.raises(SmsDeliveryError) as exc_info:
            await provider.send_otp(recipient_national="09121234567", otp_code="123456")
        assert exc_info.value.retryable is True


# ---------------------------------------------------------------------------
# OtpService integration tests (using mock DB session)
# ---------------------------------------------------------------------------

def _now():
    return datetime.now(timezone.utc)


def _make_challenge(*, status="sent", attempt_count=0, max_attempts=5, expires_delta_s=120):
    challenge = MagicMock()
    challenge.id = uuid.uuid4()
    challenge.correlation_id = uuid.uuid4()
    challenge.status = status
    challenge.attempt_count = attempt_count
    challenge.max_attempts = max_attempts
    challenge.expires_at = _now() + timedelta(seconds=expires_delta_s)
    challenge.resend_after = _now() - timedelta(seconds=10)  # already past cooldown
    challenge.otp_digest = compute_otp_digest(
        "123456", challenge_id=challenge.id, hmac_secret=_SECRET
    )
    return challenge


class TestOtpServiceVerify:
    def _service(self, provider=None):
        return OtpService(
            sms_provider=provider or FakeSmsProvider(),
            hmac_secret=_SECRET,
            ttl_seconds=120,
            max_attempts=5,
            resend_cooldown_seconds=60,
        )

    @pytest.mark.asyncio
    async def test_verify_correct_code_marks_verified(self):
        service = self._service()
        challenge = _make_challenge()
        db = AsyncMock()

        async def flush():
            pass

        db.flush = flush

        with patch.object(
            service, "_OtpService__get_repo_by_correlation", create=True
        ):
            # Directly patch the repository method via constructor injection.
            repo = AsyncMock()
            repo.get_by_correlation_id = AsyncMock(return_value=challenge)
            repo.increment_attempt = AsyncMock()
            repo.mark_verified = AsyncMock()
            repo.mark_failed = AsyncMock()

            with patch(
                "app.domains.identity.otp_service.OtpChallengeRepository",
                return_value=repo,
            ):
                await service.verify_otp(
                    db=db,
                    correlation_id=challenge.correlation_id,
                    submitted_code="123456",
                )
                repo.mark_verified.assert_called_once()

    @pytest.mark.asyncio
    async def test_verify_wrong_code_raises_otp_invalid(self):
        service = self._service()
        challenge = _make_challenge(attempt_count=0, max_attempts=5)
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id = AsyncMock(return_value=challenge)
        repo.increment_attempt = AsyncMock(side_effect=lambda c: setattr(c, 'attempt_count', c.attempt_count + 1))
        repo.mark_failed = AsyncMock()
        repo.mark_verified = AsyncMock()

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(OtpInvalid) as exc_info:
                await service.verify_otp(
                    db=db,
                    correlation_id=challenge.correlation_id,
                    submitted_code="000000",
                )
            assert exc_info.value.attempts_remaining >= 0

    @pytest.mark.asyncio
    async def test_verify_expired_raises_otp_expired(self):
        service = self._service()
        challenge = _make_challenge(expires_delta_s=-1)  # already expired
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id = AsyncMock(return_value=challenge)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(OtpExpired):
                await service.verify_otp(
                    db=db,
                    correlation_id=challenge.correlation_id,
                    submitted_code="123456",
                )

    @pytest.mark.asyncio
    async def test_verify_max_attempts_raises(self):
        service = self._service()
        challenge = _make_challenge(attempt_count=5, max_attempts=5)
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id = AsyncMock(return_value=challenge)
        repo.mark_failed = AsyncMock()

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(OtpMaxAttemptsExceeded):
                await service.verify_otp(
                    db=db,
                    correlation_id=challenge.correlation_id,
                    submitted_code="123456",
                )

    @pytest.mark.asyncio
    async def test_verify_not_found_raises(self):
        service = self._service()
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id = AsyncMock(return_value=None)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(OtpChallengeNotFound):
                await service.verify_otp(
                    db=db,
                    correlation_id=uuid.uuid4(),
                    submitted_code="123456",
                )

    @pytest.mark.asyncio
    async def test_request_otp_sms_failure_raises_sms_send_error(self):
        failing_provider = FakeSmsProvider(should_fail=True)
        service = self._service(provider=failing_provider)
        db = AsyncMock()

        challenge = _make_challenge(status="pending")
        repo = AsyncMock()
        repo.get_active_by_fingerprint = AsyncMock(return_value=None)
        repo.cancel_active_for_fingerprint = AsyncMock()
        repo.create = AsyncMock(return_value=challenge)
        repo.mark_sending = AsyncMock()
        repo.mark_sent = AsyncMock()

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(SmsSendError):
                await service.request_otp(
                    db=db,
                    canonical_phone="+989121234567",
                    national_phone="09121234567",
                )

    @pytest.mark.asyncio
    async def test_request_otp_resend_cooldown(self):
        service = self._service()
        db = AsyncMock()

        future_resend = _now() + timedelta(seconds=50)
        existing = _make_challenge(status="sent")
        existing.resend_after = future_resend
        repo = AsyncMock()
        repo.get_active_by_fingerprint = AsyncMock(return_value=existing)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(OtpTooSoon):
                await service.request_otp(
                    db=db,
                    canonical_phone="+989121234567",
                    national_phone="09121234567",
                )
