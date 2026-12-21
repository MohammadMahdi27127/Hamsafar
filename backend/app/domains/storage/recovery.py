"""Storage domain recovery and reconciliation service (Phase 4)."""
from __future__ import annotations

import logging
import uuid
from datetime import datetime, timezone

from sqlalchemy import select

from app.core.config import Settings
from app.core.errors import AppError
from app.db.models.storage import StorageObject
from app.domains.storage.repository import (
    RESERVED_STATUS,
    USED_STATUSES,
    StorageRepository,
)
from app.domains.storage.service import StorageService
from app.providers.storage import ProviderError, ProviderNotFoundError

logger = logging.getLogger(__name__)


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _aware(value: datetime | None) -> datetime:
    if value is None:
        return _now()
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc)


def _parse_iso(value: str | None) -> datetime | None:
    if not value:
        return None
    try:
        parsed = datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    except ValueError:
        return None
    return _aware(parsed)


class StorageRecoveryService:
    """Recovery and reconciliation for storage accounting and object lifecycles."""

    def __init__(self, session_factory, settings: Settings | None = None, *,
                 provider=None):
        if hasattr(session_factory, "session_factory"):
            session_factory = session_factory.session_factory
        if not callable(session_factory):
            raise TypeError("StorageRecoveryService requires a session_factory callable.")
        self._factory = session_factory
        self._settings = settings
        self._storage = StorageService(session_factory, settings, provider=provider)

    @property
    def provider(self):
        return self._storage.provider

    @staticmethod
    def _prefix(user_id: uuid.UUID) -> str:
        return f"obj/{user_id.hex}/"

    async def cleanup_expired_reservations(self, user_id: uuid.UUID | None = None, *,
                                           now: datetime | None = None,
                                           batch_size: int = 500) -> int:
        """Release stale ``reserved`` reservations safely (conditional per row)."""
        moment = _aware(now)
        released = 0
        while True:
            async with self._factory() as session:
                expired = await StorageRepository(session).list_expired_reservations(
                    moment, user_id=user_id, limit=batch_size,
                )
                rows = [(r.user_id, r.id) for r in expired]
            if not rows:
                break
            progressed = 0
            for owner_id, reservation_id in rows:
                async with self._factory() as session:
                    did_release = await StorageRepository(session).release_reservation(
                        owner_id, reservation_id, target_status="expired", now=moment,
                    )
                    if did_release:
                        await session.commit()
                        released += 1
                        progressed += 1
                    else:
                        await session.rollback()
                        progressed += 1  # concurrently released/committed; keep scanning
            if len(rows) < batch_size:
                break
        return released

    async def _mark_failed(self, user_id: uuid.UUID, object_id: uuid.UUID,
                           now: datetime) -> bool:
        async with self._factory() as session:
            obj = await StorageRepository(session).mark_object_failed(
                user_id, object_id, now=now,
            )
            changed = obj is not None and obj.status == "failed"
            await session.commit()
            return changed

    async def _finalize_delete(self, user_id: uuid.UUID, object_id: uuid.UUID,
                               now: datetime) -> bool:
        async with self._factory() as session:
            obj = await StorageRepository(session).finalize_delete(
                user_id, object_id, now=now,
            )
            changed = obj is not None and obj.status == "deleted"
            await session.commit()
            return changed

    async def _reconcile_quota(self, user_id: uuid.UUID, now: datetime) -> dict:
        async with self._factory() as session:
            result = await StorageRepository(session).reconcile_accounting(
                user_id, now=now,
            )
            await session.commit()
            return result

    async def _usage(self, user_id: uuid.UUID) -> dict:
        async with self._factory() as session:
            return await StorageRepository(session).compute_usage(user_id)

    async def reconcile_user_accounting(self, user_id: uuid.UUID, *,
                                        verify_provider: bool = True,
                                        now: datetime | None = None) -> dict:
        """Reconcile quota accounting and optionally verify provider state.

        Provider unavailability is reported as ``provider_status=unavailable``
        and never interpreted as missing provider objects.
        """
        user_id = user_id if isinstance(user_id, uuid.UUID) else uuid.UUID(str(user_id))
        moment = _aware(now)
        anomalies: list[dict] = []
        await self.cleanup_expired_reservations(user_id=user_id, now=moment)
        rec = await self._reconcile_quota(user_id, moment)
        if rec["before"]["used_bytes"] != rec["used_bytes"]:
            anomalies.append({
                "type": "usage_mismatch",
                "field": "used_bytes",
                "recorded": rec["before"]["used_bytes"],
                "actual": rec["used_bytes"],
            })
        if rec["before"]["reserved_bytes"] != rec["reserved_bytes"]:
            anomalies.append({
                "type": "reservation_mismatch",
                "field": "reserved_bytes",
                "recorded": rec["before"]["reserved_bytes"],
                "actual": rec["reserved_bytes"],
            })

        # Snapshot current active/pending objects for provider verification.
        async with self._factory() as session:
            objects = await StorageRepository(session).list_objects_by_status(
                user_id, USED_STATUSES,
            )
            snapshot = [
                {
                    "id": o.id,
                    "object_key": o.object_key,
                    "size_bytes": o.size_bytes,
                    "checksum_sha256": o.checksum_sha256,
                    "status": o.status,
                }
                for o in objects
            ]

        provider_status = "not_checked"
        provider_verified = False
        missing_object_ids: list[str] = []
        deferred_objects: list[str] = []
        completed_pending_deletions = 0

        if verify_provider:
            try:
                provider = self.provider
            except AppError as exc:
                provider_status = "unavailable"
                anomalies.append({
                    "type": "provider_unavailable",
                    "provider_error": getattr(exc, "code", "DEPENDENCY_UNAVAILABLE"),
                })
                provider = None
            if provider is not None:
                try:
                    metas = await provider.list_objects(prefix=self._prefix(user_id))
                except ProviderError as exc:
                    provider_status = "unavailable"
                    anomalies.append({
                        "type": "provider_unavailable", "provider_error": exc.code,
                    })
                    metas = None
                except Exception as exc:  # noqa: BLE001
                    provider_status = "unavailable"
                    anomalies.append({
                        "type": "provider_unavailable",
                        "provider_error": "PROVIDER_UNAVAILABLE",
                    })
                    logger.warning("storage_recovery_provider_failed type=%s",
                                   type(exc).__name__)
                    metas = None
                if metas is not None:
                    provider_status = "ok"
                    provider_verified = True
                    by_key = {meta.object_key: meta for meta in metas}
                    for obj in snapshot:
                        if obj["status"] == "active":
                            meta = by_key.get(obj["object_key"])
                            if meta is None:
                                changed = await self._mark_failed(
                                    user_id, obj["id"], moment,
                                )
                                if changed:
                                    missing_object_ids.append(str(obj["id"]))
                                    anomalies.append({
                                        "type": "missing_provider_object",
                                        "object_id": str(obj["id"]),
                                        "object_key": obj["object_key"],
                                    })
                                continue
                            integrity_error = None
                            if meta.size_bytes != obj["size_bytes"]:
                                integrity_error = "size_mismatch"
                            elif (meta.checksum_sha256 and obj["checksum_sha256"]
                                  and meta.checksum_sha256 != obj["checksum_sha256"]):
                                integrity_error = "checksum_mismatch"
                            if integrity_error:
                                changed = await self._mark_failed(
                                    user_id, obj["id"], moment,
                                )
                                if changed:
                                    anomalies.append({
                                        "type": integrity_error,
                                        "object_id": str(obj["id"]),
                                        "object_key": obj["object_key"],
                                    })
                        elif obj["status"] == "pending_deletion":
                            try:
                                await provider.delete(obj["object_key"])
                            except ProviderError as exc:
                                provider_status = "unavailable"
                                deferred_objects.append(str(obj["id"]))
                                anomalies.append({
                                    "type": "pending_deletion_deferred",
                                    "object_id": str(obj["id"]),
                                    "provider_error": exc.code,
                                })
                                continue
                            finalized = await self._finalize_delete(
                                user_id, obj["id"], moment,
                            )
                            if finalized:
                                completed_pending_deletions += 1
                                anomalies.append({
                                    "type": "pending_deletion_completed",
                                    "object_id": str(obj["id"]),
                                })
                    # Keep quota synchronized after any repair performed above.
                    await self._reconcile_quota(user_id, moment)

        usage = await self._usage(user_id)
        return {
            "user_id": str(user_id),
            "used_bytes": usage["used_bytes"],
            "reserved_bytes": usage["reserved_bytes"],
            "quota_bytes": usage["quota_bytes"],
            "object_count": usage["object_count"],
            "accounting_adjusted": bool(rec["accounting_adjusted"]),
            "anomalies": anomalies,
            "provider_status": provider_status,
            "provider_verified": provider_verified,
            "missing_provider_objects": missing_object_ids,
            "deferred_pending_deletions": deferred_objects,
            "completed_pending_deletions": completed_pending_deletions,
        }

    async def audit_orphan_objects(self, user_id: uuid.UUID, *,
                                   prefix: str | None = None,
                                   grace_period_seconds: int = 3600,
                                   now: datetime | None = None) -> dict:
        """Report physical provider objects without active DB metadata.

        Read-only with respect to provider objects: deletion requires an
        explicit ``cleanup_orphan_objects(confirm=True)`` call. Unknown-age
        objects and objects inside the grace period are never reported as safe
        to delete. Provider unavailability returns no orphan evidence.
        """
        user_id = user_id if isinstance(user_id, uuid.UUID) else uuid.UUID(str(user_id))
        moment = _aware(now)
        scope_prefix = prefix if prefix is not None else self._prefix(user_id)
        accounting_adjusted = False

        async with self._factory() as session:
            repo = StorageRepository(session)
            objects = await repo.list_all_objects(user_id)
            known_objects = [
                {
                    "object_key": o.object_key,
                    "status": o.status,
                    "size_bytes": o.size_bytes,
                }
                for o in objects
            ]
            active_total = sum(
                int(o.size_bytes or 0) for o in objects if o.status in USED_STATUSES
            )
            active_count = sum(1 for o in objects if o.status == "active")
            quota = await repo.get_quota(user_id)
            if (quota is not None and int(quota.used_bytes or 0) != active_total
                    and (quota.quota_bytes is None
                         or active_total + int(quota.reserved_bytes or 0) <= quota.quota_bytes)):
                quota.used_bytes = active_total
                quota.updated_at = moment
                await session.commit()
                accounting_adjusted = True
            else:
                await session.rollback()

        base = {
            "active_object_count": active_count,
            "total_bytes": active_total,
            "accounting_adjusted": accounting_adjusted,
            "db_object_count": len(known_objects),
            "scope_prefix": scope_prefix,
            "grace_period_seconds": int(max(0, grace_period_seconds)),
            "deletion_performed": False,
        }
        try:
            provider = self.provider
        except AppError:
            return {
                **base,
                "provider_status": "unavailable",
                "provider_error": "DEPENDENCY_UNAVAILABLE",
                "provider_object_count": 0,
                "orphan_count": 0,
                "orphans": [],
            }
        try:
            metas = await provider.list_objects(prefix=scope_prefix)
        except ProviderError as exc:
            return {
                **base,
                "provider_status": "unavailable",
                "provider_error": exc.code,
                "provider_object_count": 0,
                "orphan_count": 0,
                "orphans": [],
            }
        except Exception as exc:  # noqa: BLE001
            logger.warning("storage_orphan_audit_list_failed type=%s", type(exc).__name__)
            return {
                **base,
                "provider_status": "unavailable",
                "provider_error": "PROVIDER_UNAVAILABLE",
                "provider_object_count": 0,
                "orphan_count": 0,
                "orphans": [],
            }

        known_active_keys = {o["object_key"] for o in known_objects
                             if o["status"] in USED_STATUSES}
        orphans: list[dict] = []
        for meta in metas:
            if meta.object_key in known_active_keys:
                continue
            created = _parse_iso(meta.created_at)
            if created is None:
                continue  # cannot establish safe age -> never classify
            age = (moment - created).total_seconds()
            if age < max(0, int(grace_period_seconds)):
                continue
            orphans.append({
                "object_key": meta.object_key,
                "size_bytes": meta.size_bytes,
                "checksum_sha256": meta.checksum_sha256,
                "created_at": meta.created_at,
                "age_seconds": int(age),
            })
        return {
            **base,
            "provider_status": "ok",
            "provider_object_count": len(metas),
            "orphan_count": len(orphans),
            "orphans": orphans,
        }

    async def cleanup_orphan_objects(self, user_id: uuid.UUID, *,
                                     grace_period_seconds: int = 3600,
                                     confirm: bool = False,
                                     now: datetime | None = None) -> dict:
        """Explicitly delete aged orphan objects.

        Requires ``confirm=True``; provider deletion is always scoped to the
        user's object prefix and performed only after a fresh audit.
        """
        user_id = user_id if isinstance(user_id, uuid.UUID) else uuid.UUID(str(user_id))
        audit = await self.audit_orphan_objects(
            user_id, grace_period_seconds=grace_period_seconds, now=now,
        )
        if not confirm or audit.get("provider_status") != "ok":
            return {
                **audit,
                "deletion_performed": False,
                "requires_confirmation": not confirm,
            }
        prefix = audit["scope_prefix"]
        provider = self.provider
        deleted: list[str] = []
        failed = 0
        for orphan in audit.get("orphans", []):
            key = orphan["object_key"]
            if not str(key).startswith(prefix):
                continue
            try:
                await provider.delete(key)
                deleted.append(key)
            except ProviderError as exc:
                failed += 1
                return {
                    **audit,
                    "deletion_performed": bool(deleted),
                    "deleted_keys": deleted,
                    "provider_status": "unavailable",
                    "provider_error": exc.code,
                }
        remaining = [o for o in audit["orphans"] if o["object_key"] not in deleted]
        return {
            **audit,
            "deletion_performed": bool(deleted),
            "deleted_keys": deleted,
            "deletion_failed_count": failed,
            "orphans": remaining,
            "orphan_count": len(remaining),
        }

    async def recover_pending_deletions(self, user_id: uuid.UUID | None = None, *,
                                        now: datetime | None = None,
                                        limit: int = 200) -> dict:
        """Retry durable ``pending_deletion`` objects once the provider is usable."""
        moment = _aware(now)
        async with self._factory() as session:
            stmt = select(StorageObject).where(StorageObject.status == "pending_deletion")
            if user_id is not None:
                owner = user_id if isinstance(user_id, uuid.UUID) else uuid.UUID(str(user_id))
                stmt = stmt.where(StorageObject.user_id == owner)
            stmt = stmt.order_by(StorageObject.updated_at.asc()).limit(limit)
            rows = list((await session.execute(stmt)).scalars().all())
            pending = [(o.user_id, o.id, o.object_key) for o in rows]
        if not pending:
            return {"completed": 0, "deferred": 0, "provider_status": "idle"}
        try:
            provider = self.provider
        except AppError:
            return {"completed": 0, "deferred": len(pending), "provider_status": "unavailable"}
        completed = 0
        deferred = 0
        provider_status = "ok"
        for owner_id, object_id, object_key in pending:
            try:
                await provider.delete(object_key)
            except ProviderError as exc:
                provider_status = "unavailable"
                deferred += 1
                logger.warning("storage_pending_delete_deferred code=%s", exc.code)
                continue
            if await self._finalize_delete(owner_id, object_id, moment):
                completed += 1
        return {
            "completed": completed,
            "deferred": deferred,
            "provider_status": provider_status,
        }
