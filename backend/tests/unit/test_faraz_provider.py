"""Faraz SMS adapter delivery-classification tests.

Exercises the real ``FarazSmsProvider.send_otp`` classification logic over a
mocked HTTP transport.  No real network call is ever made and no real SMS is
sent.

Covers the documented contract and its safe variations:
- DELIVERED: documented success (HTTP 201 + ``status=success``) and a
  tolerated success body on another 2xx code.
- REJECTED: HTTP 4xx and an explicit failure ``status`` on a 2xx body.
- UNKNOWN: timeout, connection loss, 5xx, redirect, malformed JSON, and a
  2xx body without a recognized success indicator.
- Request shape: method, path, ``Api-Key`` header, and payload fields.
"""
from __future__ import annotations

import httpx
import pytest

from app.providers.sms.base import SmsDeliveryStatus
from app.providers.sms.faraz import FarazSmsProvider


def _provider(handler) -> FarazSmsProvider:
    client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    return FarazSmsProvider(
        api_key="secret-api-key",
        originator="30001234",
        pattern_code="pattern-uid",
        client=client,
    )


async def _send(handler):
    provider = _provider(handler)
    try:
        return await provider.send_otp(
            recipient_national="09121234567", otp_code="123456"
        )
    finally:
        await provider.aclose()


# ── DELIVERED ────────────────────────────────────────────────────────────────

@pytest.mark.asyncio
async def test_documented_success_is_delivered():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(201, json={"status": "success", "data": 0, "messages": "ok"})

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.DELIVERED
    assert result.delivered


@pytest.mark.asyncio
async def test_success_body_on_other_2xx_is_delivered():
    """A benign status-code variation must not turn a delivered SMS into a failure."""
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json={"status": "success"})

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.DELIVERED


@pytest.mark.asyncio
async def test_success_status_is_case_insensitive():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(201, json={"status": "SUCCESS"})

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.DELIVERED


# ── REJECTED ─────────────────────────────────────────────────────────────────

@pytest.mark.asyncio
async def test_http_400_is_rejected_non_retryable():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(400, json={"status": "error", "message": "bad"})

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.REJECTED
    assert result.retryable is False
    assert result.failure_category == "provider_rejected"


@pytest.mark.asyncio
async def test_http_401_is_auth_error_rejected():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(401, json={"message": "unauthorized"})

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.REJECTED
    assert result.failure_category == "provider_auth_error"


@pytest.mark.asyncio
async def test_2xx_body_failure_status_is_rejected():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json={"status": "failed"})

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.REJECTED


# ── UNKNOWN ──────────────────────────────────────────────────────────────────

@pytest.mark.asyncio
async def test_timeout_is_unknown_not_failure():
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.TimeoutException("timed out", request=request)

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.UNKNOWN
    assert result.delivered is False and result.rejected is False
    assert result.retryable is True


@pytest.mark.asyncio
async def test_connection_error_is_unknown():
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("connection refused", request=request)

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.UNKNOWN


@pytest.mark.asyncio
async def test_http_500_is_unknown():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(500, text="gateway error")

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.UNKNOWN


@pytest.mark.asyncio
async def test_redirect_is_unknown():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(302, headers={"Location": "https://evil.example"})

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.UNKNOWN


@pytest.mark.asyncio
async def test_malformed_json_on_2xx_is_unknown():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(201, text="not-json{")

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.UNKNOWN


@pytest.mark.asyncio
async def test_2xx_without_success_indicator_is_unknown():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(201, json={"data": 0})

    result = await _send(handler)
    assert result.status is SmsDeliveryStatus.UNKNOWN


# ── Request shape ────────────────────────────────────────────────────────────

@pytest.mark.asyncio
async def test_request_shape_method_path_headers_payload():
    import json

    captured: dict = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["method"] = request.method
        captured["url"] = str(request.url)
        captured["api_key"] = request.headers.get("Api-Key")
        captured["body"] = json.loads(request.content.decode("utf-8"))
        return httpx.Response(201, json={"status": "success"})

    result = await _send(handler)
    assert result.delivered
    assert captured["method"] == "POST"
    assert captured["url"] == "https://api.iranpayamak.com/ws/v1/sms/pattern"
    assert captured["api_key"] == "secret-api-key"
    body = captured["body"]
    assert body["code"] == "pattern-uid"
    assert body["attributes"] == {"code": "123456"}
    assert body["recipient"] == "09121234567"
    assert body["line_number"] == "30001234"
    assert body["number_format"] == "english"
    assert "schedule" not in body
