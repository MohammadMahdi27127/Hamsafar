"""Domain types for the Search & Research Engine.

All types are plain, JSON-safe structures shared by the query planner,
provider gateway, safe fetcher, parser, evidence engine, orchestrator,
durable job handler, Central Agent tools and API. No SQLAlchemy or HTTP
client types appear here so the core stays deterministic and unit-testable.
"""
from __future__ import annotations

from dataclasses import asdict, dataclass, field
from enum import Enum
from typing import Any


class ResearchMode(str, Enum):
    SEARCH = "search"
    TARGETED_SEARCH = "targeted_search"
    DEEP_RESEARCH = "deep_research"


class ResearchJobState(str, Enum):
    PENDING = "pending"
    QUEUED = "queued"
    RUNNING = "running"
    PARTIALLY_SUCCEEDED = "partially_succeeded"
    SUCCEEDED = "succeeded"
    FAILED = "failed"
    CANCELLED = "cancelled"


class VerificationStatus(str, Enum):
    VERIFIED = "verified"
    UNVERIFIED = "unverified"
    CONFLICTING = "conflicting"
    UNSUPPORTED = "unsupported"


READ_ONLY_METHODS = frozenset({"GET", "HEAD"})


@dataclass(frozen=True)
class ResearchLimits:
    max_steps: int = 8
    max_subqueries: int = 6
    max_sources: int = 10
    max_fetches: int = 12
    max_redirects: int = 4
    max_response_bytes: int = 1_000_000
    max_total_bytes: int = 8_000_000
    max_duration_seconds: float = 90.0
    max_provider_calls: int = 12

    def clamp(self, *, ceiling: ResearchLimits) -> ResearchLimits:
        return ResearchLimits(
            max_steps=max(1, min(self.max_steps, ceiling.max_steps)),
            max_subqueries=max(1, min(self.max_subqueries, ceiling.max_subqueries)),
            max_sources=max(1, min(self.max_sources, ceiling.max_sources)),
            max_fetches=max(1, min(self.max_fetches, ceiling.max_fetches)),
            max_redirects=max(0, min(self.max_redirects, ceiling.max_redirects)),
            max_response_bytes=max(1024, min(self.max_response_bytes, ceiling.max_response_bytes)),
            max_total_bytes=max(1024, min(self.max_total_bytes, ceiling.max_total_bytes)),
            max_duration_seconds=max(1.0, min(self.max_duration_seconds, ceiling.max_duration_seconds)),
            max_provider_calls=max(1, min(self.max_provider_calls, ceiling.max_provider_calls)),
        )

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(frozen=True)
class ResearchConstraints:
    allowed_domains: tuple[str, ...] = ()
    allowed_urls: tuple[str, ...] = ()
    exact_match: bool = False
    read_only: bool = True
    locale: str = "fa-IR"

    def to_dict(self) -> dict[str, Any]:
        return {
            "allowed_domains": list(self.allowed_domains),
            "allowed_urls": list(self.allowed_urls),
            "exact_match": self.exact_match,
            "read_only": self.read_only,
            "locale": self.locale,
        }


@dataclass(frozen=True)
class ResearchRequestSpec:
    query: str
    mode: ResearchMode = ResearchMode.SEARCH
    constraints: ResearchConstraints = field(default_factory=ResearchConstraints)
    limits: ResearchLimits = field(default_factory=ResearchLimits)

    def to_dict(self) -> dict[str, Any]:
        return {
            "query": self.query,
            "mode": self.mode.value,
            "constraints": self.constraints.to_dict(),
            "limits": self.limits.to_dict(),
        }


@dataclass(frozen=True)
class QueryPlan:
    intent: str
    language: str
    mode: ResearchMode
    queries: tuple[str, ...]
    constraints: ResearchConstraints
    limits: ResearchLimits
    exact_entities: tuple[str, ...] = ()
    warnings: tuple[str, ...] = ()

    def to_dict(self) -> dict[str, Any]:
        return {
            "intent": self.intent,
            "language": self.language,
            "mode": self.mode.value,
            "queries": list(self.queries),
            "constraints": self.constraints.to_dict(),
            "limits": self.limits.to_dict(),
            "exact_entities": list(self.exact_entities),
            "warnings": list(self.warnings),
        }


@dataclass(frozen=True)
class SearchCandidate:
    provider: str
    original_query: str
    title: str
    url: str
    snippet: str
    rank: int
    published_date: str | None = None

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(frozen=True)
class DocumentPassage:
    text: str
    start: int
    end: int
    fingerprint: str
    kind: str = "text"

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(frozen=True)
class FetchedDocument:
    requested_url: str
    final_url: str
    title: str
    content_type: str
    status_code: int
    retrieved_at: str
    text: str
    canonical_url: str | None = None
    language: str | None = None
    structured: dict[str, Any] = field(default_factory=dict)
    metadata: dict[str, Any] = field(default_factory=dict)
    passages: tuple[DocumentPassage, ...] = ()
    fingerprint: str = ""

    def to_dict(self) -> dict[str, Any]:
        return {
            "requested_url": self.requested_url,
            "final_url": self.final_url,
            "title": self.title,
            "content_type": self.content_type,
            "status_code": self.status_code,
            "retrieved_at": self.retrieved_at,
            "text": self.text,
            "canonical_url": self.canonical_url,
            "language": self.language,
            "structured": self.structured,
            "metadata": self.metadata,
            "passages": [p.to_dict() for p in self.passages],
            "fingerprint": self.fingerprint,
        }


@dataclass(frozen=True)
class EvidenceItem:
    evidence_id: str
    source_id: str
    url: str
    title: str
    passage: str
    claim: str
    observed_at: str
    extraction_method: str
    verification_status: VerificationStatus
    locator: str | None = None

    def to_dict(self) -> dict[str, Any]:
        data = asdict(self)
        data["verification_status"] = self.verification_status.value
        return data


@dataclass(frozen=True)
class CitationItem:
    citation_id: str
    source_url: str
    title: str
    observed_at: str
    evidence_id: str
    domain: str

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(frozen=True)
class ResearchWarning:
    code: str
    message: str

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass(frozen=True)
class ResearchResult:
    answer: str
    key_findings: tuple[str, ...]
    evidence: tuple[EvidenceItem, ...]
    citations: tuple[CitationItem, ...]
    sources: tuple[dict[str, Any], ...]
    conflicts: tuple[str, ...]
    warnings: tuple[ResearchWarning, ...]
    partial: bool
    status: ResearchJobState
    observed_at: str
    usage: dict[str, Any] = field(default_factory=dict)

    def to_dict(self) -> dict[str, Any]:
        return {
            "answer": self.answer,
            "key_findings": list(self.key_findings),
            "evidence": [e.to_dict() for e in self.evidence],
            "citations": [c.to_dict() for c in self.citations],
            "sources": list(self.sources),
            "conflicts": list(self.conflicts),
            "warnings": [w.to_dict() for w in self.warnings],
            "partial": self.partial,
            "status": self.status.value,
            "observed_at": self.observed_at,
            "usage": self.usage,
        }


class ResearchError(Exception):
    """Base class for deterministic research pipeline errors."""

    code = "RESEARCH_ERROR"

    def __init__(self, message: str, *, retryable: bool = False):
        super().__init__(message)
        self.message = message
        self.retryable = retryable


class SearchProviderNotConfiguredError(ResearchError):
    code = "SEARCH_PROVIDER_NOT_CONFIGURED"


class UnsafeUrlError(ResearchError):
    code = "UNSAFE_URL"


class FetchError(ResearchError):
    code = "FETCH_FAILED"


class BudgetExceededError(ResearchError):
    code = "RESEARCH_BUDGET_EXCEEDED"


class ResearchCancelledError(ResearchError):
    code = "RESEARCH_CANCELLED"
