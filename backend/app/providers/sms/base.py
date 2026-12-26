"""Abstract SMS provider interface.

Domain / identity code depends only on this protocol; no concrete
provider details leak into authentication logic.
"""
from __future__ import annotations

from typing import Protocol


class SmsDeliveryError(Exception):
    """Raised by a provider when an OTP SMS cannot be delivered.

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
    ) -> None:
        """Send ``otp_code`` to ``recipient_national`` (e.g. ``09121234567``).

        Raises :class:`SmsDeliveryError` on failure.  Never raises for
        success.  The ``otp_code`` must never be written to any log or
        persistent store inside this method.
        """
        ...
