"""Arvan provider adapter — ISOLATED, not implemented (Phase 4 hold).

The actual Arvan model identifier and protocol details are BLOCKED (B-04):
model slug, tool-calling behavior, limits and error shapes are unconfirmed.
Per Phase 4 instructions this adapter must not invent Arvan-specific
protocol behavior, so every call fails closed with
PROVIDER_NOT_CONFIGURED until the architect supplies the confirmed details.
Nothing here reads secrets or performs network I/O.
"""
from __future__ import annotations

from collections.abc import AsyncIterator

from app.providers.base import (
    PROVIDER_NOT_CONFIGURED,
    ProviderRequest,
    ProviderResponse,
    ProviderUnavailableError,
)


class ArvanProvider:
    name = "arvan"

    async def complete(self, request: ProviderRequest) -> ProviderResponse:
        raise ProviderUnavailableError(
            "Arvan adapter is not configured: model identifier and protocol "
            "details are unresolved (B-04). Use MockProvider locally.",
            retryable=False,
            code=PROVIDER_NOT_CONFIGURED,
        )

    async def stream(self, request: ProviderRequest) -> AsyncIterator[str]:
        raise ProviderUnavailableError(
            "Arvan adapter is not configured (B-04).",
            retryable=False,
            code=PROVIDER_NOT_CONFIGURED,
        )
        yield  # pragma: no cover
