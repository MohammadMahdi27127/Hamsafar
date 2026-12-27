"""Faraz SMS pattern-based OTP adapter.

API contract (from architecture doc and Faraz documentation):
  POST https://api.iranpayamak.com/ws/v1/sms/pattern
  Headers: Api-Key: <key>, Content-Type: application/json
  Body:
    {
      "code": "<FARAZ_PATTERN_CODE>",
      "attributes": {"code": "<OTP>"},
      "recipient": "09...",
      "line_number": "<FARAZ_ORIGINATOR>",
      "number_format": "english"
    }
  Documented success: HTTP 201, body {"status": "success", "data": ..., "messages": ...}

Delivery classification (see :mod:`app.providers.sms.base`):
- DELIVERED: a 2xx response whose JSON body carries a documented success
  indicator (``status == "success"``; the documented form).  The documented
  status code is 201, but a successful body on another 2xx code is accepted
  so a benign status-code variation cannot turn a delivered SMS into a
  hard failure.
- REJECTED: an explicit provider rejection — HTTP 4xx, or a 2xx body that
  explicitly signals failure.  Never retried automatically.
- UNKNOWN: timeout, connection loss, 5xx, redirect, malformed JSON, or a
  2xx body without a recognized success indicator.  A timeout after the
  request was transmitted is NOT proof the SMS was not sent, so UNKNOWN is
  never treated as a definite failure and is never auto-retried.

Security rules:
- API key, originator, and pattern code are NEVER logged.
- OTP code is NEVER logged.
- Recipient number is logged only as a masked prefix.
- Provider response body is never forwarded to callers or logged.
- Base URL is validated by parsing the actual hostname to prevent SSRF via
  lookalike domains, URL tricks, alternate ports, or HTTP downgrades.
"""
from __future__ import annotations

import logging
from typing import Any
from urllib.parse import urlparse

import httpx

from app.providers.sms.base import SmsDeliveryStatus, SmsSendResult

logger = logging.getLogger(__name__)

_ALLOWED_HOST = "api.iranpayamak.com"
_ALLOWED_SCHEME = "https"
_PATTERN_PATH = "/ws/v1/sms/pattern"
_DEFAULT_TIMEOUT = 15.0

# Documented success status code; other 2xx codes are tolerated only when
# the body carries an explicit documented success indicator.
_DOCUMENTED_SUCCESS_CODE = 201

# Explicit failure indicators in a provider body (lower-cased).
_FAILURE_STATUS_VALUES = {"error", "failed", "fail", "failure", "rejected", "invalid"}


def _validate_base_url(url: str) -> str:
    """Parse and validate the Faraz base URL.

    Rejects:
    - Non-HTTPS schemes (prevents HTTP downgrade).
    - Any host other than exactly ``api.iranpayamak.com`` (prevents SSRF via
      lookalike domains such as api.iranpayamak.com.evil.com or
      api.iranpayamak.com@evil.com).
    - Explicit non-standard ports.
    - User-info components (URL credential injection).
    - Non-empty paths in the base URL.

    Returns the normalized base URL with trailing slash removed.
    """
    parsed = urlparse(url)

    if parsed.scheme != _ALLOWED_SCHEME:
        raise ValueError(
            f"FARAZ_BASE_URL scheme must be '{_ALLOWED_SCHEME}', got {parsed.scheme!r}."
        )
    if parsed.hostname != _ALLOWED_HOST:
        raise ValueError(
            f"FARAZ_BASE_URL host must be exactly '{_ALLOWED_HOST}', got {parsed.hostname!r}."
        )
    if parsed.port is not None:
        raise ValueError(
            f"FARAZ_BASE_URL must not specify a non-standard port, got {parsed.port!r}."
        )
    if parsed.username or parsed.password:
        raise ValueError("FARAZ_BASE_URL must not contain user-info credentials.")
    if parsed.path and parsed.path not in ("", "/"):
        raise ValueError(
            f"FARAZ_BASE_URL must not include a path component, got {parsed.path!r}."
        )
    return f"{_ALLOWED_SCHEME}://{_ALLOWED_HOST}"


def _body_success_indicator(body: Any) -> bool | None:
    """Return True/False for an explicit success/failure indicator, else None.

    Only documented, provider-level ``status`` values are interpreted; the
    function never guesses success from an arbitrary 2xx response.
    """
    if not isinstance(body, dict):
        return None
    status = body.get("status")
    if isinstance(status, str):
        normalized = status.strip().lower()
        if normalized == "success":
            return True
        if normalized in _FAILURE_STATUS_VALUES:
            return False
        return None
    if isinstance(status, bool):
        return status
    if isinstance(status, int) and not isinstance(status, bool):
        # Some deployments document 1/0 for success/failure.
        return status == 1
    return None


def _extract_message_id(body: Any) -> str | None:
    """Extract a provider message reference only if the body documents one."""
    if not isinstance(body, dict):
        return None
    for key in ("message_id", "messageId", "data"):
        value = body.get(key)
        if isinstance(value, str) and value.strip():
            return value.strip()
    return None


def _rejection_category(status_code: int) -> str:
    if status_code in (401, 403):
        return "provider_auth_error"
    if status_code == 429:
        return "provider_rate_limited"
    return "provider_rejected"


class FarazSmsProvider:
    """Async Faraz SMS provider using a shared httpx.AsyncClient.

    Instantiate once and reuse across requests (the client manages
    connection pooling).  Call :meth:`aclose` on application shutdown.
    """

    def __init__(
        self,
        *,
        api_key: str,
        originator: str,
        pattern_code: str,
        base_url: str = f"{_ALLOWED_SCHEME}://{_ALLOWED_HOST}",
        timeout_seconds: float = _DEFAULT_TIMEOUT,
        client: httpx.AsyncClient | None = None,
    ) -> None:
        # Strict hostname validation prevents SSRF.
        validated_base = _validate_base_url(base_url)
        self._api_key = api_key
        self._originator = originator
        self._pattern_code = pattern_code
        self._url = validated_base + _PATTERN_PATH
        self._timeout = timeout_seconds
        self._client = client or httpx.AsyncClient(timeout=timeout_seconds)
        self._own_client = client is None

    async def send_otp(self, *, recipient_national: str, otp_code: str) -> SmsSendResult:
        """Send OTP via Faraz pattern SMS and classify the delivery outcome.

        ``recipient_national`` must be in national format (``09...``).
        ``otp_code`` is used exactly once to build the payload and is
        never stored or logged.  Never raises for an ambiguous delivery.
        """
        masked = (
            recipient_national[:4] + "***"
            if len(recipient_national) >= 4
            else "***"
        )
        logger.info("faraz_sms: dispatching OTP recipient_prefix=%s", masked)

        payload: dict[str, Any] = {
            "code": self._pattern_code,
            "attributes": {"code": otp_code},
            "recipient": recipient_national,
            "line_number": self._originator,
            "number_format": "english",
        }
        headers = {
            "Api-Key": self._api_key,
            "Content-Type": "application/json",
            "Accept": "application/json",
        }

        try:
            response = await self._client.post(
                self._url, json=payload, headers=headers, follow_redirects=False
            )
        except httpx.TimeoutException:
            # Timeout after transmission: the SMS may have been sent.
            logger.warning("faraz_sms: request timeout recipient_prefix=%s", masked)
            return SmsSendResult(
                status=SmsDeliveryStatus.UNKNOWN,
                failure_category="provider_timeout",
                retryable=True,
            )
        except httpx.RequestError as exc:
            # Connection loss: outcome is ambiguous.
            logger.warning(
                "faraz_sms: network error type=%s recipient_prefix=%s",
                type(exc).__name__,
                masked,
            )
            return SmsSendResult(
                status=SmsDeliveryStatus.UNKNOWN,
                failure_category="provider_unavailable",
                retryable=True,
            )

        status_code = response.status_code

        # Explicit provider rejection (4xx): the request was refused.
        if 400 <= status_code < 500:
            logger.warning(
                "faraz_sms: rejected status=%s recipient_prefix=%s",
                status_code,
                masked,
            )
            return SmsSendResult(
                status=SmsDeliveryStatus.REJECTED,
                failure_category=_rejection_category(status_code),
                retryable=False,
            )

        # Redirects are not followed; the API is a fixed endpoint.
        if 300 <= status_code < 400:
            logger.warning(
                "faraz_sms: unexpected redirect status=%s recipient_prefix=%s",
                status_code,
                masked,
            )
            return SmsSendResult(
                status=SmsDeliveryStatus.UNKNOWN,
                failure_category="provider_invalid_response",
                retryable=False,
            )

        # 5xx after transmission is ambiguous: the message may have been sent.
        if status_code >= 500:
            logger.warning(
                "faraz_sms: server error status=%s recipient_prefix=%s",
                status_code,
                masked,
            )
            return SmsSendResult(
                status=SmsDeliveryStatus.UNKNOWN,
                failure_category="provider_unavailable",
                retryable=True,
            )

        # 2xx: interpret the body without ever trusting an arbitrary 2xx.
        try:
            body = response.json()
        except Exception:  # noqa: BLE001 - malformed body boundary
            logger.warning(
                "faraz_sms: invalid response body recipient_prefix=%s", masked
            )
            return SmsSendResult(
                status=SmsDeliveryStatus.UNKNOWN,
                failure_category="provider_invalid_response",
                retryable=False,
            )

        indicator = _body_success_indicator(body)
        if indicator is True:
            logger.info("faraz_sms: delivery accepted recipient_prefix=%s", masked)
            return SmsSendResult(
                status=SmsDeliveryStatus.DELIVERED,
                provider_message_id=_extract_message_id(body),
            )
        if indicator is False:
            logger.warning(
                "faraz_sms: provider reported failure status=%s recipient_prefix=%s",
                status_code,
                masked,
            )
            return SmsSendResult(
                status=SmsDeliveryStatus.REJECTED,
                failure_category="provider_rejected",
                retryable=False,
            )

        # 2xx without a recognized success indicator: ambiguous, not a
        # definite failure.  The documented success code (201) is noted so
        # operators can distinguish this case in logs.
        logger.warning(
            "faraz_sms: ambiguous response status=%s documented=%s recipient_prefix=%s",
            status_code,
            status_code == _DOCUMENTED_SUCCESS_CODE,
            masked,
        )
        return SmsSendResult(
            status=SmsDeliveryStatus.UNKNOWN,
            failure_category="provider_invalid_response",
            retryable=False,
        )

    async def aclose(self) -> None:
        if self._own_client:
            await self._client.aclose()
