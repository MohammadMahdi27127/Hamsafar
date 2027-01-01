"""Real PostgreSQL 18 + real S3-compatible StorageService integration tests.

These tests require HAMSAFAR_TEST_POSTGRES_URL and a running S3-compatible
service configured through HAMSAFAR_MINIO_ENDPOINT (host:port),
HAMSAFAR_MINIO_USER, HAMSAFAR_MINIO_PASSWORD and HAMSAFAR_TEST_BUCKET.
CI sets HAMSAFAR_REQUIRE_POSTGRES=1 and HAMSAFAR_REQUIRE_STORAGE=1 so missing
configuration fails instead of skipping.
"""
from __future__ import annotations

import asyncio
import hashlib
import os
import uuid
from datetime import datetime, timedelta, timezone

import pytest
from alembic import command
from alembic.config import Config
from alembic.script import ScriptDirectory
from minio import Minio
from minio.error import S3Error
from sqlalchemy import create_engine, func, select, text
from sqlalchemy.engine import make_url
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

from app.core.errors import ConflictAppError, DependencyUnavailableError, NotFoundAppError
from app.db.models.agent import User
from app.db.models.storage import StorageObject, StorageQuota, StorageReservation
from app.domains.storage.recovery import StorageRecoveryService
from app.domains.storage.service import StorageService
from app.providers.storage.base import ProviderUnavailableError
from app.providers.storage.minio_adapter import MinIOProvider


def _missing_env() -> list[str]:
    names = (
        "HAMSAFAR_MINIO_ENDPOINT",
        "HAMSAFAR_MINIO_USER",
        "HAMSAFAR_MINIO_PASSWORD",
        "HAMSAFAR_TEST_BUCKET",
    )
    return [name for name in names if not os.environ.get(name)]


def _env(name: str) -> str:
    value = os.environ.get(name)
    if not value:
        raise RuntimeError(f"{name} must be set for real storage integration tests")
    return value


def _postgres_url() -> str:
    raw = os.environ.get("HAMSAFAR_TEST_POSTGRES_URL")
    if not raw:
        if os.environ.get("HAMSAFAR_REQUIRE_POSTGRES"):
            pytest.fail("HAMSAFAR_TEST_POSTGRES_URL is required in this CI job")
        pytest.skip("set HAMSAFAR_TEST_POSTGRES_URL to a throwaway PostgreSQL 18 server")
    return raw


def _ensure_storage_config() -> None:
    missing = _missing_env()
    if missing:
        message = "storage integration configuration missing: " + ", ".join(missing)
        if os.environ.get("HAMSAFAR_REQUIRE_STORAGE"):
            pytest.fail(message)
        pytest.skip(message)
    endpoint = _env("HAMSAFAR_MINIO_ENDPOINT")
    if "://" in endpoint or "/" in endpoint:
        pytest.fail("HAMSAFAR_MINIO_ENDPOINT must be host:port without a URL scheme")


@pytest.fixture(scope="module")
def storage_config():
    _ensure_storage_config()
    bucket = _env("HAMSAFAR_TEST_BUCKET")
    client = Minio(
        endpoint=_env("HAMSAFAR_MINIO_ENDPOINT"),
        access_key=_env("HAMSAFAR_MINIO_USER"),
        secret_key=_env("HAMSAFAR_MINIO_PASSWORD"),
        secure=False,
        region="us-east-1",
    )
    try:
        client.make_bucket(bucket)
    except S3Error as exc:
        if exc.code not in {"BucketAlreadyOwnedByYou", "BucketAlreadyExists"}:
            raise
    return {
        "endpoint": _env("HAMSAFAR_MINIO_ENDPOINT"),
        "access_key": _env("HAMSAFAR_MINIO_USER"),
        "secret_key": _env("HAMSAFAR_MINIO_PASSWORD"),
        "bucket": bucket,
    }


@pytest.fixture(scope="module")
def pg_urls():
    raw = _postgres_url()
    base = make_url(raw)
    sync_base = base.set(drivername="postgresql+psycopg2")
    db_name = "hamsafar_store_" + os.urandom(5).hex()
    admin = create_engine(sync_base, isolation_level="AUTOCOMMIT")
    with admin.connect() as conn:
        conn.execute(text(f'CREATE DATABASE "{db_name}"'))
    sync_url = sync_base.set(database=db_name)
    async_url = sync_base.set(drivername="postgresql+asyncpg", database=db_name)
    with admin.connect() as conn:
        version = conn.execute(text("SHOW server_version")).scalar_one()
    assert str(version).split(".")[0] == "18", version
    previous_alembic_url = os.environ.get("ALEMBIC_DATABASE_URL")
    os.environ["ALEMBIC_DATABASE_URL"] = async_url.render_as_string(hide_password=False)
    cfg = Config("alembic.ini")
    cfg.set_main_option("script_location", "migrations")
    try:
        command.upgrade(cfg, "head")
        yield sync_url, async_url
    finally:
        if previous_alembic_url is None:
            os.environ.pop("ALEMBIC_DATABASE_URL", None)
        else:
            os.environ["ALEMBIC_DATABASE_URL"] = previous_alembic_url
        with admin.connect() as conn:
            conn.execute(text(f'DROP DATABASE IF EXISTS "{db_name}" WITH (FORCE)'))
        admin.dispose()


def _provider(cfg: dict, *, bucket: str | None = None) -> MinIOProvider:
    return MinIOProvider(
        endpoint=cfg["endpoint"],
        region="us-east-1",
        bucket=bucket or cfg["bucket"],
        access_key=cfg["access_key"],
        secret_key=cfg["secret_key"],
        secure=False,
    )


class _DeleteFailProvider:
    def __init__(self, inner):
        self._inner = inner

    def __getattr__(self, name):
        return getattr(self._inner, name)

    async def delete(self, object_key: str) -> bool:
        raise ProviderUnavailableError(retryable=True)


def _sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


async def _engine(async_url: str):
    engine = create_async_engine(async_url, pool_size=10, max_overflow=10)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    return engine, factory


async def _new_user(factory) -> uuid.UUID:
    user_id = uuid.uuid4()
    async with factory() as session:
        session.add(User(id=user_id, timezone="UTC", status="active"))
        await session.commit()
    return user_id


async def _upload(service: StorageService, user_id, content: bytes, *,
                  filename: str = "blob.bin",
                  content_type: str = "application/octet-stream",
                  idempotency_key: str | None = None,
                  size_hint: int | None = None,
                  checksum: str | None = None):
    return await service.upload_file(
        user_id=user_id,
        stream=content,
        filename=filename,
        content_type=content_type,
        idempotency_key=idempotency_key,
        size_hint=size_hint,
        checksum_sha256=checksum,
    )


async def _download(service: StorageService, user_id, object_id) -> bytes:
    result = await service.open_download(user_id, object_id)
    chunks = []
    async for chunk in result["stream"]:
        chunks.append(chunk)
    return b"".join(chunks)


async def _usage(service: StorageService, user_id):
    return await service.get_usage(user_id)


async def _db_objects(factory, user_id, status: str | None = None) -> int:
    async with factory() as session:
        stmt = select(func.count()).select_from(StorageObject).where(
            StorageObject.user_id == user_id
        )
        if status is not None:
            stmt = stmt.where(StorageObject.status == status)
        return int((await session.execute(stmt)).scalar_one())


async def _bytes_iter(data: bytes, chunk_size: int = 64 * 1024):
    for offset in range(0, len(data), chunk_size):
        yield data[offset:offset + chunk_size]
    if not data:
        return


def test_postgres18_schema_and_real_s3_round_trip(pg_urls, storage_config):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = await _engine(async_url)
        try:
            async with engine.connect() as conn:
                version = (await conn.execute(text("SHOW server_version"))).scalar_one()
                head = (await conn.execute(text(
                    "SELECT version_num FROM alembic_version"
                ))).scalar_one()
                tables = set((await conn.execute(text(
                    "SELECT tablename FROM pg_tables WHERE schemaname = 'public'"
                ))).scalars())
            assert str(version).split(".")[0] == "18"
            cfg = Config("alembic.ini")
            cfg.set_main_option("script_location", "migrations")
            expected_head = ScriptDirectory.from_config(cfg).get_current_head()
            assert expected_head is not None
            assert head == expected_head
            assert {"storage_quotas", "storage_objects", "storage_reservations"} <= tables

            provider = _provider(storage_config)
            service = StorageService(factory, provider=provider)
            user_id = await _new_user(factory)
            blob = b"\x00\x01\x02\xff\xfe\xfd" * 4096
            obj = await _upload(
                service, user_id, blob, filename="отчёт 数字.bin",
                content_type="application/octet-stream", idempotency_key=str(uuid.uuid4()),
            )
            assert obj["size_bytes"] == len(blob)
            assert obj["checksum_sha256"] == _sha256(blob)
            assert obj["original_name"] == "отчёт 数字.bin"
            assert obj["object_key"].startswith(f"obj/{user_id.hex}/")

            meta = await service.get_object(user_id, uuid.UUID(obj["id"]))
            assert meta["size_bytes"] == len(blob)
            assert meta["mime_type"] == "application/octet-stream"
            assert meta["original_name"] == "отчёт 数字.bin"
            assert await _download(service, user_id, uuid.UUID(obj["id"])) == blob
            assert await provider.exists(obj["object_key"])

            usage = await _usage(service, user_id)
            assert usage["used_bytes"] == len(blob)
            assert usage["reserved_bytes"] == 0
            assert usage["object_count"] == 1
            assert usage["quota_bytes"] is None
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_unicode_text_empty_large_payloads_and_metadata(pg_urls, storage_config):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = await _engine(async_url)
        try:
            provider = _provider(storage_config)
            service = StorageService(factory, provider=provider)
            user_id = await _new_user(factory)
            unicode_blob = "سلام دنیا — Привет мир".encode("utf-8")
            unicode_obj = await _upload(
                service, user_id, unicode_blob, filename="سلام.txt",
                content_type="text/plain; charset=utf-8",
            )
            assert await _download(
                service, user_id, uuid.UUID(unicode_obj["id"])
            ) == unicode_blob
            unicode_meta = await service.get_object(user_id, uuid.UUID(unicode_obj["id"]))
            assert unicode_meta["mime_type"] == "text/plain; charset=utf-8"
            assert unicode_meta["original_name"] == "سلام.txt"

            empty = await _upload(
                service, user_id, b"", filename="empty.bin",
                idempotency_key=str(uuid.uuid4()), size_hint=0,
            )
            assert empty["size_bytes"] == 0
            assert empty["checksum_sha256"] == _sha256(b"")
            assert await _download(service, user_id, uuid.UUID(empty["id"])) == b""

            large_blob = os.urandom(2 * 1024 * 1024)
            large = await _upload(
                service, user_id, large_blob, filename="large.bin",
                idempotency_key=str(uuid.uuid4()), checksum=_sha256(large_blob),
            )
            assert large["size_bytes"] == len(large_blob)
            assert await _download(service, user_id, uuid.UUID(large["id"])) == large_blob

            usage = await _usage(service, user_id)
            assert usage["used_bytes"] == len(unicode_blob) + len(large_blob)
            assert usage["object_count"] == 3
            assert usage["reserved_bytes"] == 0
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_ownership_isolation_and_listing(pg_urls, storage_config):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = await _engine(async_url)
        try:
            provider = _provider(storage_config)
            service = StorageService(factory, provider=provider)
            user_a = await _new_user(factory)
            user_b = await _new_user(factory)
            obj = await _upload(service, user_a, b"secret data", filename="secret.bin")
            other = await _upload(service, user_b, b"other data", filename="other.bin")

            meta = await service.get_object(user_a, uuid.UUID(obj["id"]))
            assert meta["size_bytes"] == len(b"secret data")
            with pytest.raises(NotFoundAppError):
                await service.get_object(user_b, uuid.UUID(obj["id"]))
            with pytest.raises(NotFoundAppError):
                await service.open_download(user_b, uuid.UUID(obj["id"]))
            with pytest.raises(NotFoundAppError):
                await service.delete_object(user_b, uuid.UUID(obj["id"]))

            items_a = await service.list_objects(user_a)
            items_b = await service.list_objects(user_b)
            assert {i["id"] for i in items_a["items"]} == {obj["id"]}
            assert {i["id"] for i in items_b["items"]} == {other["id"]}
            assert await provider.exists(obj["object_key"])
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_delete_idempotency_accounting_and_provider_cleanup(pg_urls, storage_config):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = await _engine(async_url)
        try:
            provider = _provider(storage_config)
            service = StorageService(factory, provider=provider)
            user_id = await _new_user(factory)
            before = await _usage(service, user_id)
            assert (before["used_bytes"], before["reserved_bytes"], before["object_count"]) == (0, 0, 0)
            assert before["quota_bytes"] is None

            blob = b"delete me"
            obj = await _upload(service, user_id, blob, filename="delete.bin")
            obj_id = uuid.UUID(obj["id"])
            first = await service.delete_object(user_id, obj_id)
            assert first == {"deleted": True, "id": str(obj_id), "status": "deleted"}
            assert await provider.exists(obj["object_key"]) is False
            second = await service.delete_object(user_id, obj_id)
            assert second["deleted"] is True and second["status"] == "deleted"
            with pytest.raises(NotFoundAppError):
                await service.get_object(user_id, obj_id)
            usage = await _usage(service, user_id)
            assert usage["used_bytes"] == 0
            assert usage["reserved_bytes"] == 0
            assert usage["object_count"] == 0
            assert await _db_objects(factory, user_id, "deleted") == 1
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_idempotency_replay_conflict_and_cross_user_isolation(pg_urls, storage_config):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = await _engine(async_url)
        try:
            provider = _provider(storage_config)
            service = StorageService(factory, provider=provider)
            user_a = await _new_user(factory)
            user_b = await _new_user(factory)
            key = str(uuid.uuid4())
            first = await _upload(
                service, user_a, b"idempotent payload", filename="idem.bin",
                content_type="text/plain", idempotency_key=key, size_hint=18,
            )
            replay = await _upload(
                service, user_a, b"idempotent payload", filename="idem.bin",
                content_type="text/plain", idempotency_key=key, size_hint=18,
            )
            assert replay["id"] == first["id"]
            assert (await _usage(service, user_a))["object_count"] == 1

            with pytest.raises(ConflictAppError) as mismatch:
                await _upload(
                    service, user_a, b"different payload!", filename="idem.bin",
                    content_type="text/plain", idempotency_key=key, size_hint=18,
                )
            assert mismatch.value.code == "IDEMPOTENCY_KEY_REUSED"

            with pytest.raises(ConflictAppError) as name_mismatch:
                await _upload(
                    service, user_a, b"idempotent payload", filename="renamed.bin",
                    content_type="text/plain", idempotency_key=key, size_hint=18,
                )
            assert name_mismatch.value.code == "IDEMPOTENCY_KEY_REUSED"

            cross_user = await _upload(
                service, user_b, b"idempotent payload", filename="idem.bin",
                content_type="text/plain", idempotency_key=key, size_hint=18,
            )
            assert cross_user["id"] != first["id"]
            assert (await _usage(service, user_b))["used_bytes"] == 18
            assert (await _usage(service, user_a))["used_bytes"] == 18
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_concurrent_same_key_and_quota_enforcement(pg_urls, storage_config):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = await _engine(async_url)
        try:
            provider = _provider(storage_config)
            service = StorageService(factory, provider=provider)
            user_id = await _new_user(factory)
            key = str(uuid.uuid4())
            data = b"x" * 1024

            async def same_key():
                return await _upload(
                    service, user_id, data, filename="same.bin",
                    idempotency_key=key, size_hint=len(data),
                )

            results = await asyncio.gather(same_key(), same_key(), return_exceptions=True)
            successes = [r for r in results if isinstance(r, dict)]
            assert successes
            assert len({r["id"] for r in successes}) == 1
            for result in results:
                if isinstance(result, Exception):
                    assert isinstance(result, ConflictAppError)
                    assert result.code == "IDEMPOTENCY_IN_PROGRESS"
            assert await _db_objects(factory, user_id, "active") == 1
            usage = await _usage(service, user_id)
            assert usage["used_bytes"] == len(data)
            assert usage["reserved_bytes"] == 0
            assert usage["object_count"] == 1

            replay = await same_key()
            assert replay["id"] == successes[0]["id"]

            quota_user = await _new_user(factory)
            async with factory() as session:
                session.add(StorageQuota(
                    user_id=quota_user, quota_bytes=150,
                    used_bytes=0, reserved_bytes=0,
                ))
                await session.commit()

            async def quota_upload(blob: bytes, name: str):
                return await _upload(
                    service, quota_user, blob, filename=name,
                    idempotency_key=str(uuid.uuid4()), size_hint=100,
                )

            quota_results = await asyncio.gather(
                quota_upload(b"a" * 100, "a.bin"),
                quota_upload(b"b" * 100, "b.bin"),
                return_exceptions=True,
            )
            quota_successes = [r for r in quota_results if isinstance(r, dict)]
            assert len(quota_successes) == 1
            for result in quota_results:
                if isinstance(result, Exception):
                    assert result.code == "VALIDATION_ERROR"
            quota_usage = await _usage(service, quota_user)
            assert quota_usage["used_bytes"] == 100
            assert quota_usage["reserved_bytes"] == 0
            assert quota_usage["object_count"] == 1
            assert quota_usage["quota_bytes"] == 150
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_failed_uploads_do_not_charge_usage(pg_urls, storage_config):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = await _engine(async_url)
        try:
            provider = _provider(storage_config)
            service = StorageService(factory, provider=provider)
            user_id = await _new_user(factory)

            with pytest.raises(DependencyUnavailableError):
                await _upload(
                    service, user_id, b"bad size", filename="bad.bin",
                    size_hint=999, idempotency_key=str(uuid.uuid4()),
                )
            usage = await _usage(service, user_id)
            assert (usage["used_bytes"], usage["reserved_bytes"], usage["object_count"]) == (0, 0, 0)

            with pytest.raises(Exception) as checksum_error:
                await _upload(
                    service, user_id, b"checksum mismatch", filename="bad.bin",
                    checksum="0" * 64, idempotency_key=str(uuid.uuid4()),
                )
            assert getattr(checksum_error.value, "code", None) == "VALIDATION_ERROR"
            usage = await _usage(service, user_id)
            assert (usage["used_bytes"], usage["reserved_bytes"], usage["object_count"]) == (0, 0, 0)

            bad_provider = _provider(
                storage_config, bucket="missing-" + uuid.uuid4().hex,
            )
            bad_service = StorageService(factory, provider=bad_provider)
            with pytest.raises(DependencyUnavailableError):
                await _upload(
                    bad_service, user_id, b"provider failure", filename="fail.bin",
                    idempotency_key=str(uuid.uuid4()),
                )
            usage = await _usage(service, user_id)
            assert (usage["used_bytes"], usage["reserved_bytes"], usage["object_count"]) == (0, 0, 0)
            assert await _db_objects(factory, user_id, "active") == 0
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_delete_failure_pending_state_and_retry(pg_urls, storage_config):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = await _engine(async_url)
        try:
            real_provider = _provider(storage_config)
            service = StorageService(
                factory, provider=_DeleteFailProvider(real_provider),
            )
            user_id = await _new_user(factory)
            blob = b"pending deletion bytes"
            obj = await _upload(service, user_id, blob, filename="pending.bin")
            obj_id = uuid.UUID(obj["id"])

            pending = await service.delete_object(user_id, obj_id)
            assert pending["deleted"] is False
            assert pending["status"] == "pending_deletion"
            assert pending["retryable"] is True
            usage = await _usage(service, user_id)
            assert usage["used_bytes"] == len(blob)
            assert usage["object_count"] == 0
            assert await _db_objects(factory, user_id, "pending_deletion") == 1
            assert await real_provider.exists(obj["object_key"])

            retry_service = StorageService(factory, provider=real_provider)
            finalized = await retry_service.delete_object(user_id, obj_id)
            assert finalized == {"deleted": True, "id": str(obj_id), "status": "deleted"}
            assert await real_provider.exists(obj["object_key"]) is False
            usage = await _usage(service, user_id)
            assert (usage["used_bytes"], usage["reserved_bytes"], usage["object_count"]) == (0, 0, 0)
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_recovery_stale_reservation_missing_object_and_orphan(pg_urls, storage_config):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = await _engine(async_url)
        try:
            provider = _provider(storage_config)
            service = StorageService(factory, provider=provider)
            recovery = StorageRecoveryService(factory, provider=provider)

            stale_user = await _new_user(factory)
            past = datetime.now(timezone.utc) - timedelta(hours=1)
            async with factory() as session:
                session.add(StorageQuota(
                    user_id=stale_user, quota_bytes=None,
                    used_bytes=0, reserved_bytes=50,
                ))
                session.add(StorageReservation(
                    user_id=stale_user, expected_bytes=50,
                    status="reserved", expires_at=past,
                ))
                await session.commit()
            assert await recovery.cleanup_expired_reservations(stale_user) == 1
            stale_usage = await _usage(service, stale_user)
            assert stale_usage["reserved_bytes"] == 0

            missing_user = await _new_user(factory)
            blob = b"provider object will vanish"
            obj = await _upload(service, missing_user, blob, filename="missing.bin")
            assert await provider.delete(obj["object_key"])
            reconciled = await recovery.reconcile_user_accounting(missing_user)
            assert reconciled["provider_status"] == "ok"
            assert reconciled["provider_verified"] is True
            assert "missing_provider_object" in {
                anomaly["type"] for anomaly in reconciled["anomalies"]
            }
            assert reconciled["used_bytes"] == 0
            assert reconciled["object_count"] == 0
            assert await _db_objects(factory, missing_user, "failed") == 1

            orphan_user = await _new_user(factory)
            orphan_key = f"obj/{orphan_user.hex}/orphan-{uuid.uuid4().hex}"
            await provider.upload(
                orphan_key, _bytes_iter(b"orphan bytes"), content_type="text/plain",
            )
            audit = await recovery.audit_orphan_objects(
                orphan_user, grace_period_seconds=0,
                now=datetime.now(timezone.utc) + timedelta(seconds=10),
            )
            assert audit["provider_status"] == "ok"
            assert [o["object_key"] for o in audit["orphans"]] == [orphan_key]
            cleaned = await recovery.cleanup_orphan_objects(
                orphan_user, grace_period_seconds=0, confirm=True,
                now=datetime.now(timezone.utc) + timedelta(seconds=10),
            )
            assert cleaned["deletion_performed"] is True
            assert cleaned["deleted_keys"] == [orphan_key]
            assert await provider.exists(orphan_key) is False
        finally:
            await engine.dispose()

    asyncio.run(scenario())
