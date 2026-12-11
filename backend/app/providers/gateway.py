"""Provider Gateway (Phase 4).

Single choke point between the Central Agent and any AI provider:
- enforces a timeout on every provider call,
- normalizes every provider failure into the canonical ProviderError codes,
- validates the *shape* of responses (a response with no primary outcome or
  several primaries, non-dict tool arguments, etc. is a protocol error),
- never interprets provider output as authorization.

The gateway does not call Arvan or any real service by itself; the injected
provider decides that. With MockProvider it is fully local/testable.
"""
from __future__ import annotations

import asyncio
import logging
from collections.abc import AsyncIterator

from app.providers.base import (
    AIProvider,
    ProviderError,
    ProviderProtocolError,
    ProviderRequest,
    ProviderResponse,
    ProviderTimeoutError,
    ProviderUnavailableError,
    ToolCallProposal,
)

logger = logging.getLogger(__name__)


class ProviderGateway:
    def __init__(self, provider: AIProvider, *, timeout_seconds: float = 60.0):
        if timeout_seconds <= 0:
            raise ValueError("timeout_seconds must be positive")
        self._provider = provider
        self._timeout = timeout_seconds

    @property
    def provider_name(self) -> str:
        return getattr(self._provider, "name", type(self._provider).__name__)

    async def complete(self, request: ProviderRequest) -> ProviderResponse:
        try:
            response = await asyncio.wait_for(
                self._provider.complete(request), timeout=self._timeout
            )
        except asyncio.TimeoutError:
            raise ProviderTimeoutError(
                f"AI provider '{self.provider_name}' did not respond within {self._timeout:g}s."
            ) from None
        except ProviderError:
            raise
        except Exception as exc:  # normalize anything else; never leak raw payloads
            logger.warning("provider_error provider=%s type=%s", self.provider_name, type(exc).__name__)
            raise ProviderUnavailableError(
                f"AI provider '{self.provider_name}' failed ({type(exc).__name__})."
            ) from None
        return self._validate(response)

    async def stream(self, request: ProviderRequest) -> AsyncIterator[str]:
        """Streaming boundary passthrough with per-chunk timeout and the
        same error normalization. Yields text deltas only."""
        iterator = self._provider.stream(request)
        try:
            while True:
                try:
                    chunk = await asyncio.wait_for(iterator.__anext__(), timeout=self._timeout)
                except StopAsyncIteration:
                    break
                except asyncio.TimeoutError:
                    raise ProviderTimeoutError(
                        f"AI provider '{self.provider_name}' stream stalled."
                    ) from None
                yield chunk
        except ProviderError:
            raise
        except Exception as exc:
            logger.warning("provider_stream_error provider=%s type=%s", self.provider_name, type(exc).__name__)
            raise ProviderUnavailableError(
                f"AI provider '{self.provider_name}' stream failed ({type(exc).__name__})."
            ) from None

    @staticmethod
    def _validate(response: object) -> ProviderResponse:
        if not isinstance(response, ProviderResponse):
            raise ProviderProtocolError("Provider returned a non-response object.")
        if response.primary_outcome() == "malformed":
            raise ProviderProtocolError(
                "Provider response must contain exactly one outcome: text, "
                "tool calls, or a clarification request."
            )
        for call in response.tool_calls:
            if not isinstance(call, ToolCallProposal):
                raise ProviderProtocolError("Provider returned a malformed tool proposal.")
            if not call.tool_name or not isinstance(call.tool_name, str):
                raise ProviderProtocolError("Tool proposal is missing its tool name.")
            if not call.tool_version or not isinstance(call.tool_version, str):
                raise ProviderProtocolError("Tool proposal is missing its tool version.")
            if not isinstance(call.arguments, dict):
                raise ProviderProtocolError("Tool proposal arguments must be an object.")
        if response.text is not None and not isinstance(response.text, str):
            raise ProviderProtocolError("Assistant text must be a string.")
        if response.clarification is not None and not isinstance(response.clarification, str):
            raise ProviderProtocolError("Clarification request must be a string.")
        return response
