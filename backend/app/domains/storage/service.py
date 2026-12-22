"""Storage domain service (Phase 4).

Owns upload/download/delete lifecycle, quota reservation accounting, provider
verification/compensation and request idempotency. Every database operation is
scoped by the authenticated ``user_id`` supplied by the API layer; object keys
are always backend-generated.
"""
from __future__ import annotations

import asyncio
import hashlib
import json
import logging
import re
import tempfile
import uuid
from collections.abc import AsyncIterator
from datetime import datetime, timedelta, timezone

from sqlalchemy import select
from sqlalchemy.exc import IntegrityError

from app.core.config import Settings
from app.core.errors import (
    AppError,
    ConflictAppError,
    DependencyUnavailableError,
    NotFoundAppError,
    ValidationAppError,
)
from app.db.models.planner import IdempotencyRecord
from app.domains.storage.repository import USED_STATUSES, StorageRepository
from app.providers.storage import (
    ProviderError,
    ProviderNotFoundError,
    ProviderProtocolError,
    ProviderTimeoutError,
    StorageProvider,
    get_storage_provider,
)

logger = logging.getLogger(__name__)

DEFAULT_MAX_UPLOAD_BYTES = 100 * 1024 * 1024
_IDEMPOTENCY_SCOPE = "storage.upload"
_IDEMPOTENCY_TTL = timedelta(hours=24)
_SHA256_RE = re.compile(r"^[0-9a-fA-F]{64}$")
_CHUNK_LIMIT = 1024 * 1024


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _aware(value: datetime | None) -> datetime:
    if value is None:
        return _now()
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc)


def _iso(value: datetime | None) -> str | None:
    if value is None:
        return None
    return _aware(value).isoformat()


def _sanitize_filename(filename: str | None) -> str | None:
    if not filename or not isinstance(filename, str):
        return None
    # Never preserve path traversal or control characters in display names.
    name = filename.replace("\\", "/").rsplit("/", 1)[-1]
    name = "".join(ch for ch in name if ch.isprintable() and ch not in '<>:"|?*')
    name = name.strip().strip(".")
    if not name:
        return None
    return name[:255]


def _sanitize_content_type(value: str | None) -> str | None:
    if not value or not isinstance(value, str):
        return None
    cleaned = value.replace("\r", "").replace("\n", "").strip()
    if not cleaned:
        return None
    return cleaned[:160]


def _normalize_checksum(value: str | None) -> str | None:
    if value is None:
        return None
    candidate = str(value).strip().lower()
    if not candidate:
        return None
    if not _SHA256_RE.match(candidate):
        raise ValidationAppError(
            "checksum_sha256 must be a 64-character hex SHA-256 digest.",
            details=[{"field": "checksum_sha256", "type": "format"}],
        )
    return candidate


def _wire_object(obj) -> dict:
    return {
        "id": str(obj.id),
        "user_id": str(obj.user_id),
        "object_key": obj.object_key,
        "original_name": obj.original_name,
        "mime_type": obj.mime_type,
        "size_bytes": obj.size_bytes,
        "checksum_sha256": obj.checksum_sha256,
        "status": obj.status,
        "created_at": _iso(obj.created_at),
        "updated_at": _iso(obj.updated_at),
        "deleted_at": _iso(obj.deleted_at),
    }


async def _as_async_chunks(source) -> AsyncIterator[bytes]:
    if isinstance(source, (bytes, bytearray, memoryview)):
        blob = bytes(source)
        if blob:
            yield blob
        return
    if isinstance(source, str):
        raise ValidationAppError("Upload content must be bytes.")
    async for chunk in source:
        if not chunk:
            continue
        if not isinstance(chunk, (bytes, bytearray, memoryview)):
            raise ValidationAppError("Upload content must be bytes.")
        yield bytes(chunk)


async def _spool_source(source, limit_bytes: int):
    spool = tempfile.SpooledTemporaryFile(
        max_size=8 * 1024 * 1024, mode="w+b",
    )
    hasher = hashlib.sha256()
    total = 0
    try:
        async for chunk in _as_async_chunks(source):
            total += len(chunk)
            if limit_bytes and total > limit_bytes:
                raise ValidationAppError(
                    f"File exceeds maximum upload size of {limit_bytes} bytes.",
                    details=[{"field": "file", "type": "too_large"}],
                )
            hasher.update(chunk)
            spool.write(chunk)
        spool.seek(0)
    except BaseException:
        spool.close()
        raise
    return spool, total, hasher.hexdigest()


async def _spool_chunks(spool):
    while True:
        chunk = spool.read(64 * 1024)
        if not chunk:
            break
        yield chunk


class _CountingStream:
    """Wrap an async byte stream with server-side limit and integrity checks."""

    def __init__(self, source: AsyncIterator[bytes], limit_bytes: int):
        self._source = source
        self._limit = limit_bytes
        self.total = 0
        self._hasher = hashlib.sha256()

    def __aiter__(self) -> "_CountingStream":
        return self

    async def __anext__(self) -> bytes:
        chunk = await self._source.__anext__()
        if not isinstance(chunk, (bytes, bytearray, memoryview)):
            raise ValidationAppError("Upload content must be bytes.")
        blob = bytes(chunk)
        self.total += len(blob)
        if self._limit and self.total > self._limit:
            raise ValidationAppError(
                f"File exceeds maximum upload size of {self._limit} bytes.",
                details=[{"field": "file", "type": "too_large"}],
            )
        self._hasher.update(blob)
        return blob

    @property
    def hexdigest(self) -> str:
        return self._hasher.hexdigest()


class StorageService:
    """Service for storage object lifecycle and provider abstraction."""

    def __init__(self, session_factory, settings: Settings | None = None, *,
                 provider: StorageProvider | None = None):
        if hasattr(session_factory, "session_factory"):
            session_factory = session_factory.session_factory
        if not callable(session_factory):
            raise TypeError("StorageService requires a session_factory callable.")
        self._factory = session_factory
        self._settings = settings
        self._provider = provider

    # -- configuration / provider ------------------------------------------
    @property
    def provider(self) -> StorageProvider:
        if self._provider is None:
            if self._settings is None:
                raise DependencyUnavailableError("Storage provider is not configured.")
            try:
                self._provider = get_storage_provider(self._settings)
            except ProviderError as exc:
                logger.warning("storage_provider_unavailable code=%s", exc.code)
                raise DependencyUnavailableError(
                    "Storage provider is not configured or not available."
                ) from exc
            except Exception as exc:  # noqa: BLE001 - fail closed, no config leak
                logger.warning("storage_provider_init_failed type=%s", type(exc).__name__)
                raise DependencyUnavailableError(
                    "Storage provider is not configured or not available."
                ) from exc
        return self._provider

    @property
    def max_upload_bytes(self) -> int:
        value = getattr(self._settings, "storage_max_upload_bytes", None)
        if isinstance(value, int) and value > 0:
            return value
        return DEFAULT_MAX_UPLOAD_BYTES

    def _signed_url_ttl(self) -> int:
        value = getattr(self._settings, "storage_signed_url_ttl_seconds", None)
        if isinstance(value, int) and value > 0:
            return value
        return 3600

    def _map_app_error(self, exc: Exception) -> AppError:
        if isinstance(exc, AppError):
            return exc
        if isinstance(exc, ProviderNotFoundError):
            return NotFoundAppError("Storage object not found.")
        if isinstance(exc, ProviderTimeoutError):
            return DependencyUnavailableError("Storage provider timed out.")
        if isinstance(exc, ProviderProtocolError):
            return DependencyUnavailableError("Storage provider returned an invalid response.")
        if isinstance(exc, ProviderError):
            return DependencyUnavailableError("Storage provider is unavailable.")
        logger.error("storage_unexpected_error type=%s", type(exc).__name__)
        return DependencyUnavailableError("Storage request could not be completed.")

    async def _provider_error(self, exc: ProviderError) -> None:
        raise self._map_app_error(exc) from exc

    # -- idempotency -------------------------------------------------------
    async def _claim_idempotency(self, user_id: uuid.UUID, key: str,
                                 request_hash: str) -> tuple[uuid.UUID | None, dict | None]:
        now = _now()
        async with self._factory() as session:
            result = await session.execute(
                select(IdempotencyRecord).where(
                    IdempotencyRecord.user_id == user_id,
                    IdempotencyRecord.operation_scope == _IDEMPOTENCY_SCOPE,
                    IdempotencyRecord.idempotency_key == key,
                )
            )
            existing = result.scalar_one_or_none()
            if existing is not None:
                if existing.request_hash != request_hash:
                    raise ConflictAppError(
                        "Idempotency key reused with a different payload.",
                        code="IDEMPOTENCY_KEY_REUSED",
                    )
                if existing.status == "completed" and existing.response_reference:
                    body = existing.response_reference.get("body")
                    if isinstance(body, dict):
                        return None, body
                if _aware(existing.expires_at) > now:
                    raise ConflictAppError(
                        "Request with this idempotency key is in progress.",
                        code="IDEMPOTENCY_IN_PROGRESS",
                        details=[{"field": "Idempotency-Key", "type": "processing"}],
                    )
                await session.delete(existing)
                await session.flush()
            record_id = uuid.uuid4()
            session.add(IdempotencyRecord(
                id=record_id,
                user_id=user_id,
                operation_scope=_IDEMPOTENCY_SCOPE,
                idempotency_key=key,
                request_hash=request_hash,
                status="processing",
                expires_at=now + _IDEMPOTENCY_TTL,
            ))
            try:
                await session.commit()
                return record_id, None
            except IntegrityError:
                await session.rollback()
        # Concurrent claim won the race: inspect the winner and replay/refuse.
        async with self._factory() as session:
            result = await session.execute(
                select(IdempotencyRecord).where(
                    IdempotencyRecord.user_id == user_id,
                    IdempotencyRecord.operation_scope == _IDEMPOTENCY_SCOPE,
                    IdempotencyRecord.idempotency_key == key,
                )
            )
            winner = result.scalar_one_or_none()
            if winner is None:
                raise ConflictAppError(
                    "Idempotency request is being processed.", code="IDEMPOTENCY_IN_PROGRESS",
                )
            if winner.request_hash != request_hash:
                raise ConflictAppError(
                    "Idempotency key reused with a different payload.",
                    code="IDEMPOTENCY_KEY_REUSED",
                )
            if winner.status == "completed" and winner.response_reference:
                body = winner.response_reference.get("body")
                if isinstance(body, dict):
                    return None, body
            raise ConflictAppError(
                "Request with this idempotency key is in progress.",
                code="IDEMPOTENCY_IN_PROGRESS",
                details=[{"field": "Idempotency-Key", "type": "processing"}],
            )

    async def _complete_idempotency(self, record_id: uuid.UUID | None, body: dict) -> None:
        if record_id is None:
            return
        try:
            async with self._factory() as session:
                record = await session.get(IdempotencyRecord, record_id)
                if record is not None:
                    record.status = "completed"
                    record.response_reference = {"status": 201, "body": body}
                    record.updated_at = _now()
                    await session.commit()
        except Exception as exc:  # noqa: BLE001 - response already persisted
            logger.warning("storage_idempotency_complete_failed type=%s", type(exc).__name__)

    async def _release_idempotency(self, record_id: uuid.UUID | None) -> None:
        if record_id is None:
            return
        try:
            async with self._factory() as session:
                record = await session.get(IdempotencyRecord, record_id)
                if record is not None:
                    await session.delete(record)
                    await session.commit()
        except Exception as exc:  # noqa: BLE001
            logger.warning("storage_idempotency_release_failed type=%s", type(exc).__name__)

    # -- reads -------------------------------------------------------------
    async def _get_record(self, user_id: uuid.UUID, object_id: uuid.UUID | None = None,
                          object_key: str | None = None):
        async with self._factory() as session:
            repo = StorageRepository(session)
            if object_id is not None:
                obj = await repo.get_object_by_id(user_id, object_id)
            elif object_key is not None:
                obj = await repo.get_object(user_id, object_key)
            else:
                obj = None
        if obj is None:
            raise NotFoundAppError("Storage object not found.")
        return obj

    async def get_object(self, user_id: uuid.UUID, object_id: uuid.UUID) -> dict:
        """Return verified metadata and a short-lived signed URL for an active object."""
        obj = await self._get_record(user_id, object_id=object_id)
        if obj.status != "active":
            raise NotFoundAppError("Storage object not found.")
        provider = self.provider
        try:
            meta = await provider.metadata(obj.object_key)
        except ProviderError as exc:
            raise self._map_app_error(exc) from exc
        if meta.size_bytes != obj.size_bytes:
            raise DependencyUnavailableError(
                "Storage object integrity could not be verified."
            )
        if meta.checksum_sha256 and obj.checksum_sha256 and meta.checksum_sha256 != obj.checksum_sha256:
            raise DependencyUnavailableError(
                "Storage object integrity could not be verified."
            )
        signed_url = None
        try:
            signed_url = await provider.generate_download_url(
                obj.object_key, ttl_seconds=self._signed_url_ttl()
            )
        except ProviderError as exc:
            logger.warning("storage_signed_url_failed code=%s", exc.code)
            signed_url = None
        data = _wire_object(obj)
        data["download_url"] = signed_url
        data["content_type"] = meta.content_type or obj.mime_type
        return data

    async def list_objects(self, user_id: uuid.UUID, limit: int = 100,
                           offset: int = 0) -> dict:
        async with self._factory() as session:
            return await StorageRepository(session).list_objects(
                user_id, limit=limit, offset=offset
            )

    async def get_usage(self, user_id: uuid.UUID) -> dict:
        async with self._factory() as session:
            usage = await StorageRepository(session).compute_usage(user_id)
        usage["max_upload_bytes"] = self.max_upload_bytes
        return usage

    # -- lifecycle: upload -------------------------------------------------
    async def upload_file(
        self,
        user_id: uuid.UUID,
        stream,
        filename: str | None = None,
        content_type: str | None = None,
        checksum_sha256: str | None = None,
        idempotency_key: str | None = None,
        size_hint: int | None = None,
        request_hash: str | None = None,
    ) -> dict:
        """Stream bytes to the provider, verify, then persist metadata atomically.

        Provider upload happens between a durable reservation and finalization.
        Partial failures compensate both provider state and reservation/quota.
        """
        if not isinstance(user_id, uuid.UUID):
            user_id = uuid.UUID(str(user_id))
        safe_filename = _sanitize_filename(filename)
        safe_content_type = _sanitize_content_type(content_type)
        client_checksum = _normalize_checksum(checksum_sha256)
        limit = self.max_upload_bytes
        if size_hint is not None:
            if not isinstance(size_hint, int) or size_hint < 0:
                raise ValidationAppError("Upload size metadata is invalid.")
            if size_hint > limit:
                raise ValidationAppError(
                    f"File exceeds maximum upload size of {limit} bytes.",
                    details=[{"field": "file", "type": "too_large"}],
                )
        key: str | None = None
        if idempotency_key is not None:
            key = str(idempotency_key).strip()
            if not key or len(key) > 160:
                raise ValidationAppError(
                    "Idempotency-Key must be 1-160 characters.",
                    details=[{"field": "Idempotency-Key", "type": "format"}],
                )
        spool = None
        content_sha256: str | None = None
        content_size: int | None = None
        if key is not None:
            spool, content_size, content_sha256 = await _spool_source(stream, limit)
            if client_checksum and client_checksum != content_sha256:
                spool.close()
                raise ValidationAppError(
                    "Checksum mismatch: provided checksum does not match uploaded content.",
                    details=[{"field": "checksum_sha256", "type": "mismatch"}],
                )

        if request_hash is None:
            request_hash = hashlib.sha256(json.dumps({
                "filename": safe_filename,
                "content_type": safe_content_type,
                "checksum_sha256": client_checksum,
                "size_hint": size_hint,
                "content_sha256": content_sha256,
                "content_size": content_size,
            }, sort_keys=True, separators=(",", ":")).encode()).hexdigest()

        record_id: uuid.UUID | None = None
        if key is not None:
            try:
                record_id, replay = await self._claim_idempotency(
                    user_id, key, request_hash,
                )
            except BaseException:
                spool.close()
                raise
            if replay is not None:
                spool.close()
                return replay

        object_key = f"obj/{user_id.hex}/{uuid.uuid4().hex}"
        expected_bytes = size_hint if size_hint is not None else None
        reservation_id: uuid.UUID | None = None
        provider_may_have_object = False
        provider: StorageProvider | None = None

        try:
            provider = self.provider
            if expected_bytes is None:
                limit = self.max_upload_bytes
                # Unknown-size streams reserve against available capacity
                # rather than blindly reserving the whole upload limit.
                if limit > 0:
                    async with self._factory() as session:
                        repo = StorageRepository(session)
                        reservation = await repo.create_reservation_for_limit(
                            user_id, limit,
                        )
                        reservation_id = reservation.id
                        await session.commit()
            elif expected_bytes > 0:
                async with self._factory() as session:
                    repo = StorageRepository(session)
                    reservation = await repo.create_reservation(
                        user_id, expected_bytes=expected_bytes,
                    )
                    reservation_id = reservation.id
                    await session.commit()

            # Compute the server-side limit lazily above even when size hint is
            # zero; the counting stream below is authoritative in all cases.
            limit = self.max_upload_bytes
            source = _spool_chunks(spool) if spool is not None else _as_async_chunks(stream)
            counter = _CountingStream(source, limit)
            try:
                provider_may_have_object = True
                result = await provider.upload(
                    object_key=object_key,
                    stream=counter,
                    size_hint=size_hint,
                    checksum_sha256=client_checksum,
                    content_type=safe_content_type,
                )
                if result is None or not getattr(result, "exists", False):
                    raise ValidationAppError(
                        "Provider did not confirm object existence after upload."
                    )
                meta = await provider.metadata(object_key)
            except ProviderError as exc:
                raise self._map_app_error(exc) from exc

            actual_size = counter.total
            digest = counter.hexdigest
            if meta.size_bytes != actual_size:
                raise ValidationAppError(
                    "Uploaded content size could not be verified."
                )
            if meta.checksum_sha256 and meta.checksum_sha256 != digest:
                raise ValidationAppError(
                    "Uploaded content checksum could not be verified."
                )
            if client_checksum and client_checksum != digest:
                raise ValidationAppError(
                    "Checksum mismatch: provided checksum does not match uploaded content.",
                    details=[{"field": "checksum_sha256", "type": "mismatch"}],
                )
            stored_mime = safe_content_type or meta.content_type

            # Finalize metadata and quota atomically. Any failure compensates the
            # already-written provider object below.
            try:
                async with self._factory() as session:
                    repo = StorageRepository(session)
                    if reservation_id is not None:
                        obj, _ = await repo.commit_reservation(
                            reservation_id,
                            user_id,
                            actual_bytes=actual_size,
                            object_key=object_key,
                            original_name=safe_filename,
                            mime_type=stored_mime,
                            checksum_sha256=digest,
                        )
                    else:
                        obj = await repo.commit_without_reservation(
                            user_id,
                            actual_bytes=actual_size,
                            object_key=object_key,
                            original_name=safe_filename,
                            mime_type=stored_mime,
                            checksum_sha256=digest,
                        )
                    await session.commit()
                    reservation_id = None
            except AppError:
                raise
            except Exception as exc:  # noqa: BLE001 - DB boundary
                logger.error("storage_finalize_failed type=%s", type(exc).__name__)
                raise DependencyUnavailableError(
                    "Storage metadata could not be finalized."
                ) from exc

            body = _wire_object(obj)
            await self._complete_idempotency(record_id, body)
            return body
        except BaseException as exc:
            if provider_may_have_object or reservation_id is not None:
                await self._compensate_upload(
                    provider, object_key, provider_may_have_object,
                    user_id, reservation_id,
                )
            await self._release_idempotency(record_id)
            if isinstance(exc, (asyncio.CancelledError, KeyboardInterrupt, SystemExit)):
                raise
            if isinstance(exc, AppError):
                raise
            if isinstance(exc, ProviderError):
                raise self._map_app_error(exc) from exc
            logger.error("storage_upload_failed type=%s", type(exc).__name__)
            raise DependencyUnavailableError("Storage upload could not be completed.") from exc
        finally:
            if spool is not None:
                try:
                    spool.close()
                except Exception:  # noqa: BLE001
                    pass

    async def _compensate_upload(self, provider: StorageProvider | None, object_key: str,
                                 provider_may_have_object: bool,
                                 user_id: uuid.UUID,
                                 reservation_id: uuid.UUID | None) -> None:
        if provider_may_have_object and provider is not None:
            try:
                await provider.delete(object_key)
            except Exception as exc:  # noqa: BLE001 - best effort cleanup
                logger.warning("storage_upload_compensation_delete_failed code=%s",
                               getattr(exc, "code", type(exc).__name__))
        if reservation_id is not None:
            try:
                async with self._factory() as session:
                    await StorageRepository(session).release_reservation(
                        user_id, reservation_id, target_status="released",
                    )
                    await session.commit()
            except Exception as exc:  # noqa: BLE001 - stale cleanup catches this
                logger.warning("storage_upload_compensation_release_failed type=%s",
                               type(exc).__name__)

    # -- lifecycle: download ----------------------------------------------
    async def download_object(self, user_id: uuid.UUID, object_id: uuid.UUID) -> dict:
        """Return verified metadata and a short-lived signed download URL."""
        return await self.get_object(user_id, object_id)

    async def open_download(self, user_id: uuid.UUID, object_id: uuid.UUID):
        """Return a streaming download for an active, ownership-checked object."""
        obj = await self._get_record(user_id, object_id=object_id)
        if obj.status != "active":
            raise NotFoundAppError("Storage object not found.")
        provider = self.provider
        try:
            meta = await provider.metadata(obj.object_key)
        except ProviderError as exc:
            raise self._map_app_error(exc) from exc
        if meta.size_bytes != obj.size_bytes:
            raise DependencyUnavailableError(
                "Storage object integrity could not be verified."
            )
        if meta.checksum_sha256 and obj.checksum_sha256 and meta.checksum_sha256 != obj.checksum_sha256:
            raise DependencyUnavailableError(
                "Storage object integrity could not be verified."
            )
        try:
            result = await provider.download(obj.object_key)
        except ProviderError as exc:
            raise self._map_app_error(exc) from exc
        if result.size_bytes is not None and result.size_bytes != obj.size_bytes:
            raise DependencyUnavailableError(
                "Storage object integrity could not be verified."
            )
        return {
            "id": str(obj.id),
            "original_name": obj.original_name,
            "mime_type": meta.content_type or obj.mime_type,
            "size_bytes": obj.size_bytes,
            "checksum_sha256": obj.checksum_sha256,
            "stream": result.stream,
        }

    # -- lifecycle: delete -------------------------------------------------
    async def delete_object(self, user_id: uuid.UUID, object_id: uuid.UUID) -> dict:
        """Delete provider bytes then finalize logical deletion.

        Provider failure leaves a durable ``pending_deletion`` state and never
        decrements usage; a retry/recovery completes the deletion safely.
        """
        async with self._factory() as session:
            repo = StorageRepository(session)
            obj = await repo.get_object_by_id(user_id, object_id)
            if obj is None or obj.status == "failed":
                raise NotFoundAppError("Storage object not found.")
            if obj.status == "deleted":
                return {"deleted": True, "id": str(obj.id), "status": "deleted"}
            object_key = obj.object_key

        if obj.status == "active":
            async with self._factory() as session:
                repo = StorageRepository(session)
                marked = await repo.mark_pending_deletion(user_id, object_id)
                if marked is None:
                    raise NotFoundAppError("Storage object not found.")
                if marked.status == "deleted":
                    return {"deleted": True, "id": str(marked.id), "status": "deleted"}
                await session.commit()

        provider = self.provider
        try:
            await provider.delete(object_key)
        except ProviderError as exc:
            logger.warning("storage_delete_deferred code=%s", exc.code)
            return {
                "deleted": False,
                "id": str(object_id),
                "status": "pending_deletion",
                "retryable": True,
            }
        except Exception as exc:  # noqa: BLE001 - provider boundary
            logger.warning("storage_delete_deferred_unknown type=%s", type(exc).__name__)
            return {
                "deleted": False,
                "id": str(object_id),
                "status": "pending_deletion",
                "retryable": True,
            }

        try:
            async with self._factory() as session:
                repo = StorageRepository(session)
                finalized = await repo.finalize_delete(user_id, object_id)
                if finalized is None:
                    raise NotFoundAppError("Storage object not found.")
                await session.commit()
                return {"deleted": True, "id": str(finalized.id), "status": "deleted"}
        except AppError:
            raise
        except Exception as exc:  # noqa: BLE001
            logger.error("storage_delete_finalize_failed type=%s", type(exc).__name__)
            raise DependencyUnavailableError(
                "Storage deletion could not be finalized."
            ) from exc

    # -- backward-compatible metadata creation ----------------------------
    async def create_object(self, user_id: uuid.UUID, object_key: str | None = None,
                            original_name: str | None = None,
                            mime_type: str | None = None,
                            size_bytes: int | None = None,
                            checksum_sha256: str | None = None,
                            status: str = "active"):
        if object_key is None:
            object_key = f"obj/{user_id.hex}/{uuid.uuid4().hex}"
        async with self._factory() as session:
            repo = StorageRepository(session)
            if status in USED_STATUSES:
                quota = await repo.lock_quota(user_id)
                new_used = int(quota.used_bytes or 0) + int(size_bytes or 0)
                repo._check_quota(
                    quota, used=new_used,
                    reserved=int(quota.reserved_bytes or 0),
                )
                quota.used_bytes = new_used
                quota.updated_at = _now()
            obj = await repo.create_object(
                user_id=user_id,
                object_key=object_key,
                original_name=original_name,
                mime_type=mime_type,
                size_bytes=size_bytes or 0,
                checksum_sha256=checksum_sha256,
                status=status,
            )
            await session.commit()
        return {
            "id": str(obj.id),
            "user_id": str(obj.user_id),
            "object_key": obj.object_key,
        }
