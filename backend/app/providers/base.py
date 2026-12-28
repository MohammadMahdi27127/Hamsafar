"""Provider-neutral AI provider interface (Phase 4, C-02 boundary).

A provider only *proposes*: it may return assistant text, structured tool
proposals, or a clarification request. A provider response never authorizes
anything — authorization is the Policy Engine's job (§62) and tool execution
goes through the Tool Registry/Dispatcher only.

No provider-specific protocol (Arvan or otherwise) lives here. The Arvan
adapter stays isolated in ``app.providers.arvan`` and is configured from
server-side settings; upstream tool-calling support remains off by default
until verified (B-04).
"""
from __future__ import annotations

from collections.abc import AsyncIterator
from dataclasses import dataclass, field
from typing import Protocol, runtime_checkable

# Normalized provider error codes — the only codes the gateway emits upward.
PROVIDER_TIMEOUT = "PROVIDER_TIMEOUT"
PROVIDER_UNAVAILABLE = "PROVIDER_UNAVAILABLE"
PROVIDER_PROTOCOL_ERROR = "PROVIDER_PROTOCOL_ERROR"
PROVIDER_NOT_CONFIGURED = "PROVIDER_NOT_CONFIGURED"


class ProviderError(Exception):
    """Normalized provider failure (never carries provider raw payloads/secrets)."""

    def __init__(self, code: str, message: str, *, retryable: bool = False):
        super().__init__(message)
        self.code = code
        self.message = message
        self.retryable = retryable


class ProviderTimeoutError(ProviderError):
    def __init__(self, message: str = "AI provider timed out."):
        super().__init__(PROVIDER_TIMEOUT, message, retryable=True)


class ProviderUnavailableError(ProviderError):
    def __init__(self, message: str = "AI provider is unavailable.", *, retryable: bool = True, code: str = PROVIDER_UNAVAILABLE):
        super().__init__(code, message, retryable=retryable)


class ProviderProtocolError(ProviderError):
    """Provider returned a malformed/unparseable response."""

    def __init__(self, message: str = "AI provider returned a malformed response."):
        super().__init__(PROVIDER_PROTOCOL_ERROR, message, retryable=False)


@dataclass(frozen=True)
class ToolCallProposal:
    """One model-proposed tool call. UNTRUSTED until registry+policy pass."""

    tool_name: str
    tool_version: str
    arguments: dict
    call_id: str | None = None


@dataclass
class ProviderRequest:
    """Provider-neutral completion request."""

    messages: list[dict] = field(default_factory=list)  # [{role, content}]
    tools: list[dict] = field(default_factory=list)  # tool manifests as dicts
    run_id: str | None = None
    user_id: str | None = None
    max_tool_calls: int | None = None


@dataclass
class ProviderResponse:
    """Normalized provider result. Exactly one primary outcome is expected:

    text (final assistant message), tool_calls (proposals), or clarification.
    The gateway rejects responses that set none or several primaries.
    """

    text: str | None = None
    tool_calls: list[ToolCallProposal] = field(default_factory=list)
    clarification: str | None = None
    # Provider-reported usage/model identifiers are metadata only; never
    # used for authorization or routing decisions.
    usage: dict | None = None
    model_ref: str | None = None

    def primary_outcome(self) -> str:
        outcomes = [bool(self.text), bool(self.tool_calls), bool(self.clarification)]
        if sum(outcomes) != 1:
            return "malformed"
        if self.clarification:
            return "clarification"
        if self.tool_calls:
            return "tool_calls"
        return "text"


@runtime_checkable
class AIProvider(Protocol):
    """Provider interface. Implementations: MockProvider (tests/local),
    ArvanProvider (OpenAI-compatible Chat Completions; configured via
    server env AI_BASE_URL/AI_API_KEY/AI_MODEL, B-04 confirmed)."""

    name: str

    async def complete(self, request: ProviderRequest) -> ProviderResponse:
        ...

    def stream(self, request: ProviderRequest) -> AsyncIterator[str]:
        """Streaming boundary: yields assistant text deltas. Tool proposals
        are only ever delivered via complete() — streamed text is never
        executed as a tool call."""
        ...

