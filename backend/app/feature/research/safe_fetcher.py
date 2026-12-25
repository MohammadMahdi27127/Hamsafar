"""Safe, read-only HTTP fetcher with DNS-rebinding and SSRF defenses.

Design rules (technical architecture v3.1 §27.5–27.7):
* GET/HEAD only; no cookies, credentials, auth headers or internal headers.
* Explicit scheme + port allowlist; reject userinfo and non-standard ports.
* Resolve DNS at connection time, validate *all* returned IPs, then connect
  directly to the validated IP (no TOCTOU / DNS rebinding window).
* Reject loopback, private, link-local, multicast, reserved, CGNAT and cloud
  metadata addresses (including IPv4-mapped IPv6 forms).
* Revalidate every redirect target with the same rules and bound redirect count.
* Bound connect/read timeouts, response bytes and decompression bytes.
* All injected hooks (resolver/connect/policy) exist for controlled tests;
  production always uses the restrictive default policy.
"""
from __future__ import annotations

import asyncio
import gzip
import hashlib
import ipaddress
import logging
import socket
import ssl
import zlib
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any, Callable
from urllib.parse import urljoin, urlparse

from app.feature.research.research_models import (
    READ_ONLY_METHODS,
    FetchError,
    FetchedDocument,
    ResearchCancelledError,
    UnsafeUrlError,
)

logger = logging.getLogger(__name__)

ALLOWED_SCHEMES = frozenset({"https", "http"})
ALLOWED_CONTENT_TYPES = frozenset({
    "text/html",
    "application/xhtml+xml",
    "text/plain",
    "application/json",
    "application/ld+json",
})
METADATA_IPS = frozenset({
    "169.254.169.254", "169.254.170.2", "metadata.google.internal", "100.100.100.200",
})

Resolver = Callable[..., Any]
Connector = Callable[..., Any]


@dataclass(frozen=True)
class FetchPolicy:
    max_redirects: int = 4
    max_response_bytes: int = 1_000_000
    max_total_bytes: int = 8_000_000
    max_decompressed_bytes: int = 4_000_000
    connect_timeout_seconds: float = 5.0
    read_timeout_seconds: float = 10.0
    allowed_ports: tuple[int, ...] = (80, 443)
    allowed_content_types: frozenset[str] = ALLOWED_CONTENT_TYPES
    allow_private_ips: bool = False  # test-only fixture injection, never configurable via env
    user_agent: str = "HamsafarResearch/1.0 (+read-only)"


def is_safe_public_ip(raw: str, *, allow_private_ips: bool = False) -> bool:
    """Return True only for globally routable, non-metadata IP addresses."""
    try:
        ip = ipaddress.ip_address(raw.strip("[]"))
    except ValueError:
        return False
    mapped = ip.ipv4_mapped if isinstance(ip, ipaddress.IPv6Address) else None
    if mapped is not None:
        ip = mapped
    if str(ip) in METADATA_IPS:
        return False
    if allow_private_ips:
        return True
    if ip.is_loopback or ip.is_link_local or ip.is_multicast or ip.is_unspecified or ip.is_reserved:
        return False
    if ip.is_private:
        return False
    if isinstance(ip, ipaddress.IPv4Address):
        if ip in ipaddress.ip_network("100.64.0.0/10"):  # CGNAT
            return False
        if ip in ipaddress.ip_network("192.0.0.0/24"):  # IETF protocol assignments
            return False
        if ip in ipaddress.ip_network("198.18.0.0/15"):  # benchmarking
            return False
    elif isinstance(ip, ipaddress.IPv6Address):
        if ip.sixtofour is not None or ip.teredo is not None:
            return False
    return True


def validate_fetch_url(url: str, *, policy: FetchPolicy) -> tuple[str, str, int]:
    """Validate scheme, userinfo, host and port; return (host, path_and_query, port)."""
    try:
        parsed = urlparse(url)
    except ValueError:
        raise UnsafeUrlError("Malformed URL")
    if parsed.scheme.lower() not in ALLOWED_SCHEMES:
        raise UnsafeUrlError("Unsupported URL scheme")
    if parsed.username or parsed.password:
        raise UnsafeUrlError("URL credentials are forbidden")
    host = parsed.hostname
    if not host:
        raise UnsafeUrlError("URL has no hostname")
    if host.lower() in METADATA_IPS or host.lower() in ("localhost", "metadata.google.internal"):
        raise UnsafeUrlError("Metadata or local endpoint is forbidden")
    # Reject raw IP literals that are not public before DNS resolution.
    try:
        ipaddress.ip_address(host.strip("[]"))
        if not is_safe_public_ip(host, allow_private_ips=policy.allow_private_ips):
            raise UnsafeUrlError("Target IP is not allowed")
    except ValueError:
        pass
    port = parsed.port or (443 if parsed.scheme.lower() == "https" else 80)
    if port not in policy.allowed_ports:
        raise UnsafeUrlError("Target port is not allowed")
    path = parsed.path or "/"
    if parsed.query:
        path += "?" + parsed.query
    return host, path, port


class SafeWebFetcher:
    """Bounded read-only HTTP/HTTPS fetcher."""

    def __init__(
        self,
        *,
        policy: FetchPolicy | None = None,
        resolver: Resolver | None = None,
        connect: Connector | None = None,
    ):
        self.policy = policy or FetchPolicy()
        self._resolver = resolver or socket.getaddrinfo
        self._connect = connect or asyncio.open_connection

    async def _resolve(self, host: str, port: int) -> str:
        try:
            infos = await asyncio.to_thread(self._resolver, host, port, socket.SOCK_STREAM)
        except (OSError, UnicodeError):
            raise FetchError("DNS resolution failed") from None
        addresses: list[str] = []
        for info in infos or ():
            sockaddr = info[4]
            if not sockaddr:
                continue
            addresses.append(str(sockaddr[0]))
        if not addresses:
            raise FetchError("No DNS records resolved")
        # Validate every record so a mixed record set cannot rebind to an internal IP.
        for address in addresses:
            if not is_safe_public_ip(address, allow_private_ips=self.policy.allow_private_ips):
                raise UnsafeUrlError("Resolved address is not allowed")
        return addresses[0]

    async def fetch(
        self,
        url: str,
        *,
        method: str = "GET",
        cancel_event: asyncio.Event | None = None,
    ) -> FetchedDocument:
        policy = self.policy
        if method.upper() not in READ_ONLY_METHODS:
            raise UnsafeUrlError("Only GET and HEAD requests are permitted")
        current = url
        total_bytes = 0
        for hop in range(policy.max_redirects + 1):
            if cancel_event is not None and cancel_event.is_set():
                raise ResearchCancelledError("Research was cancelled")
            host, path, port = validate_fetch_url(current, policy=policy)
            ip = await self._resolve(host, port)
            secure = current.lower().startswith("https://")
            ssl_ctx = ssl.create_default_context() if secure else None
            try:
                reader, writer = await asyncio.wait_for(
                    self._connect(ip, port, ssl=ssl_ctx, server_hostname=host if secure else None),
                    timeout=policy.connect_timeout_seconds,
                )
            except (OSError, ssl.SSLError, asyncio.TimeoutError):
                raise FetchError("Connection failed") from None
            try:
                request = (
                    f"{method.upper()} {path} HTTP/1.1\r\n"
                    f"Host: {host}\r\n"
                    f"User-Agent: {policy.user_agent}\r\n"
                    "Accept: text/html, application/xhtml+xml, text/plain, application/json;q=0.8\r\n"
                    "Accept-Encoding: identity\r\n"
                    "Connection: close\r\n\r\n"
                ).encode("ascii")
                writer.write(request)
                await asyncio.wait_for(writer.drain(), timeout=policy.connect_timeout_seconds)
                status, headers = await self._read_head(reader, policy.read_timeout_seconds)
                location = headers.get("location")
                if status in (301, 302, 303, 307, 308) and location:
                    next_url = urljoin(current, location)
                    if hop >= policy.max_redirects:
                        raise UnsafeUrlError("Too many redirects")
                    validate_fetch_url(next_url, policy=policy)
                    # Consume/discard remaining body on redirect before next hop.
                    await self._drain(reader, policy)
                    current = next_url
                    continue
                content_type = str(headers.get("content-type", "")).split(";", 1)[0].strip().lower()
                if content_type and content_type not in policy.allowed_content_types:
                    raise FetchError("Unsupported content type")
                body = await self._read_body(reader, headers, policy, cancel_event)
                total_bytes += len(body)
                if total_bytes > policy.max_total_bytes:
                    raise FetchError("Total response size limit exceeded")
            finally:
                writer.close()
                try:
                    await writer.wait_closed()
                except (OSError, AttributeError):
                    pass
            if status >= 400:
                raise FetchError("Remote page returned an error status")
            text = self._decode(body, headers)
            return FetchedDocument(
                requested_url=url,
                final_url=current,
                title="",
                content_type=content_type or "application/octet-stream",
                status_code=status,
                retrieved_at=datetime.now(timezone.utc).isoformat(),
                text=text,
                metadata={
                    "host": host,
                    "method": method.upper(),
                    "redirects": hop,
                    "response_bytes": len(body),
                    "content_encoding": headers.get("content-encoding", "identity"),
                },
                fingerprint=hashlib.sha256(text.encode("utf-8", "replace")).hexdigest(),
            )
        raise UnsafeUrlError("Too many redirects")

    async def _read_head(self, reader: asyncio.StreamReader, timeout: float) -> tuple[int, dict[str, str]]:
        try:
            line = await asyncio.wait_for(reader.readline(), timeout=timeout)
        except asyncio.TimeoutError:
            raise FetchError("Response header timeout") from None
        if not line or not line.startswith(b"HTTP/"):
            raise FetchError("Invalid HTTP response")
        parts = line.decode("latin-1", "replace").split()
        if len(parts) < 2 or not parts[1].isdigit():
            raise FetchError("Invalid HTTP status line")
        status = int(parts[1])
        headers: dict[str, str] = {}
        for _ in range(64):
            try:
                raw = await asyncio.wait_for(reader.readline(), timeout=timeout)
            except asyncio.TimeoutError:
                raise FetchError("Response header timeout") from None
            if not raw or raw in (b"\r\n", b"\n"):
                break
            if b":" not in raw:
                continue
            key, value = raw.decode("latin-1", "replace").split(":", 1)
            headers[key.strip().lower()] = value.strip()
        return status, headers

    async def _read_body(
        self,
        reader: asyncio.StreamReader,
        headers: dict[str, str],
        policy: FetchPolicy,
        cancel_event: asyncio.Event | None,
    ) -> bytes:
        declared = headers.get("content-length")
        if declared and declared.isdigit() and int(declared) > policy.max_response_bytes:
            raise FetchError("Response exceeds size limit")
        encoding = headers.get("content-encoding", "identity").lower()
        if encoding not in ("identity", "gzip", "deflate"):
            raise FetchError("Unsupported content encoding")
        chunks: list[bytes] = []
        size = 0
        while True:
            if cancel_event is not None and cancel_event.is_set():
                raise ResearchCancelledError("Research was cancelled")
            try:
                chunk = await asyncio.wait_for(reader.read(16384), timeout=policy.read_timeout_seconds)
            except asyncio.TimeoutError:
                raise FetchError("Response body timeout") from None
            if not chunk:
                break
            size += len(chunk)
            if size > policy.max_response_bytes:
                raise FetchError("Response exceeds size limit")
            chunks.append(chunk)
        raw = b"".join(chunks)
        if encoding == "gzip":
            return _bounded_decompress(gzip.decompress, raw, policy.max_decompressed_bytes)
        if encoding == "deflate":
            return _bounded_decompress(zlib.decompress, raw, policy.max_decompressed_bytes)
        return raw

    async def _drain(self, reader: asyncio.StreamReader, policy: FetchPolicy) -> None:
        size = 0
        while size <= policy.max_response_bytes:
            try:
                chunk = await asyncio.wait_for(reader.read(16384), timeout=min(2.0, policy.read_timeout_seconds))
            except (asyncio.TimeoutError, OSError):
                return
            if not chunk:
                return
            size += len(chunk)

    @staticmethod
    def _decode(body: bytes, headers: dict[str, str]) -> str:
        ctype = headers.get("content-type", "")
        charset = "utf-8"
        if "charset=" in ctype.lower():
            candidate = ctype.lower().split("charset=", 1)[1].split(";", 1)[0].strip().strip('"')
            if candidate in ("utf-8", "utf8", "latin-1", "iso-8859-1", "windows-1256", "cp1256", "ascii"):
                charset = "utf-8" if candidate == "utf8" else candidate
        return body.decode(charset, errors="replace")


def _bounded_decompress(func: Callable[[bytes], bytes], raw: bytes, limit: int) -> bytes:
    decompressor = zlib.decompressobj(16 + zlib.MAX_WBITS) if func is gzip.decompress else zlib.decompressobj()
    try:
        out = decompressor.decompress(raw, limit + 1)
    except zlib.error:
        raise FetchError("Malformed compressed response") from None
    if len(out) > limit or decompressor.unconsumed_tail:
        raise FetchError("Decompressed response exceeds size limit")
    try:
        out += decompressor.flush(limit + 1 - len(out))
    except zlib.error:
        raise FetchError("Malformed compressed response") from None
    if len(out) > limit:
        raise FetchError("Decompressed response exceeds size limit")
    return out
