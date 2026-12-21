"""Real MinIO object-store integration tests (Phase 4).

These tests exercise the actual Hamsafar ``StorageService`` with a real
``MinIOProvider`` against a live S3-compatible object store (MinIO in CI).
No provider mocks are used; object bytes are streamed to and from the real
store and compared byte-for-byte.

Env-var gating
--------------
The tests require ``HAMSAFAR_MINIO_ENDPOINT``, ``HAMSAFAR_MINIO_USER``,
``HAMSAFAR_MINIO_PASSWORD`` and ``HAMSAFAR_TEST_BUCKET``. When those are not
configured (local development) each test explicitly ``pytest.skip()`` with a
documented reason — they never silently pass.

When the env vars are present but the object-store service is unreachable
(for example the CI MinIO service failed to start), the tests connect to the
provider and fail with a real connection error instead of skipping. That is
the required behaviour: the CI integration must fail, not silently succeed.
"""
from __future__ import annotations

import asyncio
import hashlib
import os
import uuid

import pytest
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

import app.db.models  # noqa: F401 - populate Base.metadata
from app.db.base import Base
from app.db.session import DatabaseRuntime
from app.domains.storage.service import StorageService
from app.providers.storage.minio_adapter import MinIOProvider

_REQUIRED_ENV_VARS = (
    "HAMSAFAR_MINIO_ENDPOINT",
    "HAMSAFAR_MINIO_USER",
    "HAMSAFAR_MINIO_PASSWORD",
    "HAMSAFAR_TEST_BUCKET",
)
_HAS_MINIO = all(os.getenv(v) for v in _REQUIRED_ENV_VARS)


def _env(name: str) -> str:
    value = os.getenv(name)
    if not value:
        raise RuntimeError(f"MinIO env var {name!r} must be set for this integration test")
    return value


def _make_runtime(tmp_path):
    engine = create_async_engine(
        f"sqlite+aiosqlite:///{tmp_path.as_posix()}/minio_int.db",
        future=True,
    )
    session_factory = async_sessionmaker(engine, expire_on_commit=False)

    async def _create() -> None:
        async with engine.begin() as connection:
            await connection.run_sync(Base.metadata.create_all)

    asyncio.run(_create())
    return DatabaseRuntime(engine=engine, session_factory=session_factory)


def _sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _skip_if_unconfigured():
    if not _HAS_MINIO:
        pytest.skip(
            "MinIO not configured; set HAMSAFAR_MINIO_ENDPOINT, "
            "HAMSAFAR_MINIO_USER, HAMSAFAR_MINIO_PASSWORD and HAMSAFAR_TEST_BUCKET "
            "to run real object-store integration tests.",
        )


def _upload(service, user_id, content: bytes, filename="blob.bin",
            content_type="application/octet-stream", idempotency_key=None,
            size_hint=None, checksum=None):
    async def run():
        return await service.upload_file(
            user_id=user_id,
            stream=iter([content]),
            filename=filename,
            content_type=content_type,
            idempotency_key=idempotency_key,
            size_hint=size_hint,
            checksum_sha256=checksum,
        )
    return asyncio.run(run())


def _get_object(service, user_id, object_id):
    async def run():
        return await service.get_object(user_id, object_id)
    return asyncio.run(run())


def _download(service, user_id, object_id) -> bytes:
    async def run():
        result = await service.open_download(user_id, object_id)
        chunks: list[bytes] = []
        async for chunk in result["stream"]:
            chunks.append(chunk)
        return b"".join(chunks)
    return asyncio.run(run())


def _delete(service, user_id, object_id):
    async def run():
        return await service.delete_object(user_id, object_id)
    return asyncio.run(run())


def _list_objects(service, user_id):
    async def run():
        return await service.list_objects(user_id)
    return asyncio.run(run())


def _get_usage(service, user_id):
    async def run():
        return await service.get_usage(user_id)
    return asyncio.run(run())


@pytest.fixture(scope="module")
def minio_provider():
    """Create a real MinIOProvider for the module and ensure the bucket exists."""
    if not _HAS_MINIO:
        pytest.skip(
            "MinIO not configured; set HAMSAFAR_MINIO_ENDPOINT, "
            "HAMSAFAR_MINIO_USER, HAMSAFAR_MINIO_PASSWORD and HAMSAFAR_TEST_BUCKET "
            "to run real object-store integration tests.",
        )
    endpoint = _env("HAMSAFAR_MINIO_ENDPOINT")
    user = _env("HAMSAFAR_MINIO_USER")
    pwd = _env("HAMSAFAR_MINIO_PASSWORD")
    bucket = _env("HAMSAFAR_TEST_BUCKET")

    provider = MinIOProvider(
        endpoint=endpoint,
        region="us-east-1",
        bucket=bucket,
        access_key=user,
        secret_key=pwd,
        secure=False,
    )
    try:
        provider._client.make_bucket(bucket)
    except Exception:
        # Bucket may already exist; proceed regardless.
        pass
    return provider


@pytest.fixture
def storage_service(minio_provider, tmp_path):
    """Per-test StorageService wired to the real MinIOProvider and SQLite metadata."""
    runtime = _make_runtime(tmp_path)
    service = StorageService(runtime.session_factory, provider=minio_provider)
    yield service
    asyncio.run(runtime.dispose())


def _require_storage_service(storage_service):
    assert storage_service is not None


class TestMinioBinaryRoundTrip:
    """Binary upload/download equality through the real storage service."""

    def test_upload_and_download_byte_equality(self, storage_service):
        _require_storage_service(storage_service)
        user_id = uuid.uuid4()
        blob = b"\x00\x01\x02\xff\xfe\xfd" * 4096  # ~49KB binary blob
        obj = _upload(storage_service, user_id, blob, filename="binary.bin",
                      content_type="application/octet-stream")
        assert obj["size_bytes"] == len(blob)
        assert obj["checksum_sha256"] == _sha256(blob)

        meta = _get_object(storage_service, user_id, uuid.UUID(obj["id"]))
        assert meta["size_bytes"] == len(blob)
        assert meta["mime_type"] == "application/octet-stream"
        assert meta["original_name"] == "binary.bin"

        downloaded = _download(storage_service, user_id, uuid.UUID(obj["id"]))
        assert downloaded == blob

        usage = _get_usage(storage_service, user_id)
        assert usage["used_bytes"] == len(blob)
        assert usage["object_count"] == 1

    def test_empty_payload_upload_and_download(self, storage_service):
        _require_storage_service(storage_service)
        user_id = uuid.uuid4()
        blob = b""
        obj = _upload(storage_service, user_id, blob, filename="empty.bin",
                      content_type="application/octet-stream")
        assert obj["size_bytes"] == 0
        assert obj["checksum_sha256"] == _sha256(b"")

        downloaded = _download(storage_service, user_id, uuid.UUID(obj["id"]))
        assert downloaded == b""

    def test_larger_payload_upload_and_download(self, storage_service):
        _require_storage_service(storage_service)
        user_id = uuid.uuid4()
        blob = os.urandom(2 * 1024 * 1024)  # 2 MB random binary
        obj = _upload(storage_service, user_id, blob, filename="large.bin",
                      content_type="application/octet-stream")
        assert obj["size_bytes"] == len(blob)
        assert obj["checksum_sha256"] == _sha256(blob)

        downloaded = _download(storage_service, user_id, uuid.UUID(obj["id"]))
        assert downloaded == blob

    def test_content_type_and_metadata_preserved(self, storage_service):
        _require_storage_service(storage_service)
        user_id = uuid.uuid4()
        blob = b"structured payload"
        obj = _upload(storage_service, user_id, blob, filename="report.pdf",
                      content_type="application/pdf")
        assert obj["size_bytes"] == len(blob)

        meta = _get_object(storage_service, user_id, uuid.UUID(obj["id"]))
        assert meta["mime_type"] == "application/pdf"
        assert meta["original_name"] == "report.pdf"


class TestMinioOwnershipIsolation:
    """Cross-user access denial and object listing isolation."""

    def test_object_accessible_only_to_owner(self, storage_service):
        _require_storage_service(storage_service)
        user_a = uuid.uuid4()
        user_b = uuid.uuid4()
        blob = b"secret data"
        obj = _upload(storage_service, user_a, blob, filename="secret.bin")

        # Owner gets metadata.
        meta_a = _get_object(storage_service, user_a, uuid.UUID(obj["id"]))
        assert meta_a["size_bytes"] == len(blob)

        # Other user gets NotFound.
        with pytest.raises(Exception) as exc_info:
            _get_object(storage_service, user_b, uuid.UUID(obj["id"]))
        assert "not found" in str(exc_info.value).lower()

        # Owner's listing contains the object; other user's listing does not.
        items_a = _list_objects(storage_service, user_a)
        items_b = _list_objects(storage_service, user_b)
        assert any(i["id"] == obj["id"] for i in items_a["items"])
        assert not any(i["id"] == obj["id"] for i in items_b["items"])

    def test_listing_isolation_between_users(self, storage_service):
        _require_storage_service(storage_service)
        user_a = uuid.uuid4()
        user_b = uuid.uuid4()
        _upload(storage_service, user_a, b"data-a", filename="a.bin")
        _upload(storage_service, user_b, b"data-b", filename="b.bin")

        items_a = _list_objects(storage_service, user_a)
        items_b = _list_objects(storage_service, user_b)
        assert len(items_a["items"]) == 1
        assert len(items_b["items"]) == 1
        assert items_a["items"][0]["id"] != items_b["items"][0]["id"]


class TestMinioDeleteAndAccounting:
    """Deletion, repeated deletion, accounting, failed-upload accounting."""

    def test_delete_then_repeated_delete(self, storage_service):
        _require_storage_service(storage_service)
        user_id = uuid.uuid4()
        blob = b"delete me"
        obj = _upload(storage_service, user_id, blob, filename="del.bin")
        obj_id = uuid.UUID(obj["id"])

        first = _delete(storage_service, user_id, obj_id)
        assert first["status"] == "deleted"
        assert first["deleted"] is True

        second = _delete(storage_service, user_id, obj_id)
        assert second["status"] == "deleted"

        # Get after deletion -> not found.
        with pytest.raises(Exception) as exc_info:
            _get_object(storage_service, user_id, obj_id)
        assert "not found" in str(exc_info.value).lower()

        usage = _get_usage(storage_service, user_id)
        assert usage["used_bytes"] == 0
        assert usage["object_count"] == 0

    def test_storage_accounting_after_upload_and_delete(self, storage_service):
        _require_storage_service(storage_service)
        user_id = uuid.uuid4()
        usage_before = _get_usage(storage_service, user_id)
        assert usage_before["used_bytes"] == 0

        blob = b"accounting test data"
        _upload(storage_service, user_id, blob, filename="acct.bin")
        usage_after_upload = _get_usage(storage_service, user_id)
        assert usage_after_upload["used_bytes"] == len(blob)
        assert usage_after_upload["object_count"] == 1

        obj2 = _upload(storage_service, user_id, b"second", filename="s.bin")
        _delete(storage_service, user_id, uuid.UUID(obj2["id"]))
        usage_after_delete = _get_usage(storage_service, user_id)
        assert usage_after_delete["used_bytes"] == len(blob)
        assert usage_after_delete["object_count"] == 1

    def test_idempotent_upload_returns_same_object(self, storage_service):
        _require_storage_service(storage_service)
        user_id = uuid.uuid4()
        idem_key = str(uuid.uuid4())

        first = _upload(storage_service, user_id, b"idempotent payload",
                        filename="idem.bin", content_type="text/plain")
        second = _upload(storage_service, user_id, b"idempotent payload",
                         filename="idem.bin", content_type="text/plain",
                         idempotency_key=idem_key)
        # Idempotent replay: the same key returns the same object reference.
        assert second["id"] == first["id"]

    def test_failed_upload_does_not_charge_usage(self, storage_service):
        _require_storage_service(storage_service)
        user_id = uuid.uuid4()
        usage_before = _get_usage(storage_service, user_id)
        assert usage_before["used_bytes"] == 0

        # size_hint larger than actual content -> provider size check fails.
        with pytest.raises(Exception):
            _upload(storage_service, user_id, b"bad size",
                    filename="bad.bin",
                    size_hint=999)

        usage_after_fail = _get_usage(storage_service, user_id)
        assert usage_after_fail["used_bytes"] == 0
        assert usage_after_fail["object_count"] == 0
