"""Provider-neutral Search Provider Gateway.

No Search Provider was finally selected (EXT-SEARCH-01). This module defines
a swappable adapter contract, a configurable HTTP adapter for OpenAI/Tavily/
Brave/SearXNG-style JSON endpoints, a deterministic fake for tests only, and
a gateway that validates URL/domain restrictions before returning candidates.
Production never receives fake results: when no provider is configured the
gateway fails closed with ``SEARCH_PROVIDER_NOT_CONFIGURED``.
"""
from __future__ import annotations

import asyncio
import hashlib
import logging
import random
from typing import Any, Protocol
from urllib.parse import urlparse

import httpx

from app.feature.research.persian_normalizer import canonical_domain, normalize_persian
from app.feature.research.research_models import (
    ResearchConstraints,
    SearchCandidate,
    SearchProviderNotConfiguredError,
    UnsafeUrlError,
)

logger = logging.getLogger(__name__)


class SearchProviderError(Exception):
    code = "SEARCH_PROVIDER_ERROR"

    def __init__(self, message: str, *, retryable: bool = False):
        super().__init__(message)
        self.message = message
        self.retryable = retryable


class SearchProvider(Protocol):
    name: str

    async def search(self, query: str, *, max_results: int) -> list[dict[str, Any]]: ...


class FakeSearchProvider:
    """Deterministic provider for tests only; never returned by build_search_provider."""

    name = "fake-test-provider"

    def __init__(self, results: dict[str, list[dict[str, Any]]] | None = None, *,
                 default: list[dict[str, Any]] | None = None):
        self.results = results or {}
        self.default = default or []
        self.calls: list[str] = []

    async def search(self, query: str, *, max_results: int) -> list[dict[str, Any]]:
        self.calls.append(query)
        key = normalize_persian(query).lower()
        items = self.results.get(key, self.results.get(query, self.default))
        return [dict(item) for item in items[:max_results]]


class ConfigurableHttpSearchProvider:
    """Adapter for configured JSON search APIs; never hardcodes a vendor endpoint."""

    name = "configured-http-search"

    def __init__(
        self,
        *,
        base_url: str,
        provider_name: str = "configured",
        api_key: str | None = None,
        auth_header: str = "Authorization",
        auth_scheme: str = "Bearer",
        timeout_seconds: float = 15.0,
        max_results: int = 10,
        max_retries: int = 2,
        transport: httpx.AsyncBaseTransport | None = None,
    ):
        parsed = urlparse(base_url)
        if parsed.scheme != "https" or not parsed.hostname:
            raise ValueError("SEARCH_PROVIDER_BASE_URL must be an https URL")
        self.base_url = base_url
        self.name = provider_name or self.name
        self._api_key = api_key
        self._auth_header = auth_header
        self._auth_scheme = auth_scheme
        self._timeout = timeout_seconds
        self._max_results = max(1, min(50, max_results))
        self._max_retries = max(0, min(3, max_retries))
        self._client = httpx.AsyncClient(timeout=timeout_seconds, transport=transport)

    async def close(self) -> None:
        await self._client.aclose()

    async def search(self, query: str, *, max_results: int) -> list[dict[str, Any]]:
        headers = {"Accept": "application/json", "Content-Type": "application/json"}
        if self._api_key:
            headers[self._auth_header] = (
                f"{self._auth_scheme} {self._api_key}" if self._auth_scheme else self._api_key
            )
        payload = {"query": query, "max_results": min(max_results, self._max_results)}
        last_exc: Exception | None = None
        for attempt in range(self._max_retries + 1):
            try:
                response = await self._client.post(self.base_url, headers=headers, json=payload)
                if response.status_code == 429 or response.status_code >= 500:
                    raise SearchProviderError(
                        f"Search provider returned HTTP {response.status_code}",
                        retryable=True,
                    )
                if response.status_code >= 400:
                    raise SearchProviderError(
                        f"Search provider returned HTTP {response.status_code}",
                        retryable=False,
                    )
                data = response.json()
                if not isinstance(data, dict):
                    raise SearchProviderError("Search provider returned invalid JSON")
                return _extract_results(data)[:max_results]
            except (httpx.TimeoutException, httpx.TransportError) as exc:
                last_exc = SearchProviderError("Search provider transport failure", retryable=True)
                if attempt >= self._max_retries:
                    raise last_exc from None
                await asyncio.sleep(min(1.0, 0.1 * (2**attempt)) + random.uniform(0, 0.05))
            except SearchProviderError:
                raise
            except ValueError:
                raise SearchProviderError("Search provider returned invalid JSON") from None
        raise last_exc or SearchProviderError("Search provider unavailable", retryable=True)


def _extract_results(data: dict[str, Any]) -> list[dict[str, Any]]:
    container = data.get("results")
    if container is None:
        container = data.get("web", {}).get("results")
    if container is None:
        container = data.get("data")
    if not isinstance(container, list):
        return []
    out: list[dict[str, Any]] = []
    for item in container:
        if not isinstance(item, dict):
            continue
        url = item.get("url") or item.get("link")
        if not isinstance(url, str) or not url.startswith(("https://", "http://")):
            continue
        title = item.get("title") or url
        snippet = item.get("content") or item.get("snippet") or item.get("description") or ""
        published = item.get("published_date") or item.get("publishedDate") or item.get("age")
        out.append({
            "title": str(title)[:500],
            "url": url,
            "snippet": str(snippet)[:2000],
            "published_date": str(published)[:80] if published else None,
        })
    return out


def build_search_provider(settings: Any) -> SearchProvider | None:
    """Return the configured provider or None; never fabricates a provider."""
    if not getattr(settings, "search_provider_enabled", False):
        return None
    base_url = getattr(settings, "search_provider_base_url", None)
    if not base_url:
        return None
    return ConfigurableHttpSearchProvider(
        base_url=base_url,
        provider_name=getattr(settings, "search_provider_name", None) or "configured",
        api_key=getattr(settings, "search_provider_api_key", None),
        auth_header=getattr(settings, "search_provider_auth_header", "Authorization") or "Authorization",
        auth_scheme=getattr(settings, "search_provider_auth_scheme", "Bearer") or "Bearer",
        timeout_seconds=float(getattr(settings, "search_provider_timeout_seconds", 15.0) or 15.0),
        max_results=int(getattr(settings, "search_provider_max_results", 10) or 10),
    )


class SearchProviderGateway:
    """Normalizes provider results and enforces user source restrictions."""

    def __init__(self, provider: SearchProvider | None):
        self.provider = provider

    @property
    def configured(self) -> bool:
        return self.provider is not None

    async def search(
        self,
        query: str,
        *,
        constraints: ResearchConstraints,
        max_results: int,
    ) -> list[SearchCandidate]:
        if self.provider is None:
            raise SearchProviderNotConfiguredError(
                "No Search Provider is configured. Set SEARCH_PROVIDER_ENABLED=true and "
                "SEARCH_PROVIDER_BASE_URL (with credentials) to enable live search."
            )
        raw = await self.provider.search(query, max_results=max_results)
        seen: set[str] = set()
        candidates: list[SearchCandidate] = []
        for index, item in enumerate(raw):
            if not isinstance(item, dict):
                continue
            url = str(item.get("url") or "")
            parsed = urlparse(url)
            if parsed.scheme not in ("http", "https") or not parsed.hostname:
                raise UnsafeUrlError("Provider returned an unsupported URL")
            host = parsed.hostname.lower()
            if constraints.allowed_domains and host not in constraints.allowed_domains:
                # A restricted search must never silently include off-domain results.
                continue
            if constraints.allowed_urls and url not in constraints.allowed_urls:
                continue
            key = hashlib.sha256(normalize_persian(url).lower().encode()).hexdigest()
            if key in seen:
                continue
            seen.add(key)
            candidates.append(
                SearchCandidate(
                    provider=self.provider.name,
                    original_query=query,
                    title=str(item.get("title") or host)[:500],
                    url=url,
                    snippet=str(item.get("snippet") or "")[:2000],
                    rank=index + 1,
                    published_date=item.get("published_date"),
                )
            )
        return candidates[:max_results]
