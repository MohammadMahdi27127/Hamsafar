"""Fake SMS provider for development and unit testing.

Records the most recent call so tests can assert delivery without
touching any real SMS gateway.  Never used in production.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass, field

from app.providers.sms.base import SmsDeliveryStatus, SmsSendResult

logger = logging.getLogger(__name__)


@dataclass
class FakeSmsProvider:
    """In-memory SMS stub.

    Injection knobs:
    - ``should_fail=True``       → classify the dispatch as failed.
    - ``fail_unknown=True``      → classify the failure as UNKNOWN
                                   (ambiguous/timeout) instead of REJECTED.
    - ``fail_retryable=True``    → mark a REJECTED failure as retryable.
    """

    should_fail: bool = False
    fail_retryable: bool = False
    fail_unknown: bool = False

    # Test introspection: list of (recipient_national, otp_code) tuples.
    # NOTE: otp_code is recorded ONLY for test-assertion purposes; this
    # provider must never be enabled in production.
    deliveries: list[tuple[str, str]] = field(default_factory=list)

    async def send_otp(self, *, recipient_national: str, otp_code: str) -> SmsSendResult:
        if self.should_fail:
            if self.fail_unknown:
                return SmsSendResult(
                    status=SmsDeliveryStatus.UNKNOWN,
                    failure_category="provider_timeout",
                    retryable=True,
                )
            return SmsSendResult(
                status=SmsDeliveryStatus.REJECTED,
                failure_category="provider_rejected",
                retryable=self.fail_retryable,
            )
        self.deliveries.append((recipient_national, otp_code))
        logger.debug(
            "fake_sms_provider: delivery recorded recipient_prefix=%s",
            recipient_national[:4] + "***" if len(recipient_national) >= 4 else "***",
        )
        return SmsSendResult(status=SmsDeliveryStatus.DELIVERED)
