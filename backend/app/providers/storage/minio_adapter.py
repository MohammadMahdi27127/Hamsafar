"""MinIO / S3-compatible storage provider adapter (Phase 4).

Encapsulates provider-specific behavior behind the normalized ``StorageProvider``
interface. Credentials are read exclusively from server-side settings (never
hardcoded, never exposed to clients/Android).

Operations are executed on the sync MinIO client inside ``asyncio.to_thread`` so
the async domain service never blocks the event loop. Uploads are bridged from
the async byte stream into a bounded spooled temporary file because the MinIO
SDK requires a synchronous ``BinaryIO`` payload with a known length.
"""
from __future__ import annotations

import asyncio
import hashlib
import logging
import re
import tempfile
from collections.abc import AsyncIterator
from datetime import datetime, timedelta, timezone

try:  # pragma: no cover - availability is exercised by dependency tests
    import urllib3
    from urllib3.exceptions import MaxRetryError, TimeoutError as UrllibTimeoutError
except Exception:  # noqa: BLE001 - optional transport module
    urllib3 = None  # type: ignore[assignment]
    MaxRetryError = ()  # type: ignore[assignment,misc]
    UrllibTimeoutError = ()  # type: ignore[assignment,misc]

try:  # pragma: no cover - missing dependency is handled at initialization
    from minio import Minio
    from minio.error import S3Error
except Exception:  # noqa: BLE001
    Minio = None  # type: ignore[assignment]
    S3Error = None  # type: ignore[assignment,misc]

from app.providers.storage.base import (
    DownloadResult,
    ObjectMeta,
    ProviderError,
    ProviderNotFoundError,
    ProviderNotConfiguredError,
    ProviderProtocolError,
    ProviderTimeoutError,
    ProviderUnavailableError,
    StorageProvider,
    UploadResult,
)

logger = logging.getLogger(__name__)

_SHA256_RE = re.compile(r"^[0-9a-fA-F]{64}$")
_SPOOL_MEMORY_LIMIT = 8 * 1024 * 1024
_DOWNLOAD_CHUNK_SIZE = 64 * 1024


def _map_provider_error(exc: Exception) -> ProviderError:
    """Translate provider-specific exceptions into safe normalized errors.

    Raw S3 error messages are never propagated because they may contain request
    details; messages returned upward are generic and secret-free.
    """
    if isinstance(exc, ProviderError):
        return exc
    if S3Error is not None and isinstance(exc, S3Error):
        code = str(getattr(exc, "code", "") or "")
        if code in {"NoSuchKey", "NoSuchObject", "NotFound", "404"}:
            return ProviderNotFoundError()
        if code == "NoSuchBucket":
            return ProviderUnavailableError(
                "Storage bucket is unavailable.", retryable=False,
            )
        if code in {
            "InvalidAccessKeyId", "SignatureDoesNotMatch", "AccessDenied",
            "InvalidToken", "ExpiredToken", "TokenExpired",
        }:
            return ProviderNotConfiguredError(
                "Storage provider rejected its configured credentials."
            )
        retryable = code in {
            "SlowDown", "InternalError", "ServiceUnavailable", "RequestTimeout",
        } or code.startswith("5")
        if retryable:
            return ProviderUnavailableError(
                "Storage provider is temporarily unavailable.", retryable=True,
            )
        return ProviderProtocolError(
            "Storage provider returned an error response.", retryable=False,
        )
    if isinstance(exc, (TimeoutError,)) or (
        UrllibTimeoutError and isinstance(exc, UrllibTimeoutError)
    ):
        return ProviderTimeoutError()
    if MaxRetryError and isinstance(exc, MaxRetryError):
        reason = getattr(exc, "reason", None)
        if isinstance(reason, (TimeoutError,)) or (
            UrllibTimeoutError and isinstance(reason, UrllibTimeoutError)
        ):
            return ProviderTimeoutError()
        return ProviderUnavailableError("Storage provider connection failed.", retryable=True)
    if isinstance(exc, (ConnectionError, OSError)):
        return ProviderUnavailableError("Storage provider connection failed.", retryable=True)
    return ProviderUnavailableError("Storage provider request failed.", retryable=True)


async def _run(fn, *args, **kwargs):
    return await asyncio.to_thread(fn, *args, **kwargs)


def _valid_endpoint(endpoint: str) -> bool:
    if not endpoint or any(ch.isspace() for ch in endpoint):
        return False
    if "://" in endpoint or "/" in endpoint or "@" in endpoint or "?" in endpoint:
        return False
    if endpoint.startswith("["):
        return True  # bracketed IPv6 with optional port
    if endpoint.count(":") == 1:
        host, port = endpoint.rsplit(":", 1)
        return bool(host) and port.isdigit()
    return endpoint.count(":") == 0


def _checksum_from_metadata(metadata) -> str | None:
    """Extract only the backend-owned SHA-256 metadata value (never ETag)."""
    if not metadata:
        return None
    value = None
    try:
        for key in ("x-amz-meta-sha256", "sha256", "X-Amz-Meta-Sha256"):
            try:
                candidate = metadata.get(key)
            except Exception:  # noqa: BLE001
                candidate = None
            if candidate:
                value = str(candidate).strip().strip('"')
                break
    except Exception:  # noqa: BLE001
        return None
    if value and _SHA256_RE.match(value):
        return value.lower()
    return None


def _close_response(response) -> None:
    try:
        response.close()
    except Exception:  # noqa: BLE001
        pass
    try:
        response.release_conn()
    except Exception:  # noqa: BLE001
        pass


class MinIOProvider:
    """S3-compatible provider adapter backed by the MinIO SDK."""

    def __init__(self, *, endpoint: str, region: str, bucket: str,
                 access_key: str | None = None,
                 secret_key: str | None = None,
                 secure: bool = True,
                 connect_timeout_seconds: int = 10,
                 read_timeout_seconds: int = 30):
        if Minio is None:
            raise ProviderNotConfiguredError("Storage provider SDK is not available.")
        if not bucket or not region or not _valid_endpoint(endpoint):
            raise ProviderNotConfiguredError("Storage provider configuration is invalid.")
        self.name = f"minio:{endpoint}:{bucket}"
        self.bucket = bucket
        self._endpoint = endpoint
        self._region = region
        self._access_key = access_key or ""
        self._secret_key = secret_key or ""
        self._secure = bool(secure)
        http_client = None
        if urllib3 is not None:
            try:
                http_client = urllib3.PoolManager(
                    timeout=urllib3.Timeout(
                        connect=float(max(1, connect_timeout_seconds)),
                        read=float(max(1, read_timeout_seconds)),
                    ),
                    maxsize=10,
                    retries=False,
                )
            except Exception:  # noqa: BLE001
                http_client = None
        try:
            self._client = Minio(
                endpoint=endpoint,
                access_key=self._access_key,
                secret_key=self._secret_key,
                secure=self._secure,
                region=region,
                http_client=http_client,
            )
        except Exception as exc:  # noqa: BLE001 - do not leak configuration details
            raise ProviderNotConfiguredError(
                "Storage provider could not be initialized."
            ) from exc
        logger.info(
            "storage_provider_initialized provider=minio bucket=%s endpoint=%s",
            bucket, endpoint,
        )

    async def upload(self, object_key: str, stream: AsyncIterator[bytes],
                     size_hint: int | None = None,
                     checksum_sha256: str | None = None,
                     content_type: str | None = None) -> UploadResult:
        try:
            spool = tempfile.SpooledTemporaryFile(
                max_size=_SPOOL_MEMORY_LIMIT, mode="w+b",
            )
            try:
                hasher = hashlib.sha256()
                total = 0
                async for chunk in stream:
                    if not chunk:
                        continue
                    if not isinstance(chunk, (bytes, bytearray, memoryview)):
                        raise ProviderProtocolError("Storage stream yielded a non-byte chunk.")
                    blob = bytes(chunk)
                    total += len(blob)
                    hasher.update(blob)
                    spool.write(blob)
                if size_hint is not None and total != size_hint:
                    raise ProviderProtocolError(
                        "Uploaded content length did not match the expected size."
                    )
                digest = hasher.hexdigest()
                spool.seek(0)

                def _put():
                    return self._client.put_object(
                        self.bucket,
                        object_key,
                        spool,
                        length=total,
                        content_type=content_type or "application/octet-stream",
                        metadata={"sha256": digest},
                    )

                await _run(_put)
                meta = await self.metadata(object_key)
                if meta.size_bytes != total:
                    raise ProviderProtocolError(
                        "Provider reported an unexpected object size after upload."
                    )
                if meta.checksum_sha256 and meta.checksum_sha256 != digest:
                    raise ProviderProtocolError(
                        "Provider checksum does not match uploaded content."
                    )
                return UploadResult(
                    object_key=object_key,
                    size_bytes=total,
                    checksum_sha256=digest,
                    exists=True,
                )
            finally:
                try:
                    spool.close()
                except Exception:  # noqa: BLE001
                    pass
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc

    async def download(self, object_key: str) -> DownloadResult:
        try:
            meta = await self.metadata(object_key)
            response = await _run(self._client.get_object, self.bucket, object_key)

            async def _stream() -> AsyncIterator[bytes]:
                try:
                    while True:
                        chunk = await _run(response.read, _DOWNLOAD_CHUNK_SIZE)
                        if not chunk:
                            break
                        yield bytes(chunk)
                finally:
                    await _run(_close_response, response)

            return DownloadResult(
                object_key=object_key,
                content_type=meta.content_type,
                size_bytes=meta.size_bytes,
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
        except ProviderNotFoundError:
            return True
        except Exception as exc:  # noqa: BLE001
            mapped = _map_provider_error(exc)
            if isinstance(mapped, ProviderNotFoundError):
                return True
            raise mapped from exc

    async def exists(self, object_key: str) -> bool:
        try:
            await _run(self._client.stat_object, self.bucket, object_key)
            return True
        except ProviderError as exc:
            if isinstance(exc, ProviderNotFoundError):
                return False
            raise
        except Exception as exc:  # noqa: BLE001
            mapped = _map_provider_error(exc)
            if isinstance(mapped, ProviderNotFoundError):
                return False
            raise mapped from exc

    async def metadata(self, object_key: str) -> ObjectMeta:
        try:
            stat = await _run(self._client.stat_object, self.bucket, object_key)
            if stat is None:
                raise ProviderProtocolError("Storage provider returned no metadata.")
            raw_size = getattr(stat, "size", None)
            if not isinstance(raw_size, int) or raw_size < 0:
                raise ProviderProtocolError("Storage provider returned an invalid size.")
            metadata = getattr(stat, "metadata", None)
            last_modified = getattr(stat, "last_modified", None)
            created_at = (
                last_modified.astimezone(timezone.utc).isoformat()
                if isinstance(last_modified, datetime)
                else None
            )
            content_type = getattr(stat, "content_type", None)
            return ObjectMeta(
                object_key=object_key,
                size_bytes=raw_size,
                checksum_sha256=_checksum_from_metadata(metadata),
                content_type=str(content_type) if content_type else None,
                created_at=created_at,
            )
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc

    async def list_objects(self, prefix: str | None = None) -> list[ObjectMeta]:
        try:
            def _list():
                return list(self._client.list_objects(
                    self.bucket, prefix=prefix, recursive=True,
                    include_user_meta=True,
                ))

            rows = await _run(_list)
            metas: list[ObjectMeta] = []
            for obj in rows:
                raw_size = getattr(obj, "size", None)
                if not isinstance(raw_size, int) or raw_size < 0:
                    raise ProviderProtocolError("Storage provider returned an invalid listing.")
                last_modified = getattr(obj, "last_modified", None)
                created_at = (
                    last_modified.astimezone(timezone.utc).isoformat()
                    if isinstance(last_modified, datetime) else None
                )
                content_type = getattr(obj, "content_type", None)
                metas.append(ObjectMeta(
                    object_key=str(obj.object_name),
                    size_bytes=raw_size,
                    checksum_sha256=_checksum_from_metadata(getattr(obj, "metadata", None)),
                    content_type=str(content_type) if content_type else None,
                    created_at=created_at,
                ))
            return sorted(metas, key=lambda item: item.object_key)
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc

    async def generate_upload_url(self, object_key: str, ttl_seconds: int,
                                  content_type: str | None = None) -> dict:
        try:
            ttl = max(1, int(ttl_seconds))
            url = await _run(
                self._client.get_presigned_url,
                "PUT",
                self.bucket,
                object_key,
                expires=timedelta(seconds=ttl),
                response_headers=(
                    {"content-type": content_type} if content_type else None
                ),
            )
            expires_at = (datetime.now(timezone.utc) + timedelta(seconds=ttl)).isoformat()
            return {"url": url, "ttl_seconds": ttl, "expires_at": expires_at}
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc

    async def generate_download_url(self, object_key: str, ttl_seconds: int) -> str:
        try:
            ttl = max(1, int(ttl_seconds))
            return await _run(
                self._client.get_presigned_url,
                "GET",
                self.bucket,
                object_key,
                expires=timedelta(seconds=ttl),
            )
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001
            raise _map_provider_error(exc) from exc
