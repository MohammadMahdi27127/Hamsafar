"""Bounded Search & Research pipeline orchestration.

Runs Query Plan -> Provider search -> Safe Fetch -> Parse -> Evidence ->
Citation Verification -> Answer, with explicit step/subquery/source/fetch/
byte/duration budgets and cooperative cancellation. Never performs network
calls inside a DB transaction and never fabricates sources or results.
"""
from __future__ import annotations

import asyncio
import logging
import time
from typing import Any, Callable
from urllib.parse import urlparse

from app.feature.research.evidence import build_research_result
from app.feature.research.parser import parse_document
from app.feature.research.persian_normalizer import build_query_plan, tokenize
from app.feature.research.research_models import (
    BudgetExceededError,
    FetchedDocument,
    ResearchCancelledError,
    ResearchConstraints,
    ResearchLimits,
    ResearchMode,
    ResearchRequestSpec,
    ResearchResult,
    ResearchWarning,
    ResearchJobState,
    SearchCandidate,
    SearchProviderNotConfiguredError,
)
from app.feature.research.safe_fetcher import FetchError, SafeWebFetcher, UnsafeUrlError
from app.feature.research.search_provider import SearchProviderGateway, SearchProviderError

logger = logging.getLogger(__name__)

ProgressCallback = Callable[[str, dict[str, Any]], Any]


class ResearchOrchestrator:
    def __init__(
        self,
        *,
        gateway: SearchProviderGateway,
        fetcher: SafeWebFetcher,
        ceiling: ResearchLimits,
        llm_gateway: Any = None,
        allow_deep_research: bool = True,
    ):
        self.gateway = gateway
        self.fetcher = fetcher
        self.ceiling = ceiling
        self.llm_gateway = llm_gateway
        self.allow_deep_research = allow_deep_research

    async def run(
        self,
        spec: ResearchRequestSpec,
        *,
        progress: ProgressCallback | None = None,
        cancel_event: asyncio.Event | None = None,
    ) -> ResearchResult:
        started = time.monotonic()
        plan = build_query_plan(
            spec,
            ceiling=self.ceiling,
            allow_deep_research=self.allow_deep_research,
        )
        limits = plan.limits
        warnings: list[ResearchWarning] = list(plan.warnings)
        usage: dict[str, Any] = {
            "search_requests": 0,
            "fetch_requests": 0,
            "response_bytes": 0,
            "provider": self.gateway.provider.name if self.gateway.provider else None,
        }

        async def emit(code: str, **data: Any) -> None:
            if progress is not None:
                result = progress(code, data)
                if hasattr(result, "__await__"):
                    await result

        def check_cancel() -> None:
            if cancel_event is not None and cancel_event.is_set():
                raise ResearchCancelledError("Research was cancelled")

        def check_budget() -> bool:
            return (
                usage["search_requests"] >= limits.max_provider_calls
                or usage["fetch_requests"] >= limits.max_fetches
                or usage["response_bytes"] >= limits.max_total_bytes
                or (time.monotonic() - started) >= limits.max_duration_seconds
            )

        await emit("query.understood", intent=plan.intent, language=plan.language)
        await emit("plan.created", mode=plan.mode.value, steps=len(plan.queries), constraints=plan.constraints.to_dict())

        candidates: list[SearchCandidate] = []
        explicit_urls = list(plan.constraints.allowed_urls)
        if not explicit_urls:
            if not self.gateway.configured:
                raise SearchProviderNotConfiguredError(
                    "No Search Provider is configured. Set SEARCH_PROVIDER_ENABLED=true and "
                    "SEARCH_PROVIDER_BASE_URL to enable web search."
                )
            await emit("search.started", queries=len(plan.queries))
            for query in plan.queries[: limits.max_subqueries]:
                check_cancel()
                if check_budget():
                    warnings.append(ResearchWarning("BUDGET_REACHED", "Search budget reached before all queries ran."))
                    break
                try:
                    results = await self.gateway.search(
                        query,
                        constraints=plan.constraints,
                        max_results=limits.max_sources,
                    )
                    usage["search_requests"] += 1
                    candidates.extend(results)
                except SearchProviderError as exc:
                    warnings.append(ResearchWarning("SEARCH_PROVIDER_ERROR", exc.message))
                    if not exc.retryable:
                        break
            seen_urls: set[str] = set()
            unique: list[SearchCandidate] = []
            for candidate in candidates:
                if candidate.url in seen_urls:
                    continue
                seen_urls.add(candidate.url)
                unique.append(candidate)
            candidates = unique[: limits.max_sources]
        else:
            for url in explicit_urls:
                candidates.append(
                    SearchCandidate(
                        provider="user-specified",
                        original_query=plan.queries[0] if plan.queries else "",
                        title=url,
                        url=url,
                        snippet="",
                        rank=1,
                    )
                )
            await emit("sources.discovered", count=len(candidates), restricted=True)

        if not explicit_urls:
            await emit("sources.discovered", count=len(candidates))
        if not candidates:
            return await build_research_result(
                plan=plan,
                documents=[],
                candidates=[],
                warnings=warnings + [ResearchWarning("NO_CANDIDATES", "No candidate sources were returned.")],
                usage=usage,
                gateway=self.llm_gateway,
                partial=True,
                status=ResearchJobState.PARTIALLY_SUCCEEDED,
            )

        documents: list[FetchedDocument] = []
        seen_final: set[str] = set()
        for candidate in candidates[: limits.max_fetches]:
            check_cancel()
            if check_budget():
                warnings.append(ResearchWarning("BUDGET_REACHED", "Fetch or duration budget reached."))
                break
            try:
                doc = await self.fetcher.fetch(candidate.url, cancel_event=cancel_event)
            except (FetchError, UnsafeUrlError) as exc:
                warnings.append(ResearchWarning("FETCH_UNAVAILABLE", f"Could not fetch {candidate.url}: {exc.message}"))
                continue
            usage["fetch_requests"] += 1
            usage["response_bytes"] += int(doc.metadata.get("response_bytes", 0))
            if doc.final_url in seen_final:
                continue
            seen_final.add(doc.final_url)
            parsed = parse_document(doc)
            if plan.constraints.allowed_domains:
                host = (urlparse(parsed.final_url).hostname or "").lower()
                if host not in plan.constraints.allowed_domains:
                    warnings.append(ResearchWarning("REDIRECT_OUT_OF_DOMAIN", "A redirect left the user-allowed domain and was discarded."))
                    continue
            if plan.constraints.exact_match and plan.exact_entities:
                haystack = tokenize(f"{parsed.title} {parsed.text} {parsed.structured.get('product', {})}")
                required = tokenize(" ".join(plan.exact_entities))
                if required and not all(token in haystack for token in required):
                    warnings.append(ResearchWarning("EXACT_MATCH_REJECTED", "A similar but non-identical page was discarded."))
                    continue
            documents.append(parsed)

        await emit("pages.fetched", count=len(documents))
        await emit("evidence.extracted", sources=len(documents))
        result = await build_research_result(
            plan=plan,
            documents=documents,
            candidates=candidates,
            warnings=warnings,
            usage=usage,
            gateway=self.llm_gateway,
            partial=check_budget() or not documents,
        )
        usage["duration_seconds"] = round(time.monotonic() - started, 3)
        await emit("citations.verified", count=len(result.citations))
        await emit("answer.generated", partial=result.partial)
        await emit("research.completed" if not result.partial else "partial.result", status=result.status.value)
        return result
