"""Abstract SMS provider interface and delivery-result classification.

Domain / identity code depends only on this protocol; no concrete
provider details leak into authentication logic.

Delivery is classified into three outcomes so the OTP service can never
mistake an ambiguous provider result for a hard failure (and vice versa):

- ``DELIVERED``: the provider returned its documented success response.
- ``REJECTED`` : the provider explicitly rejected the request.
- ``UNKNOWN``  : timeout, connection loss, malformed/ambiguous response.

A timeout after the request was transmitted is NOT proof that the SMS was
not sent; callers must treat ``UNKNOWN`` conservatively and never auto-retry
a possibly-delivered OTP.
"""
from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from typing import Protocol


class SmsDeliveryStatus(str, Enum):
    """Classification of an OTP dispatch attempt."""

    DELIVERED = "delivered"
    REJECTED = "rejected"
    UNKNOWN = "unknown"


@dataclass(frozen=True)
class SmsSendResult:
    """Structured outcome of a single OTP dispatch attempt.

    Attributes:
        status: the delivery classification.
        failure_category: an internal, safe category string for logging
            (e.g. ``provider_timeout``, ``provider_rejected``); never a raw
            provider body.
        retryable: whether a controlled retry may be appropriate.  This is a
            hint only; the caller owns the retry policy and must never
            auto-retry a possibly-delivered OTP.
        provider_message_id: the provider message reference, only when the
            official response actually contains one.
    """

    status: SmsDeliveryStatus
    failure_category: str | None = None
    retryable: bool = False
    provider_message_id: str | None = None

    @property
    def delivered(self) -> bool:
        return self.status is SmsDeliveryStatus.DELIVERED

    @property
    def rejected(self) -> bool:
        return self.status is SmsDeliveryStatus.REJECTED

    @property
    def unknown(self) -> bool:
        return self.status is SmsDeliveryStatus.UNKNOWN


class SmsDeliveryError(Exception):
    """Legacy hard-failure signal.

    Retained for compatibility with code paths that treat an unambiguously
    failed dispatch as an exception.  New providers should return an
    :class:`SmsSendResult` so ``UNKNOWN`` outcomes are not lost.

    Attributes:
        retryable: True if a transient failure (timeout, 5xx) suggests a
            retry may succeed.  False for permanent configuration errors
            or hard rejections (4xx, missing credentials).
    """

    def __init__(self, message: str, *, retryable: bool = False) -> None:
        super().__init__(message)
        self.retryable = retryable


class SmsProvider(Protocol):
    """Async protocol for OTP SMS delivery.

    Implementations must NOT log the OTP code, the full recipient number,
    or provider API credentials.  Callers own rate-limiting and retry
    decisions; providers should not silently retry on their own.
    """

    async def send_otp(
        self,
        *,
        recipient_national: str,
        otp_code: str,
    ) -> SmsSendResult:
        """Send ``otp_code`` to ``recipient_national`` (e.g. ``09121234567``).

        Returns an :class:`SmsSendResult` classifying the outcome.  Must not
        raise for an ambiguous (``UNKNOWN``) delivery.  The ``otp_code`` must
        never be written to any log or persistent store inside this method.
        """
        ...
