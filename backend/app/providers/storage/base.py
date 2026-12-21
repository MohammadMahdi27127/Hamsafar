"""Storage provider abstraction (Phase 4, C-02 boundary).

A storage provider only *proposes*: it never authorizes anything — authorization
is the Policy Engine's job (§62) and ownership is enforced by the Storage domain
service on top of the provider. Provider-specific behavior stays isolated in
``app.providers.storage`` and is configured from server-side settings.

Normalized provider error codes — the only codes emitted upward:
PROVIDER_TIMEOUT, PROVIDER_UNAVAILABLE, PROVIDER_PROTOCOL_ERROR,
PROVIDER_NOT_CONFIGURED, PROVIDER_NOT_FOUND.
"""
from __future__ import annotations

from collections.abc import AsyncIterator
from dataclasses import dataclass
from typing import Protocol, runtime_checkable

# Normalized provider error codes — the only codes emitted upward.
PROVIDER_TIMEOUT = "PROVIDER_TIMEOUT"
PROVIDER_UNAVAILABLE = "PROVIDER_UNAVAILABLE"
PROVIDER_PROTOCOL_ERROR = "PROVIDER_PROTOCOL_ERROR"
PROVIDER_NOT_CONFIGURED = "PROVIDER_NOT_CONFIGURED"
PROVIDER_NOT_FOUND = "PROVIDER_NOT_FOUND"


class ProviderError(Exception):
    """Normalized provider failure (never carries provider raw payloads/secrets)."""

    def __init__(self, code: str, message: str, *, retryable: bool = False):
        super().__init__(message)
        self.code = code
        self.message = message
        self.retryable = retryable


class ProviderTimeoutError(ProviderError):
    def __init__(self, message: str = "Storage provider timed out."):
        super().__init__(PROVIDER_TIMEOUT, message, retryable=True)


class ProviderUnavailableError(ProviderError):
    def __init__(self, message: str = "Storage provider is unavailable.",
                 *, retryable: bool = True, code: str = PROVIDER_UNAVAILABLE):
        super().__init__(code, message, retryable=retryable)


class ProviderProtocolError(ProviderError):
    """Provider returned a malformed/unparseable response."""

    def __init__(self, message: str = "Storage provider returned a malformed response.",
                 *, code: str = PROVIDER_PROTOCOL_ERROR, retryable: bool = False):
        super().__init__(code, message, retryable=retryable)


class ProviderNotConfiguredError(ProviderError):
    def __init__(self, message: str = "Storage provider is not configured."):
        super().__init__(PROVIDER_NOT_CONFIGURED, message, retryable=False)


class ProviderNotFoundError(ProviderError):
    """The requested object does not exist in the provider (not an outage)."""

    def __init__(self, message: str = "Storage object was not found in the provider."):
        super().__init__(PROVIDER_NOT_FOUND, message, retryable=False)


@dataclass(frozen=True)
class ObjectMeta:
    """Normalized object metadata returned by a storage provider."""

    object_key: str
    size_bytes: int
    checksum_sha256: str | None
    content_type: str | None
    created_at: str | None


@dataclass(frozen=True)
class UploadResult:
    """Result of a verified provider upload."""

    object_key: str
    size_bytes: int
    checksum_sha256: str | None
    exists: bool


@dataclass(frozen=True)
class DownloadResult:
    """Result of a provider download."""

    object_key: str
    content_type: str | None
    size_bytes: int | None
    stream: AsyncIterator[bytes]


@runtime_checkable
class StorageProvider(Protocol):
    """Provider-neutral object-storage interface.

    Implementations: MinIOProvider (S3-compatible), S3Provider (boto3),
    FakeStorageProvider (tests/local).
    """

    name: str
    bucket: str

    async def upload(self, object_key: str, stream: AsyncIterator[bytes],
                     size_hint: int | None = None,
                     checksum_sha256: str | None = None,
                     content_type: str | None = None) -> UploadResult:
        """Upload object content. Returns verified metadata."""
        ...

    async def download(self, object_key: str) -> DownloadResult:
        """Download object content as a streaming iterator."""
        ...

    async def delete(self, object_key: str) -> bool:
        """Delete object. Returns True if deleted or already absent."""
        ...

    async def exists(self, object_key: str) -> bool:
        """Check whether an object exists."""
        ...

    async def metadata(self, object_key: str) -> ObjectMeta:
        """Retrieve object metadata."""
        ...

    async def list_objects(self, prefix: str | None = None) -> list[ObjectMeta]:
        """List provider objects under an optional key prefix."""
        ...

    async def generate_upload_url(self, object_key: str, ttl_seconds: int,
                                  content_type: str | None = None) -> dict:
        """Generate a short-lived direct upload target if direct uploads flow."""
        ...

    async def generate_download_url(self, object_key: str, ttl_seconds: int) -> str:
        """Generate a short-lived signed download URL."""
        ...
