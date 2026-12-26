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
- Base URL is a fixed allowlist; it cannot be overridden from user input.
"""
from __future__ import annotations

import logging
from typing import Any

import httpx

from app.providers.sms.base import SmsDeliveryError

logger = logging.getLogger(__name__)

_ALLOWED_BASE_URL = "https://api.iranpayamak.com"
_PATTERN_PATH = "/ws/v1/sms/pattern"
_DEFAULT_TIMEOUT = 15.0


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
        base_url: str = _ALLOWED_BASE_URL,
        timeout_seconds: float = _DEFAULT_TIMEOUT,
        client: httpx.AsyncClient | None = None,
    ) -> None:
        # Validate that the base URL is an allowed endpoint to prevent SSRF.
        if not base_url.startswith(_ALLOWED_BASE_URL):
            raise ValueError(
                f"FARAZ_BASE_URL must start with {_ALLOWED_BASE_URL!r}. "
                "Override is only permitted for the official Faraz endpoint."
            )
        self._api_key = api_key
        self._originator = originator
        self._pattern_code = pattern_code
        self._url = base_url.rstrip("/") + _PATTERN_PATH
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
