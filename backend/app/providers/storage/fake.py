"""Deterministic in-memory storage provider (tests/local; never production)."""
from __future__ import annotations

import hashlib
import time
from collections.abc import AsyncIterator
from dataclasses import dataclass, field

from app.providers.storage.base import (
    DownloadResult,
    ObjectMeta,
    ProviderNotFoundError,
    StorageProvider,
    UploadResult,
)


@dataclass
class _FakeStoredObject:
    data: bytes
    content_type: str | None = None
    checksum_sha256: str | None = None
    created_at: float = field(default_factory=time.time)


class FakeStorageProvider:
    """In-memory S3-compatible fake provider used for unit tests and local development."""

    def __init__(self, bucket: str = "fake-bucket"):
        self.name = f"fake:{bucket}"
        self.bucket = bucket
        self._objects: dict[str, _FakeStoredObject] = {}

    async def upload(self, object_key: str, stream: AsyncIterator[bytes],
                     size_hint: int | None = None,
                     checksum_sha256: str | None = None,
                     content_type: str | None = None) -> UploadResult:
        data = bytearray()
        async for chunk in stream:
            if not isinstance(chunk, (bytes, bytearray, memoryview)):
                raise TypeError("Storage stream must yield bytes.")
            data.extend(chunk)
        blob = bytes(data)
        # The provider computes integrity from received bytes; client metadata
        # is never trusted as the digest.
        digest = hashlib.sha256(blob).hexdigest()
        self._objects[object_key] = _FakeStoredObject(
            data=blob, content_type=content_type, checksum_sha256=digest,
        )
        return UploadResult(
            object_key=object_key, size_bytes=len(blob),
            checksum_sha256=digest, exists=True,
        )

    async def download(self, object_key: str) -> DownloadResult:
        obj = self._objects.get(object_key)
        if obj is None:
            raise ProviderNotFoundError()

        async def _stream() -> AsyncIterator[bytes]:
            yield obj.data

        return DownloadResult(
            object_key=object_key, content_type=obj.content_type,
            size_bytes=len(obj.data), stream=_stream(),
        )

    async def delete(self, object_key: str) -> bool:
        self._objects.pop(object_key, None)
        return True

    async def exists(self, object_key: str) -> bool:
        return object_key in self._objects

    async def metadata(self, object_key: str) -> ObjectMeta:
        obj = self._objects.get(object_key)
        if obj is None:
            raise ProviderNotFoundError()
        return ObjectMeta(
            object_key=object_key,
            size_bytes=len(obj.data),
            checksum_sha256=obj.checksum_sha256,
            content_type=obj.content_type,
            created_at=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(obj.created_at)),
        )

    async def list_objects(self, prefix: str | None = None) -> list[ObjectMeta]:
        metas: list[ObjectMeta] = []
        for key in sorted(self._objects):
            if prefix and not key.startswith(prefix):
                continue
            metas.append(await self.metadata(key))
        return metas

    async def generate_upload_url(self, object_key: str, ttl_seconds: int,
                                  content_type: str | None = None) -> dict:
        return {"url": f"http://fake/{self.bucket}/{object_key}", "ttl_seconds": ttl_seconds}

    async def generate_download_url(self, object_key: str, ttl_seconds: int) -> str:
        return f"http://fake/{self.bucket}/{object_key}?signed=1"
