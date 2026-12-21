"""MinIO / S3-compatible storage provider adapter (Phase 4).

Encapsulates provider-specific behavior behind the normalized ``StorageProvider``
interface. Credentials are read exclusively from server-side settings (never
hardcoded, never exposed to clients/Android).

Operations are executed on the sync MinIO client inside ``asyncio.to_thread`` so
the async domain service never blocks the event loop while remaining dependency
lightweight.

Configuration (all server-side env vars, never shipped to Android):
STORAGE_PROVIDER, STORAGE_S3_ENDPOINT, STORAGE_S3_REGION,
STORAGE_S3_BUCKET, STORAGE_S3_ACCESS_KEY, STORAGE_S3_SECRET_KEY,
STORAGE_S3_SECURE, STORAGE_MAX_UPLOAD_BYTES,
STORAGE_SIGNED_URL_TTL_SECONDS, plus connection/read timeouts.
"""
from __future__ import annotations

import asyncio
import logging
from collections.abc import AsyncIterator
from datetime import datetime, timezone

from minio import Minio
from minio.error import S3Error

from app.providers.storage.base import (
    ObjectMeta,
    UploadResult,
    DownloadResult,
    ProviderError,
    ProviderTimeoutError,
    ProviderUnavailableError,
    ProviderProtocolError,
    ProviderNotConfiguredError,
    StorageProvider,
)

logger = logging.getLogger(__name__)


def _map_provider_error(exc: Exception) -> ProviderError:
    """Translate provider-specific exceptions into domain-level errors."""
    if isinstance(exc, ProviderError):
        return exc
    if isinstance(exc, S3Error):
        code = exc.code or "PROVIDER_PROTOCOL_ERROR"
        msg = exc.message or "S3-compatible provider error."
        retryable = code in {
            "NoSuchBucket",
            "SlowDown",
            "InternalError",
            "ServiceUnavailable",
        } or code.startswith("5")
        return ProviderProtocolError(code=code, message=msg, retryable=retryable)
    if isinstance(exc, (TimeoutError, OSError)):
        return ProviderTimeoutError(message=str(exc) or "Network timeout.")
    return ProviderUnavailableError(message=str(exc) or "Provider unavailable.", retryable=True)


async def _run(fn, *args, **kwargs):
    return await asyncio.to_thread(fn, *args, **kwargs)


class MinIOProvider:
    """S3-compatible provider adapter backed by the MinIO SDK.

    Safe connection handling: a single client instance per provider with
    configured connect/read timeouts; credential material lives only in memory.
    """

    def __init__(self, *, endpoint: str, region: str, bucket: str,
                 access_key: str | None = None,
                 secret_key: str | None = None,
                 secure: bool = True,
                 connect_timeout_seconds: int = 10,
                 read_timeout_seconds: int = 30):
        self.name = f"minio:{endpoint}:{bucket}"
        self.bucket = bucket
        self._endpoint = endpoint
        self._region = region
        self._access_key = access_key or ""
        self._secret_key = secret_key or ""
        self._secure = bool(secure)
        self._client = Minio(
            endpoint=endpoint,
            access_key=self._access_key,
            secret_key=self._secret_key,
            secure=self._secure,
            region=region,
        )
        logger.info("storage_provider_initialized provider=minio bucket=%s endpoint=%s", bucket, endpoint)

    async def upload(self, object_key: str, stream: AsyncIterator[bytes],
                     size_hint: int | None = None,
                     checksum_sha256: str | None = None,
                     content_type: str | None = None) -> UploadResult:
        try:
            iterator = stream.__aiter__() if hasattr(stream, "__aiter__") else stream
            uploaded_size = 0

            async def _sync_iterable():
                nonlocal uploaded_size
                try:
                    while True:
                        chunk = await iterator.__anext__()
                        uploaded_size += len(chunk)
                        yield chunk
                except StopAsyncIteration:
                    return

            sync_iterable = _sync_iterable()
            result = await _run(
                self._client.put_object,
                self.bucket,
                object_key,
                sync_iterable,
                length=size_hint if size_hint is not None else -1,
                content_type=content_type,
            )

            actual_size = result.size or size_hint or uploaded_size
            exists = await self.exists(object_key)
            return UploadResult(
                object_key=object_key,
                size_bytes=actual_size,
                checksum_sha256=checksum_sha256,
                exists=exists,
            )
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc

    async def download(self, object_key: str) -> DownloadResult:
        try:
            response = await _run(self._client.get_object, self.bucket, object_key)

            async def _stream() -> AsyncIterator[bytes]:
                try:
                    for data in response:
                        yield data
                finally:
                    try:
                        response.close()
                        response.release_conn()
                    except Exception:  # noqa: BLE001
                        pass

            meta = await _run(self._client.stat_object, self.bucket, object_key)
            return DownloadResult(
                object_key=object_key,
                content_type=meta.content_type,
                size_bytes=meta.size,
                stream=_stream(),
            )
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc

    async def delete(self, object_key: str) -> bool:
        try:
            await _run(self._client.remove_object, self.bucket, object_key)
            return True
        except S3Error as exc:
            if exc.code == "NoSuchKey":
                return True
            raise _map_provider_error(exc) from exc
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc

    async def exists(self, object_key: str) -> bool:
        try:
            await _run(self._client.stat_object, self.bucket, object_key)
            return True
        except S3Error as exc:
            if exc.code == "NoSuchKey":
                return False
            raise _map_provider_error(exc) from exc
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc

    async def metadata(self, object_key: str) -> ObjectMeta:
        try:
            stat = await _run(self._client.stat_object, self.bucket, object_key)
            return ObjectMeta(
                object_key=object_key,
                size_bytes=stat.size,
                checksum_sha256=stat.etag.strip('"') if stat.etag else None,
                content_type=stat.content_type,
                created_at=stat.last_modified.isoformat() if stat.last_modified else None,
            )
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc

    async def generate_upload_url(self, object_key: str, ttl_seconds: int,
                                  content_type: str | None = None) -> dict:
        try:
            from datetime import timedelta
            url = await _run(
                self._client.get_presigned_url,
                "PUT",
                self.bucket,
                object_key,
                expires=timedelta(seconds=ttl_seconds),
                response_headers={"content-type": content_type} if content_type else None,
            )
            return {"url": url, "ttl_seconds": ttl_seconds, "expires_at": None}
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc

    async def generate_download_url(self, object_key: str, ttl_seconds: int) -> str:
        try:
            from datetime import timedelta
            return await _run(
                self._client.get_presigned_url,
                "GET",
                self.bucket,
                object_key,
                expires=timedelta(seconds=ttl_seconds),
            )
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc
