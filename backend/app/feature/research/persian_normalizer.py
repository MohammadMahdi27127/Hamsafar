"""Persian/multilingual normalization and typed query planning.

Normalization is used for *matching and tokenization only*; the original user
query and Latin brand/model identifiers are always preserved verbatim. A
model may propose a plan, but :func:`build_query_plan` validates and clamps
every field against the server-side budget and source constraints.
"""
from __future__ import annotations

import re
import unicodedata
from urllib.parse import urlparse

from app.feature.research.research_models import (
    QueryPlan,
    ResearchConstraints,
    ResearchLimits,
    ResearchMode,
    ResearchRequestSpec,
    ResearchWarning,
)

_ARABIC_YEH = "\u064a"
_PERSIAN_YEH = "\u06cc"
_ARABIC_KAF = "\u0643"
_PERSIAN_KAF = "\u06a9"
_ALEF_MAKSURA = "\u0649"
_ZWNJ = "\u200c"
_ZWJ = "\u200d"
_TATWEEL = "\u0640"

_DIGIT_MAP = str.maketrans({
    **{chr(0x06F0 + i): str(i) for i in range(10)},
    **{chr(0x0660 + i): str(i) for i in range(10)},
})

_PUNCT_MAP = str.maketrans({
    "\u060c": ",", "\u061b": ";", "\u061f": "?", "\u06d4": ".",
    "\u00ab": '"', "\u00bb": '"', "\u201c": '"', "\u201d": '"',
    "\u2013": "-", "\u2014": "-", "\u200e": " ", "\u200f": " ",
})

_DOMAIN_RE = re.compile(r"(?:https?://)?(?:www\.)?([a-z0-9-]+(?:\.[a-z0-9-]+)+)", re.I)
_URL_RE = re.compile(r"https?://[^\s<>\"'()]+", re.I)
_EXACT_HINT_RE = re.compile(
    r"(دقیق|همین مدل|همین نسخه|exact|specifically|model\s*(?:no|number)?\b|"
    r"\b\d+\s*(?:gb|mb|tb)\b|\b(?:pro|max|ultra|plus|lite|se)\b)",
    re.I,
)
_PRICE_HINT_RE = re.compile(r"(قیمت|price|cost|چند|چقدر|how much|ریال|تومان|toman|irr)", re.I)
_COMPARE_HINT_RE = re.compile(r"(مقایسه|compare|versus|vs\b|تفاوت|بهتر)", re.I)
_MODEL_CODE_RE = re.compile(
    r"\b(?:[A-Za-z][A-Za-z0-9+.-]*\s+)?(?:[A-Z][A-Za-z0-9]*\d+[A-Za-z0-9-]*|"
    r"\d+\s*(?:GB|MB|TB|RPM|mAh|W|inch))",
)
_PERSIAN_RANGE = re.compile(r"[\u0600-\u06ff]")
_LATIN_RANGE = re.compile(r"[A-Za-z]")


def normalize_persian(value: str) -> str:
    """Normalize Persian/Arabic text for matching without destroying Latin codes."""
    text = unicodedata.normalize("NFKC", value or "")
    text = text.replace(_ARABIC_YEH, _PERSIAN_YEH).replace(_ALEF_MAKSURA, _PERSIAN_YEH)
    text = text.replace(_ARABIC_KAF, _PERSIAN_KAF)
    text = text.replace(_ZWNJ, " ").replace(_ZWJ, " ").replace(_TATWEEL, "")
    text = text.translate(_DIGIT_MAP).translate(_PUNCT_MAP)
    # Strip combining diacritics while retaining base letters.
    text = "".join(ch for ch in text if unicodedata.category(ch) != "Mn")
    text = re.sub(r"\s+", " ", text)
    return text.strip()


def tokenize(value: str) -> list[str]:
    """Language-aware tokens: Persian words and intact Latin/model identifiers."""
    normalized = normalize_persian(value).lower()
    return [tok for tok in re.findall(r"[A-Za-z0-9+._-]+|[\u0600-\u06ff]+", normalized) if tok]


def detect_language(value: str) -> str:
    text = value or ""
    persian = len(_PERSIAN_RANGE.findall(text))
    latin = len(_LATIN_RANGE.findall(text))
    if persian and latin:
        return "mixed"
    if persian:
        return "fa"
    if latin:
        return "en"
    return "unknown"


def extract_domains(value: str) -> tuple[str, ...]:
    found: list[str] = []
    for match in _DOMAIN_RE.finditer(value or ""):
        host = match.group(1).lower().strip(".")
        if host and host not in found:
            found.append(host)
    return tuple(found)


def extract_urls(value: str) -> tuple[str, ...]:
    found: list[str] = []
    for match in _URL_RE.finditer(value or ""):
        url = match.group(0).rstrip(".,;:")
        if url not in found:
            found.append(url)
    return tuple(found)


def canonical_domain(value: str) -> str | None:
    """Reduce a user-provided domain or URL to its bare lowercase hostname."""
    raw = (value or "").strip()
    if not raw:
        return None
    candidate = raw if "://" in raw else "https://" + raw
    try:
        parsed = urlparse(candidate)
        host = (parsed.hostname or "").lower().strip(".")
    except ValueError:
        return None
    if not host or "/" in host or " " in host:
        return None
    return host[4:] if host.startswith("www.") else host


def detect_intent(value: str) -> str:
    if _PRICE_HINT_RE.search(value or ""):
        return "price_check"
    if _COMPARE_HINT_RE.search(value or ""):
        return "comparison"
    if extract_urls(value) or extract_domains(value) or _EXACT_HINT_RE.search(value or ""):
        return "targeted_lookup"
    return "general_search"


def build_query_plan(
    spec: ResearchRequestSpec,
    *,
    ceiling: ResearchLimits,
    allow_deep_research: bool = True,
) -> QueryPlan:
    """Validate and bound a request into a deterministic typed query plan."""
    query = (spec.query or "").strip()
    if not query or len(query) > 1000:
        raise ValueError("query must be between 1 and 1000 characters")

    mode = spec.mode
    warnings: list[ResearchWarning] = []
    if mode == ResearchMode.DEEP_RESEARCH and not allow_deep_research:
        raise ValueError("deep_research mode is disabled")

    domains = tuple(
        dict.fromkeys(
            host
            for raw in (*spec.constraints.allowed_domains, *extract_domains(query))
            if (host := canonical_domain(raw))
        )
    )
    explicit_urls = tuple(dict.fromkeys((*spec.constraints.allowed_urls, *extract_urls(query))))
    if spec.constraints.allowed_domains and not domains:
        raise ValueError("allowed_domains contains no valid domain")
    if spec.constraints.allowed_urls and not explicit_urls:
        raise ValueError("allowed_urls contains no valid http(s) URL")

    exact_hint = spec.constraints.exact_match or bool(_EXACT_HINT_RE.search(query))
    exact_entities = tuple(dict.fromkeys(_MODEL_CODE_RE.findall(query)))
    constraints = ResearchConstraints(
        allowed_domains=domains,
        allowed_urls=explicit_urls,
        exact_match=exact_hint,
        read_only=True,
        locale=spec.constraints.locale or "fa-IR",
    )
    limits = spec.limits.clamp(ceiling=ceiling)

    normalized = normalize_persian(query)
    language = detect_language(query)
    intent = detect_intent(query)

    if explicit_urls and mode == ResearchMode.TARGETED_SEARCH:
        subqueries: tuple[str, ...] = ()
    else:
        base_query = query
        if domains:
            # Never broaden a restricted search beyond the user's domains.
            suffix = " OR ".join(f"site:{d}" for d in domains[:3])
            if f"site:{domains[0]}" not in query.lower():
                base_query = f"{query} {suffix}"
        subqueries_list = [base_query]
        if mode == ResearchMode.DEEP_RESEARCH:
            tokens = tokenize(normalized)
            brands = [t for t in tokens if re.match(r"^[a-z0-9+._-]+$", t) and len(t) > 2]
            entities = exact_entities or tuple(brands[:2])
            for entity in entities[: limits.max_subqueries - 1]:
                candidate = f"{entity} {query}" if domains else str(entity)
                if candidate not in subqueries_list:
                    subqueries_list.append(candidate)
        subqueries = tuple(subqueries_list[: limits.max_subqueries])

    requested_limits = (
        spec.limits.max_steps, spec.limits.max_subqueries, spec.limits.max_sources,
        spec.limits.max_fetches, spec.limits.max_redirects, spec.limits.max_response_bytes,
        spec.limits.max_total_bytes, spec.limits.max_duration_seconds,
        spec.limits.max_provider_calls,
    )
    ceiling_limits = (
        ceiling.max_steps, ceiling.max_subqueries, ceiling.max_sources,
        ceiling.max_fetches, ceiling.max_redirects, ceiling.max_response_bytes,
        ceiling.max_total_bytes, ceiling.max_duration_seconds,
        ceiling.max_provider_calls,
    )
    if any(r > c for r, c in zip(requested_limits, ceiling_limits)):
        warnings.append(ResearchWarning("BUDGET_CLAMPED", "Requested budget exceeded server ceiling and was clamped."))
    if constraints.exact_match:
        warnings.append(ResearchWarning("EXACT_MATCH", "Only exact entity matches will be accepted."))

    return QueryPlan(
        intent=intent,
        language=language,
        mode=mode,
        queries=subqueries,
        constraints=constraints,
        limits=limits,
        exact_entities=exact_entities,
        warnings=tuple(warnings),
    )
