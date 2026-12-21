"""Unit tests for Phase 4 StorageRecoveryService (real SQLite DB via async engine).

Exercises:
- reconcile_user_accounting (usage reconciliation from DB objects)
- cleanup_expired_reservations (releases stale 'reserved' reservations)
- audit_orphan_objects (detects inactive objects and corrects accounting)
"""
from __future__ import annotations

import asyncio
import uuid

from datetime import datetime, timedelta, timezone

import pytest
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

import app.db.models  # noqa: F401 - populate Base.metadata
from app.db.base import Base
from app.db.session import DatabaseRuntime
from app.db.models.storage import StorageQuota, StorageObject, StorageReservation
from app.domains.storage.repository import StorageRepository
from app.domains.storage.recovery import StorageRecoveryService


def _make_runtime(tmp_path):
    engine = create_async_engine(
        f"sqlite+aiosqlite:///{tmp_path.as_posix()}/recovery.db",
        future=True,
    )
    session_factory = async_sessionmaker(engine, expire_on_commit=False)

    async def _create():
        async with engine.begin() as connection:
            await connection.run_sync(Base.metadata.create_all)

    asyncio.run(_create())
    return DatabaseRuntime(engine=engine, session_factory=session_factory)


def _make_quota(user_id, quota_bytes=100, used_bytes=0, reserved_bytes=0):
    return StorageQuota(
        user_id=user_id,
        quota_bytes=quota_bytes,
        used_bytes=used_bytes,
        reserved_bytes=reserved_bytes,
    )


def _make_object(user_id, object_key, size_bytes, status="active"):
    return StorageObject(
        user_id=user_id,
        object_key=object_key,
        size_bytes=size_bytes,
        status=status,
    )


def _make_reservation(user_id, status, expected_bytes, expires_at=None, created_at=None):
    if expires_at is None:
        expires_at = datetime.now(timezone.utc) + timedelta(hours=24)
    if created_at is None:
        created_at = datetime.now(timezone.utc)
    return StorageReservation(
        user_id=user_id,
        expected_bytes=expected_bytes,
        status=status,
        expires_at=expires_at,
        created_at=created_at,
    )


def test_reconcile_user_accounting_reports_mismatch_and_cleans_stale(tmp_path):
    runtime = _make_runtime(tmp_path)

    async def scenario():
        async with runtime.session_factory() as session:
            user_id = uuid.uuid4()
            # Quota with stale used_bytes (mismatch with objects).
            session.add(_make_quota(user_id, quota_bytes=100, used_bytes=5))
            # One active object of size 10.
            session.add(_make_object(user_id, "obj/1", 10))
            # A stale reservation (status reserved, expires in the past).
            expires_past = datetime.now(timezone.utc) - timedelta(hours=1)
            session.add(_make_reservation(user_id, "reserved", 5, expires_at=expires_past))
            await session.commit()

            repo = StorageRepository(session)
            service = StorageRecoveryService(repo)

            # Cleanup: releases the stale reservation.
            released = await service.cleanup_expired_reservations(user_id)
            assert released == 1

            # Reconcile.
            result = await service.reconcile_user_accounting(user_id)
            assert result["used_bytes"] == 10
            mismatch = [a for a in result["anomalies"] if a["type"] == "usage_mismatch"]
            assert mismatch, result
            # Second cleanup: no more stale reservations.
            released2 = await service.cleanup_expired_reservations(user_id)
            assert released2 == 0

    asyncio.run(scenario())
    asyncio.run(runtime.dispose())


def test_audit_orphan_objects_detects_deleted(tmp_path):
    runtime = _make_runtime(tmp_path)

    async def scenario():
        async with runtime.session_factory() as session:
            user_id = uuid.uuid4()
            session.add(_make_quota(user_id, quota_bytes=100, used_bytes=7))
            session.add(_make_object(user_id, "obj/a", 7))
            session.add(_make_object(user_id, "obj/b", 3, status="deleted"))
            await session.commit()

            repo = StorageRepository(session)
            service = StorageRecoveryService(repo)
            result = await service.audit_orphan_objects(user_id)
            assert result["active_object_count"] == 1
            assert result["total_bytes"] == 7
            assert result["accounting_adjusted"] is False

    asyncio.run(scenario())
    asyncio.run(runtime.dispose())
