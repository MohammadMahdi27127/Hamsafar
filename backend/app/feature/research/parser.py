"""Safe HTML parsing, structured-data extraction and document processing.

Uses Python's stdlib ``html.parser`` only: no script execution, no external
entity expansion, no browser runtime. Article extraction and structured
product extraction are kept separate. PDF/JS-only pages are reported as
unsupported limitations rather than fabricated content.
"""
from __future__ import annotations

import hashlib
import html
import json
import re
from dataclasses import dataclass, field
from html.parser import HTMLParser
from typing import Any

from app.feature.research.persian_normalizer import detect_language, normalize_persian, tokenize
from app.feature.research.research_models import DocumentPassage, FetchedDocument

_SKIP_TAGS = frozenset({"script", "style", "noscript", "svg", "iframe", "template", "object", "embed"})
_BLOCK_TAGS = frozenset({
    "p", "div", "section", "article", "header", "footer", "li", "tr", "td", "th",
    "h1", "h2", "h3", "h4", "h5", "h6", "br", "blockquote", "pre", "figcaption",
})
_MAX_HTML_CHARS = 2_000_000
_MAX_TEXT_CHARS = 300_000
_PASSAGE_SIZE = 700
_PASSAGE_OVERLAP = 100


class _SafeHtmlParser(HTMLParser):
    def __init__(self, *, max_chars: int = _MAX_HTML_CHARS):
        super().__init__(convert_charrefs=True)
        self.max_chars = max_chars
        self._skip_depth = 0
        self._text_parts: list[str] = []
        self._title_parts: list[str] = []
        self.in_title = False
        self.meta: dict[str, str] = {}
        self.canonical: str | None = None
        self.json_ld: list[Any] = []
        self._in_json_ld = False
        self._ld_parts: list[str] = []
        self.microdata: dict[str, str] = {}
        self.truncated = False

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        if self.truncated:
            return
        attr = {k.lower(): (v or "") for k, v in attrs}
        lowered = tag.lower()
        if lowered == "script" and "application/ld+json" in (attr.get("type") or "").lower():
            self._in_json_ld = True
            self._ld_parts = []
            return
        if lowered in _SKIP_TAGS:
            self._skip_depth += 1
            return
        if self._skip_depth:
            return
        if lowered == "title":
            self.in_title = True
        elif lowered == "meta":
            key = (attr.get("property") or attr.get("name") or "").lower().strip()
            if key and attr.get("content"):
                self.meta[key] = attr["content"]
        elif lowered == "link":
            rel = (attr.get("rel") or "").lower().split()
            if "canonical" in rel and attr.get("href"):
                self.canonical = attr["href"]
        elif lowered == "script" and "application/ld+json" in (attr.get("type") or "").lower():
            self._in_json_ld = True
            self._ld_parts = []
        elif lowered in _BLOCK_TAGS:
            self._text_parts.append("\n")
        if attr.get("itemprop") and attr.get("content"):
            self.microdata[attr["itemprop"].lower()] = attr["content"]

    def handle_endtag(self, tag: str) -> None:
        lowered = tag.lower()
        if lowered == "script" and self._in_json_ld:
            self._in_json_ld = False
            raw = "".join(self._ld_parts)[:_MAX_HTML_CHARS]
            try:
                parsed = json.loads(raw)
                if isinstance(parsed, (dict, list)):
                    self.json_ld.append(parsed)
            except (ValueError, RecursionError):
                pass
            return
        if lowered in _SKIP_TAGS:
            self._skip_depth = max(0, self._skip_depth - 1)
            return
        if self._skip_depth:
            return
        if lowered == "title":
            self.in_title = False
        elif lowered in _BLOCK_TAGS:
            self._text_parts.append("\n")

    def handle_data(self, data: str) -> None:
        if self.truncated or self._skip_depth:
            return
        if self._in_json_ld:
            self._ld_parts.append(data[:_MAX_HTML_CHARS])
            return
        if self.in_title:
            self._title_parts.append(data)
        self._text_parts.append(data)
        if sum(len(p) for p in self._text_parts) > self.max_chars:
            self.truncated = True

    def handle_entityref(self, name: str) -> None:
        self.handle_data(html.unescape("&" + name + ";"))

    def handle_charref(self, name: str) -> None:
        self.handle_data(html.unescape("&#" + name + ";"))


@dataclass(frozen=True)
class ParsedPage:
    title: str
    text: str
    canonical_url: str | None
    language: str
    structured: dict[str, Any] = field(default_factory=dict)
    metadata: dict[str, Any] = field(default_factory=dict)
    passages: tuple[DocumentPassage, ...] = ()
    fingerprint: str = ""


def _flatten_ld(node: Any, out: list[dict[str, Any]]) -> None:
    if isinstance(node, dict):
        out.append(node)
        for value in node.values():
            _flatten_ld(value, out)
    elif isinstance(node, list):
        for item in node:
            _flatten_ld(item, out)


def extract_structured_data(parser: _SafeHtmlParser) -> dict[str, Any]:
    nodes: list[dict[str, Any]] = []
    for block in parser.json_ld:
        _flatten_ld(block, nodes)
    result: dict[str, Any] = {"microdata": dict(parser.microdata), "json_ld_types": []}
    for node in nodes:
        type_value = node.get("@type")
        types = type_value if isinstance(type_value, list) else [type_value]
        for t in types:
            if isinstance(t, str):
                result["json_ld_types"].append(t)
        if any(str(t).lower() == "product" for t in types if t):
            product: dict[str, Any] = {}
            for key in ("name", "sku", "mpn", "brand", "model", "gtin13", "color", "description"):
                if node.get(key) is not None:
                    value = node[key]
                    product[key] = value.get("name") if isinstance(value, dict) else value
            offer = node.get("offers")
            if isinstance(offer, dict):
                for key in ("price", "priceCurrency", "availability", "seller", "url"):
                    if offer.get(key) is not None:
                        seller = offer[key]
                        product[f"offer_{key}"] = seller.get("name") if isinstance(seller, dict) else seller
            elif isinstance(offer, list) and offer and isinstance(offer[0], dict):
                first = offer[0]
                for key in ("price", "priceCurrency", "availability", "url"):
                    if first.get(key) is not None:
                        product[f"offer_{key}"] = first[key]
            result["product"] = product
    if not result["json_ld_types"] and "product" not in result:
        result.pop("json_ld_types", None)
    return result


def build_passages(text: str, *, kind: str = "text") -> tuple[DocumentPassage, ...]:
    normalized = normalize_persian(text)
    clean = re.sub(r"\s+", " ", normalized).strip()
    if not clean:
        return ()
    passages: list[DocumentPassage] = []
    step = max(100, _PASSAGE_SIZE - _PASSAGE_OVERLAP)
    # Offsets refer to normalized text; a stable fingerprint makes evidence replay safe.
    for start in range(0, len(clean), step):
        chunk = clean[start : start + _PASSAGE_SIZE].strip()
        if len(chunk) < 40 and passages:
            break
        if not chunk:
            continue
        passages.append(
            DocumentPassage(
                text=chunk,
                start=start,
                end=start + len(chunk),
                fingerprint=hashlib.sha256(chunk.encode("utf-8")).hexdigest(),
                kind=kind,
            )
        )
        if start + _PASSAGE_SIZE >= len(clean):
            break
    return tuple(passages)


def parse_html(raw_html: str, *, base_url: str | None = None) -> ParsedPage:
    if len(raw_html) > _MAX_HTML_CHARS:
        raw_html = raw_html[:_MAX_HTML_CHARS]
    parser = _SafeHtmlParser()
    try:
        parser.feed(raw_html)
        parser.close()
    except Exception:  # noqa: BLE001 - malformed HTML must not crash the pipeline
        pass
    title = normalize_persian(" ".join(parser._title_parts))
    title = title or str(parser.meta.get("og:title") or parser.meta.get("twitter:title") or "").strip()
    raw_text = "".join(parser._text_parts)
    text = re.sub(r"[ \t]+", " ", normalize_persian(raw_text))
    text = re.sub(r"\n\s*\n+", "\n", text).strip()[:_MAX_TEXT_CHARS]
    canonical = parser.canonical or parser.meta.get("og:url") or base_url
    structured = extract_structured_data(parser)
    metadata = {
        "description": parser.meta.get("description"),
        "og_description": parser.meta.get("og:description"),
        "og_site_name": parser.meta.get("og:site_name"),
        "article_published_time": parser.meta.get("article:published_time"),
        "truncated": parser.truncated,
    }
    passages = build_passages(text)
    return ParsedPage(
        title=title[:500],
        text=text,
        canonical_url=canonical,
        language=detect_language(text[:2000]),
        structured=structured,
        metadata=metadata,
        passages=passages,
        fingerprint=hashlib.sha256(text.encode("utf-8", "replace")).hexdigest(),
    )


def parse_document(doc: FetchedDocument) -> FetchedDocument:
    """Parse a fetched document safely; unsupported formats keep empty text."""
    ctype = doc.content_type.lower()
    if "html" in ctype or "xhtml" in ctype or "json" in ctype or "text/plain" in ctype:
        if "html" in ctype or "<html" in doc.text[:1000].lower() or "<body" in doc.text[:1000].lower():
            parsed = parse_html(doc.text, base_url=doc.final_url)
            return FetchedDocument(
                requested_url=doc.requested_url,
                final_url=doc.final_url,
                title=parsed.title or doc.title,
                content_type=doc.content_type,
                status_code=doc.status_code,
                retrieved_at=doc.retrieved_at,
                text=parsed.text,
                canonical_url=parsed.canonical_url,
                language=parsed.language,
                structured=parsed.structured,
                metadata={**doc.metadata, **parsed.metadata},
                passages=parsed.passages,
                fingerprint=parsed.fingerprint,
            )
        text = normalize_persian(doc.text)[:_MAX_TEXT_CHARS]
        return FetchedDocument(
            requested_url=doc.requested_url,
            final_url=doc.final_url,
            title=doc.title,
            content_type=doc.content_type,
            status_code=doc.status_code,
            retrieved_at=doc.retrieved_at,
            text=text,
            canonical_url=doc.final_url,
            language=detect_language(text[:2000]),
            structured={},
            metadata={**doc.metadata, "unsupported_rendering": False},
            passages=build_passages(text),
            fingerprint=hashlib.sha256(text.encode("utf-8", "replace")).hexdigest(),
        )
    return FetchedDocument(
        requested_url=doc.requested_url,
        final_url=doc.final_url,
        title=doc.title,
        content_type=doc.content_type,
        status_code=doc.status_code,
        retrieved_at=doc.retrieved_at,
        text="",
        canonical_url=doc.final_url,
        language=None,
        structured={},
        metadata={**doc.metadata, "unsupported_content_type": True},
        passages=(),
        fingerprint="",
    )


def relevance_score(passage: DocumentPassage, tokens: list[str]) -> float:
    if not tokens:
        return 0.0
    passage_tokens = set(tokenize(passage.text))
    query_tokens = set(tokens)
    if not passage_tokens:
        return 0.0
    return len(passage_tokens & query_tokens) / max(1, len(query_tokens))


def deduplicate_passages(passages: list[DocumentPassage]) -> list[DocumentPassage]:
    seen: set[str] = set()
    out: list[DocumentPassage] = []
    for passage in passages:
        if passage.fingerprint in seen:
            continue
        seen.add(passage.fingerprint)
        out.append(passage)
    return out
