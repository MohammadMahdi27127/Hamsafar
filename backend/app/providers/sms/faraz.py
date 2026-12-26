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
  Success: HTTP 201, body {"status": "success", "data": ..., "messages": ...}

Security rules:
- API key, originator, and pattern code are NEVER logged.
- OTP code is NEVER logged.
- Recipient number is logged only as a masked prefix.
- Provider response body is validated but never forwarded to callers.
- Base URL is validated by parsing the actual hostname to prevent SSRF via
  lookalike domains, URL tricks, alternate ports, or HTTP downgrades.
"""
from __future__ import annotations

import logging
from typing import Any
from urllib.parse import urlparse

import httpx

from app.providers.sms.base import SmsDeliveryError

logger = logging.getLogger(__name__)

_ALLOWED_HOST = "api.iranpayamak.com"
_ALLOWED_SCHEME = "https"
_PATTERN_PATH = "/ws/v1/sms/pattern"
_DEFAULT_TIMEOUT = 15.0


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

    async def send_otp(self, *, recipient_national: str, otp_code: str) -> None:
        """Send OTP via Faraz pattern SMS.

        ``recipient_national`` must be in national format (``09...``).
        ``otp_code`` is used exactly once to build the payload and is
        never stored or logged.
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
                self._url, json=payload, headers=headers
            )
        except httpx.TimeoutException as exc:
            logger.warning("faraz_sms: request timeout recipient_prefix=%s", masked)
            raise SmsDeliveryError(
                "Faraz SMS request timed out.", retryable=True
            ) from exc
        except httpx.RequestError as exc:
            logger.warning(
                "faraz_sms: network error type=%s recipient_prefix=%s",
                type(exc).__name__,
                masked,
            )
            raise SmsDeliveryError(
                "Faraz SMS network error.", retryable=True
            ) from exc

        # Validate HTTP status (expect 201).
        if response.status_code != 201:
            retryable = response.status_code >= 500
            logger.warning(
                "faraz_sms: unexpected status=%s recipient_prefix=%s",
                response.status_code,
                masked,
            )
            raise SmsDeliveryError(
                f"Faraz SMS returned HTTP {response.status_code}.",
                retryable=retryable,
            )

        # Validate response body.
        try:
            body = response.json()
            status = body.get("status", "")
        except Exception:  # noqa: BLE001
            logger.warning(
                "faraz_sms: invalid response body recipient_prefix=%s", masked
            )
            raise SmsDeliveryError(
                "Faraz SMS response was not valid JSON.", retryable=False
            )

        if status != "success":
            logger.warning(
                "faraz_sms: provider rejected delivery status=%s recipient_prefix=%s",
                status,
                masked,
            )
            raise SmsDeliveryError(
                f"Faraz SMS provider rejected delivery (status={status!r}).",
                retryable=False,
            )

        logger.info("faraz_sms: delivery accepted recipient_prefix=%s", masked)

    async def aclose(self) -> None:
        if self._own_client:
            await self._client.aclose()
