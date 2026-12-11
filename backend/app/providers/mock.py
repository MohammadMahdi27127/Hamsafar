"""In-process Mock Provider (Phase 4).

Deterministic, scriptable provider sufficient for end-to-end Agent Runtime
tests without any external AI service. Supports scripted failures and
delays so timeout/failure normalization in the gateway is testable.
No network, no credentials, no randomness.
"""
from __future__ import annotations

import asyncio
from collections.abc import AsyncIterator

from app.providers.base import (
    ProviderRequest,
    ProviderResponse,
)


class MockProvider:
    """Plays back a script of outcomes, one per complete() call.

    Script entries:
    - ProviderResponse ........ returned as-is
    - Exception instance ...... raised (gateway must normalize it)
    - ("delay", seconds, ProviderResponse|Exception) ... sleeps, then acts
    When the script is exhausted, returns the default text response.
    """

    name = "mock"

    def __init__(
        self,
        script: list | None = None,
        *,
        default_text: str = "mock response",
        delay_seconds: float = 0.0,
    ):
        self._script = list(script or [])
        self._default_text = default_text
        self._delay = delay_seconds
        self.requests: list[ProviderRequest] = []

    async def complete(self, request: ProviderRequest) -> ProviderResponse:
        self.requests.append(request)
        await asyncio.sleep(self._delay)
        if not self._script:
            return ProviderResponse(text=self._default_text, model_ref="mock")
        entry = self._script.pop(0)
        if isinstance(entry, tuple) and entry and entry[0] == "delay":
            _, seconds, entry = entry
            await asyncio.sleep(seconds)
        if isinstance(entry, Exception):
            raise entry
        if not isinstance(entry, ProviderResponse):
            raise TypeError(f"MockProvider script entry must be ProviderResponse/Exception, got {type(entry).__name__}")
        return entry

    async def stream(self, request: ProviderRequest) -> AsyncIterator[str]:
        # Record the request like complete(), deliver the scripted text
        # (or default) in word deltas. Streaming never yields tool calls.
        self.requests.append(request)
        if self._script and isinstance(self._script[0], ProviderResponse):
            entry = self._script.pop(0)
            text = entry.text or ""
        elif self._script and isinstance(self._script[0], Exception):
            raise self._script.pop(0)
        else:
            text = self._default_text
        for word in text.split(" "):
            if word:
                yield word + " "
