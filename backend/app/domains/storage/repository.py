"""Storage domain repository (Phase 4).

Repository methods build/execute SQL through the provided AsyncSession. All
queries are scoped by ``user_id``. Quota row locking and transactional
boundaries are coordinated by the domain service.
"""
from __future__ import annotations

import uuid
from datetime import datetime, timedelta, timezone

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import ValidationAppError
from app.db.models.storage import StorageObject, StorageQuota, StorageReservation

USED_STATUSES = ("active", "pending_deletion")
RESERVED_STATUS = "reserved"
_RESERVATION_TTL_SECONDS = 24 * 60 * 60


def _utcnow() -> datetime:
    return datetime.now(timezone.utc)


def _aware(value: datetime | None) -> datetime:
    if value is None:
        return _utcnow()
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc)


def _iso(value: datetime | None) -> str | None:
    return _aware(value).isoformat() if value is not None else None


class StorageRepository:
    """Repository for storage objects, quotas and reservations."""

    def __init__(self, session: AsyncSession):
        self._session = session

    @property
    def session(self) -> AsyncSession:
        return self._session

    # -- storage objects ----------------------------------------------------
    async def get_object(self, user_id: uuid.UUID, object_key: str,
                         *, for_update: bool = False) -> StorageObject | None:
        stmt = select(StorageObject).where(
            StorageObject.user_id == user_id,
            StorageObject.object_key == object_key,
        )
        if for_update:
            stmt = stmt.with_for_update()
        result = await self._session.execute(stmt)
        return result.scalar_one_or_none()

    async def get_object_by_id(self, user_id: uuid.UUID, object_id: uuid.UUID,
                               *, for_update: bool = False) -> StorageObject | None:
        stmt = select(StorageObject).where(
            StorageObject.user_id == user_id,
            StorageObject.id == object_id,
        )
        if for_update:
            stmt = stmt.with_for_update()
        result = await self._session.execute(stmt)
        return result.scalar_one_or_none()

    async def create_object(
        self,
        *,
        user_id: uuid.UUID,
        object_key: str,
        original_name: str | None = None,
        mime_type: str | None = None,
        size_bytes: int,
        checksum_sha256: str | None = None,
        status: str = "active",
    ) -> StorageObject:
        obj = StorageObject(
            user_id=user_id,
            object_key=object_key,
            original_name=original_name,
            mime_type=mime_type,
            size_bytes=size_bytes,
            checksum_sha256=checksum_sha256,
            status=status,
        )
        self._session.add(obj)
        await self._session.flush()
        return obj

    async def update_object(self, obj: StorageObject, **kwargs) -> StorageObject:
        for field, value in kwargs.items():
            if hasattr(obj, field):
                setattr(obj, field, value)
        obj.updated_at = _utcnow()
        await self._session.flush()
        return obj

    async def delete_object(self, obj: StorageObject) -> None:
        obj.deleted_at = _utcnow()
        obj.status = "deleted"
        obj.updated_at = _utcnow()
        await self._session.flush()

    async def mark_pending_deletion(self, user_id: uuid.UUID, object_id: uuid.UUID,
                                    *, now: datetime | None = None) -> StorageObject | None:
        moment = _aware(now)
        obj = await self.get_object_by_id(user_id, object_id, for_update=True)
        if obj is None:
            return None
        if obj.status == "active":
            obj.status = "pending_deletion"
            obj.updated_at = moment
            await self._session.flush()
        elif obj.status == "failed":
            obj.status = "pending_deletion"
            obj.updated_at = moment
            await self._session.flush()
        return obj

    async def list_objects(self, user_id: uuid.UUID, limit: int = 100,
                           offset: int = 0) -> dict:
        result = await self._session.execute(
            select(StorageObject)
            .where(
                StorageObject.user_id == user_id,
                StorageObject.status == "active",
            )
            .order_by(StorageObject.created_at.desc(), StorageObject.id.desc())
            .offset(offset)
            .limit(limit + 1)
        )
        rows = list(result.scalars().all())
        has_more = len(rows) > limit
        rows = rows[:limit]
        items = [
            {
                "id": str(r.id),
                "object_key": r.object_key,
                "original_name": r.original_name,
                "mime_type": r.mime_type,
                "size_bytes": r.size_bytes,
                "checksum_sha256": r.checksum_sha256,
                "status": r.status,
                "created_at": _iso(r.created_at),
                "updated_at": _iso(r.updated_at),
            }
            for r in rows
        ]
        return {
            "items": items,
            "next_cursor": str(offset + limit) if has_more else None,
            "has_more": has_more,
            "limit": limit,
            "offset": offset,
        }

    async def list_all_objects(self, user_id: uuid.UUID) -> list[StorageObject]:
        result = await self._session.execute(
            select(StorageObject)
            .where(StorageObject.user_id == user_id)
            .order_by(StorageObject.created_at.asc())
        )
        return list(result.scalars().all())

    async def list_objects_by_status(self, user_id: uuid.UUID,
                                     statuses: tuple[str, ...]) -> list[StorageObject]:
        result = await self._session.execute(
            select(StorageObject).where(
                StorageObject.user_id == user_id,
                StorageObject.status.in_(statuses),
            )
        )
        return list(result.scalars().all())

    # -- quotas / reservations ---------------------------------------------
    async def ensure_quota(self, user_id: uuid.UUID) -> None:
        """Create the one-per-user quota row if absent (missing quota never blocks)."""
        dialect = ""
        try:
            bind = self._session.get_bind()
            dialect = getattr(getattr(bind, "dialect", None), "name", "") or ""
        except Exception:  # noqa: BLE001 - fallback below
            dialect = ""
        values = {
            "user_id": user_id,
            "quota_bytes": None,
            "used_bytes": 0,
            "reserved_bytes": 0,
        }
        if dialect == "postgresql":
            await self._session.execute(
                pg_insert(StorageQuota).values(**values).on_conflict_do_nothing(
                    index_elements=["user_id"]
                )
            )
            return
        if dialect == "sqlite":
            await self._session.execute(
                sqlite_insert(StorageQuota).values(**values).on_conflict_do_nothing(
                    index_elements=["user_id"]
                )
            )
            return
        existing = await self.get_quota(user_id)
        if existing is None:
            self._session.add(StorageQuota(
                user_id=user_id, quota_bytes=None, used_bytes=0, reserved_bytes=0,
            ))
            await self._session.flush()

    async def lock_quota(self, user_id: uuid.UUID) -> StorageQuota:
        """Ensure + lock the user's quota row for the duration of the transaction."""
        await self.ensure_quota(user_id)
        result = await self._session.execute(
            select(StorageQuota)
            .where(StorageQuota.user_id == user_id)
            .with_for_update()
        )
        quota = result.scalar_one_or_none()
        if quota is None:
            # Very defensive fallback; should not happen after ensure_quota.
            await self.ensure_quota(user_id)
            quota = (await self._session.execute(
                select(StorageQuota).where(StorageQuota.user_id == user_id).with_for_update()
            )).scalar_one_or_none()
        if quota is None:
            raise RuntimeError("Storage quota row could not be provisioned.")
        return quota

    async def get_quota(self, user_id: uuid.UUID) -> StorageQuota | None:
        result = await self._session.execute(
            select(StorageQuota).where(StorageQuota.user_id == user_id)
        )
        return result.scalar_one_or_none()

    @staticmethod
    def _check_quota(quota: StorageQuota, *, used: int, reserved: int) -> None:
        if used < 0 or reserved < 0:
            raise ValidationAppError("Storage accounting values must be non-negative.")
        if quota.quota_bytes is not None and used + reserved > quota.quota_bytes:
            raise ValidationAppError(
                "Storage quota exceeded.",
                details=[{"field": "quota_bytes", "type": "exceeded"}],
            )

    async def create_reservation_for_limit(
        self,
        user_id: uuid.UUID,
        max_bytes: int,
        *,
        ttl_seconds: int = _RESERVATION_TTL_SECONDS,
        now: datetime | None = None,
    ) -> StorageReservation:
        """Reserve against an unknown-size stream without over-reserving.

        The reservation is the smaller of the configured maximum upload size
        and the currently available logical quota. If a quota exists and no
        capacity is available, the normal quota error is raised. Actual bytes
        are still verified and charged atomically at commit time.
        """
        if not isinstance(max_bytes, int) or max_bytes <= 0:
            raise ValidationAppError("Reservation size must be a positive integer.")
        moment = _aware(now)
        quota = await self.lock_quota(user_id)
        used = int(quota.used_bytes or 0)
        reserved = int(quota.reserved_bytes or 0)
        if quota.quota_bytes is None:
            expected = max_bytes
        else:
            available = int(quota.quota_bytes) - used - reserved
            self._check_quota(quota, used=used, reserved=reserved + 1)
            if available <= 0:
                raise ValidationAppError(
                    "Storage quota exceeded.",
                    details=[{"field": "quota_bytes", "type": "exceeded"}],
                )
            expected = min(max_bytes, available)
        return await self._insert_reservation(
            quota, user_id, expected, moment=moment, ttl_seconds=ttl_seconds,
        )

    async def _insert_reservation(
        self,
        quota: StorageQuota,
        user_id: uuid.UUID,
        expected_bytes: int,
        *,
        moment: datetime,
        ttl_seconds: int,
    ) -> StorageReservation:
        new_reserved = int(quota.reserved_bytes or 0) + expected_bytes
        self._check_quota(quota, used=int(quota.used_bytes or 0), reserved=new_reserved)
        reservation = StorageReservation(
            user_id=user_id,
            expected_bytes=expected_bytes,
            status=RESERVED_STATUS,
            expires_at=moment + timedelta(seconds=max(1, int(ttl_seconds))),
        )
        self._session.add(reservation)
        quota.reserved_bytes = new_reserved
        quota.updated_at = moment
        await self._session.flush()
        return reservation

    async def create_reservation(self, user_id: uuid.UUID, expected_bytes: int,
                                 *, ttl_seconds: int = _RESERVATION_TTL_SECONDS,
                                 now: datetime | None = None) -> StorageReservation:
        if not isinstance(expected_bytes, int) or expected_bytes <= 0:
            raise ValidationAppError("Reservation size must be a positive integer.")
        moment = _aware(now)
        quota = await self.lock_quota(user_id)
        return await self._insert_reservation(
            quota, user_id, expected_bytes, moment=moment, ttl_seconds=ttl_seconds,
        )

    async def commit_reservation(
        self,
        reservation_id: uuid.UUID,
        user_id: uuid.UUID,
        *,
        actual_bytes: int,
        object_key: str,
        original_name: str | None = None,
        mime_type: str | None = None,
        checksum_sha256: str | None = None,
        now: datetime | None = None,
    ) -> tuple[StorageObject, StorageReservation]:
        if not isinstance(actual_bytes, int) or actual_bytes < 0:
            raise ValidationAppError("Object size must be a non-negative integer.")
        moment = _aware(now)
        quota = await self.lock_quota(user_id)
        result = await self._session.execute(
            select(StorageReservation)
            .where(
                StorageReservation.id == reservation_id,
                StorageReservation.user_id == user_id,
            )
            .with_for_update()
        )
        reservation = result.scalar_one_or_none()
        if reservation is None:
            raise ValidationAppError("Storage reservation was not found.")
        if reservation.status != RESERVED_STATUS:
            raise ValidationAppError("Storage reservation is no longer active.")
        new_reserved = max(0, int(quota.reserved_bytes or 0) - int(reservation.expected_bytes))
        new_used = int(quota.used_bytes or 0) + actual_bytes
        self._check_quota(quota, used=new_used, reserved=new_reserved)
        obj = StorageObject(
            user_id=user_id,
            object_key=object_key,
            original_name=original_name,
            mime_type=mime_type,
            size_bytes=actual_bytes,
            checksum_sha256=checksum_sha256,
            status="active",
        )
        self._session.add(obj)
        await self._session.flush()
        reservation.status = "committed"
        reservation.storage_object_id = obj.id
        reservation.updated_at = moment
        quota.reserved_bytes = new_reserved
        quota.used_bytes = new_used
        quota.updated_at = moment
        await self._session.flush()
        return obj, reservation

    async def commit_without_reservation(
        self,
        user_id: uuid.UUID,
        *,
        actual_bytes: int,
        object_key: str,
        original_name: str | None = None,
        mime_type: str | None = None,
        checksum_sha256: str | None = None,
        now: datetime | None = None,
    ) -> StorageObject:
        if not isinstance(actual_bytes, int) or actual_bytes < 0:
            raise ValidationAppError("Object size must be a non-negative integer.")
        moment = _aware(now)
        quota = await self.lock_quota(user_id)
        new_used = int(quota.used_bytes or 0) + actual_bytes
        self._check_quota(quota, used=new_used, reserved=int(quota.reserved_bytes or 0))
        obj = StorageObject(
            user_id=user_id,
            object_key=object_key,
            original_name=original_name,
            mime_type=mime_type,
            size_bytes=actual_bytes,
            checksum_sha256=checksum_sha256,
            status="active",
        )
        self._session.add(obj)
        quota.used_bytes = new_used
        quota.updated_at = moment
        await self._session.flush()
        return obj

    async def release_reservation(self, user_id: uuid.UUID, reservation_id: uuid.UUID,
                                  *, target_status: str = "released",
                                  now: datetime | None = None) -> bool:
        if target_status not in ("released", "expired"):
            raise ValueError("Unsupported reservation release status.")
        moment = _aware(now)
        quota = await self.lock_quota(user_id)
        result = await self._session.execute(
            select(StorageReservation)
            .where(
                StorageReservation.id == reservation_id,
                StorageReservation.user_id == user_id,
            )
            .with_for_update()
        )
        reservation = result.scalar_one_or_none()
        if reservation is None or reservation.status != RESERVED_STATUS:
            return False
        reservation.status = target_status
        reservation.updated_at = moment
        quota.reserved_bytes = max(
            0, int(quota.reserved_bytes or 0) - int(reservation.expected_bytes)
        )
        quota.updated_at = moment
        await self._session.flush()
        return True

    async def list_expired_reservations(self, now: datetime | None = None, *,
                                        user_id: uuid.UUID | None = None,
                                        limit: int = 500) -> list[StorageReservation]:
        moment = _aware(now)
        stmt = select(StorageReservation).where(
            StorageReservation.status == RESERVED_STATUS,
            StorageReservation.expires_at < moment,
        )
        if user_id is not None:
            stmt = stmt.where(StorageReservation.user_id == user_id)
        stmt = stmt.order_by(StorageReservation.expires_at.asc()).limit(limit)
        result = await self._session.execute(stmt)
        return list(result.scalars().all())

    async def finalize_delete(self, user_id: uuid.UUID, object_id: uuid.UUID,
                              *, now: datetime | None = None) -> StorageObject | None:
        moment = _aware(now)
        quota = await self.lock_quota(user_id)
        result = await self._session.execute(
            select(StorageObject)
            .where(StorageObject.user_id == user_id, StorageObject.id == object_id)
            .with_for_update()
        )
        obj = result.scalar_one_or_none()
        if obj is None:
            return None
        if obj.status == "deleted":
            return obj
        if obj.status in USED_STATUSES:
            quota.used_bytes = max(
                0, int(quota.used_bytes or 0) - int(obj.size_bytes or 0)
            )
        obj.status = "deleted"
        obj.deleted_at = moment
        obj.updated_at = moment
        quota.updated_at = moment
        await self._session.flush()
        return obj

    async def mark_object_failed(self, user_id: uuid.UUID, object_id: uuid.UUID,
                                 *, now: datetime | None = None) -> StorageObject | None:
        moment = _aware(now)
        quota = await self.lock_quota(user_id)
        result = await self._session.execute(
            select(StorageObject)
            .where(StorageObject.user_id == user_id, StorageObject.id == object_id)
            .with_for_update()
        )
        obj = result.scalar_one_or_none()
        if obj is None or obj.status != "active":
            return obj
        quota.used_bytes = max(
            0, int(quota.used_bytes or 0) - int(obj.size_bytes or 0)
        )
        quota.updated_at = moment
        obj.status = "failed"
        obj.updated_at = moment
        await self._session.flush()
        return obj

    async def reconcile_accounting(self, user_id: uuid.UUID, *,
                                   now: datetime | None = None) -> dict:
        moment = _aware(now)
        quota = await self.lock_quota(user_id)
        used_result = await self._session.execute(
            select(func.coalesce(func.sum(StorageObject.size_bytes), 0)).where(
                StorageObject.user_id == user_id,
                StorageObject.status.in_(USED_STATUSES),
            )
        )
        reserved_result = await self._session.execute(
            select(func.coalesce(func.sum(StorageReservation.expected_bytes), 0)).where(
                StorageReservation.user_id == user_id,
                StorageReservation.status == RESERVED_STATUS,
            )
        )
        active_result = await self._session.execute(
            select(func.count()).select_from(StorageObject).where(
                StorageObject.user_id == user_id,
                StorageObject.status == "active",
            )
        )
        used = int(used_result.scalar_one() or 0)
        reserved = int(reserved_result.scalar_one() or 0)
        active_count = int(active_result.scalar_one() or 0)
        before = {
            "used_bytes": int(quota.used_bytes or 0),
            "reserved_bytes": int(quota.reserved_bytes or 0),
        }
        changed = before["used_bytes"] != used or before["reserved_bytes"] != reserved
        if changed:
            # Respect the DB quota check constraint; if legacy data exceeds a
            # configured quota, keep values valid by not writing impossible sums.
            if quota.quota_bytes is not None and used + reserved > quota.quota_bytes:
                raise ValidationAppError(
                    "Storage accounting cannot be reconciled within the configured quota."
                )
            quota.used_bytes = used
            quota.reserved_bytes = reserved
            quota.updated_at = moment
            await self._session.flush()
        return {
            "used_bytes": used,
            "reserved_bytes": reserved,
            "quota_bytes": quota.quota_bytes,
            "object_count": active_count,
            "before": before,
            "accounting_adjusted": changed,
        }

    async def compute_usage(self, user_id: uuid.UUID) -> dict:
        """Compute usage from authoritative DB objects and reserved rows."""
        used_result = await self._session.execute(
            select(func.coalesce(func.sum(StorageObject.size_bytes), 0)).where(
                StorageObject.user_id == user_id,
                StorageObject.status.in_(USED_STATUSES),
            )
        )
        reserved_result = await self._session.execute(
            select(func.coalesce(func.sum(StorageReservation.expected_bytes), 0)).where(
                StorageReservation.user_id == user_id,
                StorageReservation.status == RESERVED_STATUS,
            )
        )
        count_result = await self._session.execute(
            select(func.count()).select_from(StorageObject).where(
                StorageObject.user_id == user_id,
                StorageObject.status == "active",
            )
        )
        quota = await self.get_quota(user_id)
        return {
            "used_bytes": int(used_result.scalar_one() or 0),
            "reserved_bytes": int(reserved_result.scalar_one() or 0),
            "quota_bytes": quota.quota_bytes if quota is not None else None,
            "object_count": int(count_result.scalar_one() or 0),
        }
