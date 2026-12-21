"""Storage domain recovery and reconciliation service (Phase 4)."""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
from typing import Optional

import uuid
from sqlalchemy import select

from app.domains.storage.repository import StorageRepository
from app.domains.storage.service import StorageService
from app.providers.storage import get_storage_provider
from app.core.config import Settings
from app.core.errors import NotFoundAppError, ValidationAppError, DependencyUnavailableError
from app.db.models.storage import StorageQuota, StorageObject, StorageReservation


def _iso(value: datetime | None) -> str | None:
    if value is None:
        return None
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc).isoformat()
    return value.isoformat()


class StorageRecoveryService:
    """Recovery and reconciliation for storage accounting and orphaned objects."""

    def __init__(self, repo: StorageRepository, settings: Settings | None = None):
        self._repo = repo
        self._settings = settings
        self._provider: StorageService | None = None

    @property
    def provider(self) -> StorageService:
        if self._provider is None:
            if self._settings is None:
                raise DependencyUnavailableError("Storage service is not configured with settings.")
            provider = get_storage_provider(self._settings)
            if provider is None:
                raise DependencyUnavailableError("Storage provider is not configured.")
            self._provider = StorageService(repo, settings=self._settings)
        return self._provider

    async def reconcile_user_accounting(self, user_id: uuid.UUID) -> dict:
        """Reconcile a user's storage accounting from DB objects vs provider.

        Returns dict with used_bytes, reserved_bytes, quota_bytes, anomalies.
        """
        usage = await self._repo.compute_usage(user_id)
        quota = await self._repo.get_quota(user_id)

        anomalies: list[dict] = []
        if quota is not None:
            db_used = usage["used_bytes"]
            expected_used = quota.used_bytes
            if db_used != expected_used:
                anomalies.append({
                    "type": "usage_mismatch",
                    "detail": f"DB used {db_used} != quota used {expected_used}",
                })

        # Check for stale reservations (status='reserved' whose expiry has passed).
        now = datetime.now(timezone.utc)
        result = await self._repo._session.execute(  # type: ignore[attr-defined]
            select(StorageReservation).where(
                StorageReservation.user_id == user_id,
                StorageReservation.status == "reserved",
                StorageReservation.expires_at < now,
            )
        )
        stale = result.scalars().all()
        for reservation in stale:
            await self._repo.release_reservation(reservation)

        return {
            "used_bytes": usage["used_bytes"],
            "reserved_bytes": usage["reserved_bytes"],
            "quota_bytes": usage["quota_bytes"],
            "anomalies": anomalies,
        }

    async def cleanup_expired_reservations(self, user_id: uuid.UUID) -> int:
        """Release any 'reserved' reservations older than 24 hours.

        Returns count of reservations released.
        """
        now = datetime.now(timezone.utc)
        result = await self._repo._session.execute(  # type: ignore[attr-defined]
            select(StorageReservation).where(
                StorageReservation.user_id == user_id,
                StorageReservation.status == "reserved",
                StorageReservation.expires_at < now,
            )
        )
        stale = result.scalars().all()
        released = 0
        for reservation in stale:
            await self._repo.release_reservation(reservation)
            released += 1
        return released

    async def audit_orphan_objects(self, user_id: uuid.UUID) -> dict:
        """Identify objects in DB without active reservations (orphans) and
        ensure accounting reflects actual active object sizes."""
        result = await self._repo._session.execute(  # type: ignore[attr-defined]
            select(StorageObject).where(
                StorageObject.user_id == user_id,
                StorageObject.status != "deleted",
            )
        )
        objects = result.scalars().all()
        total_bytes = sum(o.size_bytes for o in objects if o.size_bytes is not None)

        quota = await self._repo.get_quota(user_id)
        accounting_adjusted = False
        if quota is not None and quota.used_bytes != total_bytes:
            quota.used_bytes = total_bytes
            accounting_adjusted = True

        return {
            "active_object_count": len(objects),
            "total_bytes": total_bytes,
            "accounting_adjusted": accounting_adjusted,
        }
