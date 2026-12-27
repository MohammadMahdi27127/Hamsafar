"""Unit tests for OTP service, phone normalization, Faraz adapter, and security fixes.

Covers:
- Phone normalization (various Iranian formats, Persian/Arabic digits).
- OTP crypto (fingerprint, digest, verify, generate).
- FakeSmsProvider.
- OtpService.verify_otp: phone binding (critical security fix).
- OtpService.verify_otp: attempt counting.
- OtpService.verify_otp: expiry, max-attempts, not-found.
- OtpService.request_otp: resend cooldown, SMS failure.
- Faraz URL validation (strict hostname check, SSRF prevention).
"""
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
    OtpPhoneMismatch,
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
        result = await provider.send_otp(recipient_national="09121234567", otp_code="123456")
        assert result.delivered
        assert len(provider.deliveries) == 1
        recipient, _ = provider.deliveries[0]
        assert recipient == "09121234567"

    @pytest.mark.asyncio
    async def test_simulates_rejection(self):
        provider = FakeSmsProvider(should_fail=True)
        result = await provider.send_otp(recipient_national="09121234567", otp_code="123456")
        assert result.rejected
        assert result.retryable is False

    @pytest.mark.asyncio
    async def test_retryable_rejection(self):
        provider = FakeSmsProvider(should_fail=True, fail_retryable=True)
        result = await provider.send_otp(recipient_national="09121234567", otp_code="123456")
        assert result.rejected
        assert result.retryable is True

    @pytest.mark.asyncio
    async def test_simulates_unknown_delivery(self):
        provider = FakeSmsProvider(should_fail=True, fail_unknown=True)
        result = await provider.send_otp(recipient_national="09121234567", otp_code="123456")
        assert result.unknown
        assert result.delivered is False


# ---------------------------------------------------------------------------
# Faraz URL validation tests (security fix: strict hostname check)
# ---------------------------------------------------------------------------

class TestFarazUrlValidation:
    def _make_provider(self, base_url):
        from app.providers.sms.faraz import FarazSmsProvider
        import httpx
        return FarazSmsProvider(
            api_key="key",
            originator="line",
            pattern_code="uid",
            base_url=base_url,
            client=httpx.AsyncClient(),  # won't be used
        )

    def test_valid_url_accepted(self):
        p = self._make_provider("https://api.iranpayamak.com")
        assert "api.iranpayamak.com" in p._url

    def test_http_rejected(self):
        with pytest.raises(ValueError, match="scheme"):
            self._make_provider("http://api.iranpayamak.com")

    def test_lookalike_subdomain_rejected(self):
        with pytest.raises(ValueError, match="host"):
            self._make_provider("https://api.iranpayamak.com.evil.com")

    def test_userinfo_tricks_rejected(self):
        # e.g. https://api.iranpayamak.com@evil.com
        with pytest.raises(ValueError):
            self._make_provider("https://api.iranpayamak.com@evil.com")

    def test_alternate_port_rejected(self):
        with pytest.raises(ValueError, match="port"):
            self._make_provider("https://api.iranpayamak.com:9999")

    def test_path_in_base_rejected(self):
        with pytest.raises(ValueError, match="path"):
            self._make_provider("https://api.iranpayamak.com/custom")

    def test_trailing_slash_accepted(self):
        # Trailing slash only should not be treated as a meaningful path.
        p = self._make_provider("https://api.iranpayamak.com/")
        assert "api.iranpayamak.com" in p._url

    def test_different_host_rejected(self):
        with pytest.raises(ValueError, match="host"):
            self._make_provider("https://api.otherprovider.com")


# ---------------------------------------------------------------------------
# OtpService integration tests (using mock DB session)
# ---------------------------------------------------------------------------

def _now():
    return datetime.now(timezone.utc)


def _make_challenge(
    *,
    status="sent",
    attempt_count=0,
    max_attempts=5,
    expires_delta_s=120,
    phone="+989121234567",
    secret=None,
):
    _s = secret or _SECRET
    challenge = MagicMock()
    challenge.id = uuid.uuid4()
    challenge.correlation_id = uuid.uuid4()
    challenge.status = status
    challenge.attempt_count = attempt_count
    challenge.max_attempts = max_attempts
    challenge.expires_at = _now() + timedelta(seconds=expires_delta_s)
    challenge.resend_after = _now() - timedelta(seconds=10)  # already past cooldown
    challenge.otp_digest = compute_otp_digest(
        "123456", challenge_id=challenge.id, hmac_secret=_s
    )
    challenge.phone_fingerprint = compute_phone_fingerprint(phone, hmac_secret=_s)
    challenge.purpose = "login"
    return challenge


class TestOtpServiceVerify:
    def _service(self, provider=None, secret=None):
        return OtpService(
            sms_provider=provider or FakeSmsProvider(),
            hmac_secret=secret or _SECRET,
            ttl_seconds=120,
            max_attempts=5,
            resend_cooldown_seconds=60,
        )

    @pytest.mark.asyncio
    async def test_verify_correct_code_marks_verified(self):
        service = self._service()
        phone = "+989121234567"
        challenge = _make_challenge(phone=phone)
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=challenge)
        repo.increment_attempt_atomic = AsyncMock(return_value=1)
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
                canonical_phone=phone,
            )
            repo.mark_verified.assert_called_once()

    @pytest.mark.asyncio
    async def test_phone_mismatch_raises_otp_phone_mismatch(self):
        """CRITICAL: OTP for phone A must not authenticate phone B."""
        service = self._service()
        phone_a = "+989121234567"
        phone_b = "+989129999999"
        challenge = _make_challenge(phone=phone_a)
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=challenge)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(OtpPhoneMismatch):
                await service.verify_otp(
                    db=db,
                    correlation_id=challenge.correlation_id,
                    submitted_code="123456",
                    canonical_phone=phone_b,  # different phone!
                )
            # Must not increment attempt or mark verified for wrong phone.
            repo.increment_attempt_atomic.assert_not_called()
            repo.mark_verified.assert_not_called()

    @pytest.mark.asyncio
    async def test_correct_otp_correct_phone_authenticates(self):
        """OTP for phone A authenticates phone A — positive case."""
        service = self._service()
        phone = "+989121234567"
        challenge = _make_challenge(phone=phone)
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=challenge)
        repo.increment_attempt_atomic = AsyncMock(return_value=1)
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
                canonical_phone=phone,
            )
            repo.mark_verified.assert_called_once()

    @pytest.mark.asyncio
    async def test_purpose_mismatch_raises_not_found(self):
        """A challenge with purpose 'phone_change' cannot be used for 'login'."""
        service = self._service()
        phone = "+989121234567"
        challenge = _make_challenge(phone=phone)
        challenge.purpose = "phone_change"
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=challenge)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(OtpChallengeNotFound):
                await service.verify_otp(
                    db=db,
                    correlation_id=challenge.correlation_id,
                    submitted_code="123456",
                    canonical_phone=phone,
                    purpose="login",
                )

    @pytest.mark.asyncio
    async def test_verify_wrong_code_raises_otp_invalid(self):
        service = self._service()
        phone = "+989121234567"
        challenge = _make_challenge(attempt_count=0, max_attempts=5, phone=phone)
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=challenge)
        repo.increment_attempt_atomic = AsyncMock(return_value=1)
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
                    canonical_phone=phone,
                )
            assert exc_info.value.attempts_remaining >= 0

    @pytest.mark.asyncio
    async def test_verify_expired_raises_otp_expired(self):
        service = self._service()
        phone = "+989121234567"
        challenge = _make_challenge(expires_delta_s=-1, phone=phone)  # already expired
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=challenge)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(OtpExpired):
                await service.verify_otp(
                    db=db,
                    correlation_id=challenge.correlation_id,
                    submitted_code="123456",
                    canonical_phone=phone,
                )

    @pytest.mark.asyncio
    async def test_verify_max_attempts_raises(self):
        service = self._service()
        phone = "+989121234567"
        challenge = _make_challenge(attempt_count=5, max_attempts=5, phone=phone)
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=challenge)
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
                    canonical_phone=phone,
                )

    @pytest.mark.asyncio
    async def test_atomic_increment_exceeding_max_raises(self):
        """When atomic increment pushes count above max, raise OtpMaxAttemptsExceeded."""
        service = self._service()
        phone = "+989121234567"
        # attempt_count=4, max_attempts=5; atomic increment returns 6 (simulating race).
        challenge = _make_challenge(attempt_count=4, max_attempts=5, phone=phone)
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=challenge)
        # Atomic increment returns 6 (above max), simulating a concurrent request.
        repo.increment_attempt_atomic = AsyncMock(return_value=6)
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
                    canonical_phone=phone,
                )
            repo.mark_failed.assert_called_once()

    @pytest.mark.asyncio
    async def test_verify_not_found_raises(self):
        service = self._service()
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=None)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(OtpChallengeNotFound):
                await service.verify_otp(
                    db=db,
                    correlation_id=uuid.uuid4(),
                    submitted_code="123456",
                    canonical_phone="+989121234567",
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
        # Provider explicitly rejected → challenge must be marked failed.
        assert challenge.status == "failed"

    def _repo_for_request(self, challenge):
        repo = AsyncMock()
        repo.get_active_by_fingerprint = AsyncMock(return_value=None)
        repo.cancel_active_for_fingerprint = AsyncMock()
        repo.create = AsyncMock(return_value=challenge)
        repo.mark_sending = AsyncMock()

        async def _mark_sent(ch, *, now):
            ch.status = "sent"

        repo.mark_sent = AsyncMock(side_effect=_mark_sent)
        return repo

    @pytest.mark.asyncio
    async def test_request_otp_delivered_reports_delivered_and_marks_sent(self):
        provider = FakeSmsProvider()
        service = self._service(provider=provider)
        db = AsyncMock()
        challenge = _make_challenge(status="pending")
        repo = self._repo_for_request(challenge)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            result = await service.request_otp(
                db=db,
                canonical_phone="+989121234567",
                national_phone="09121234567",
            )
        assert result.delivery_status == "delivered"
        repo.mark_sent.assert_called_once()
        assert challenge.status == "sent"
        assert len(provider.deliveries) == 1

    @pytest.mark.asyncio
    async def test_request_otp_unknown_keeps_challenge_usable_without_error(self):
        """An ambiguous delivery must NOT be reported as a failure."""
        provider = FakeSmsProvider(should_fail=True, fail_unknown=True)
        service = self._service(provider=provider)
        db = AsyncMock()
        challenge = _make_challenge(status="pending")
        repo = self._repo_for_request(challenge)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            result = await service.request_otp(
                db=db,
                canonical_phone="+989121234567",
                national_phone="09121234567",
            )
        assert result.delivery_status == "unknown"
        # Challenge stays verifiable so a possibly-delivered OTP still works.
        repo.mark_sent.assert_called_once()
        assert challenge.status == "sent"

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

    @pytest.mark.asyncio
    async def test_phone_a_otp_cannot_authenticate_phone_b(self):
        """Regression test: OTP for +98912... must not work for +98913..."""
        service = self._service()
        phone_a = "+989121234567"
        phone_b = "+989131234567"
        challenge = _make_challenge(phone=phone_a)
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=challenge)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            # Attempt to verify with phone_b but the challenge belongs to phone_a.
            with pytest.raises(OtpPhoneMismatch):
                await service.verify_otp(
                    db=db,
                    correlation_id=challenge.correlation_id,
                    submitted_code="123456",  # correct OTP for phone_a
                    canonical_phone=phone_b,
                )

    @pytest.mark.asyncio
    async def test_verified_challenge_cannot_be_reused(self):
        """A consumed challenge must reject subsequent verification."""
        service = self._service()
        phone = "+989121234567"
        challenge = _make_challenge(status="verified", phone=phone)
        db = AsyncMock()

        repo = AsyncMock()
        repo.get_by_correlation_id_for_update = AsyncMock(return_value=challenge)

        with patch(
            "app.domains.identity.otp_service.OtpChallengeRepository",
            return_value=repo,
        ):
            with pytest.raises(OtpChallengeNotFound):
                await service.verify_otp(
                    db=db,
                    correlation_id=challenge.correlation_id,
                    submitted_code="123456",
                    canonical_phone=phone,
                )
