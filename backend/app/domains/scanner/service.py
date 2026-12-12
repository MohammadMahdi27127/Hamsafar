"""Scanner service (Phase 7, Appendix B).

Backend keeps only scan summaries and minimal/redacted findings (§B.10,
§B.11): raw file names/paths/contents and granular usage history are
local-only, and any synced evidence carrying local-only keys or
oversized values is rejected per-finding (counted, never partially
applied to other findings). Session creation and incremental sync are
idempotency-key protected exactly like Planner mutations (Phase 5
``run_idempotent`` semantics over ``idempotency_records``).

Local tool *execution* never happens here: Scanner tools are Android
tools registered in the Central Agent Tool Registry (see
``app/agent/scanner_tools.py``); the backend only records the synced
results of scans the device performed itself.
"""
from __future__ import annotations

import base64
import hashlib
import json
import uuid
from collections.abc import Callable, Awaitable
from datetime import datetime, timedelta, timezone

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import ConflictAppError, NotFoundAppError, ValidationAppError
from app.db.models.planner import IdempotencyRecord
from app.db.models.scanner import (
    FINDING_SEVERITIES,
    FINDING_STATUSES,
    REPORT_STATUSES,
    REPORT_TYPES,
    ScannerFinding,
    ScannerReport,
)
from app.domains.planner.timeutil import as_utc
from app.domains.scanner import repository

SUMMARY_MAX_BYTES = 16 * 1024
EVIDENCE_MAX_BYTES = 8 * 1024
EVIDENCE_STRING_MAX = 1024
FINDINGS_PER_SYNC_MAX = 200
_IDEMPOTENCY_TTL = timedelta(hours=24)
_TERMINAL_STATUSES = ("completed", "partial", "failed", "cancelled")

#: Evidence keys that would leak local-only raw data (§B.11) — a finding
#: carrying any of these (at any depth) is rejected, not redacted
#: silently, so the client bug is visible in the rejected count.
FORBIDDEN_EVIDENCE_KEYS = frozenset({
    "path", "filepath", "file_path", "full_path", "absolute_path",
    "file_name", "filename", "name", "content", "raw_content",
    "bytes", "data", "uri", "tree_uri",
})


def _uid(value) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _iso(value: datetime | None) -> str | None:
    return _db_utc(value).isoformat() if value is not None else None


def _db_utc(value: datetime) -> datetime:
    """DB-read timestamps: SQLite returns naive values (assumed UTC,
    the storage convention); PostgreSQL returns aware ones."""
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return as_utc(value)


def _parse_dt(value, field: str) -> datetime | None:
    if value is None:
        return None
    if isinstance(value, datetime):
        return as_utc(value)
    if isinstance(value, str):
        try:
            return as_utc(datetime.fromisoformat(value.replace("Z", "+00:00")))
        except ValueError:
            pass
    raise ValidationAppError(f"Field '{field}' must be an ISO-8601 timestamp or null.",
                             details=[{"field": field, "value": str(value)[:80]}])


def _canonical_size(obj) -> int:
    return len(json.dumps(obj, sort_keys=True, default=str).encode("utf-8"))


def _evidence_ok(evidence) -> bool:
    if evidence is None:
        return True
    if not isinstance(evidence, dict) or _canonical_size(evidence) > EVIDENCE_MAX_BYTES:
        return False

    def walk(node) -> bool:
        if isinstance(node, dict):
            return all(
                isinstance(key, str) and key.lower() not in FORBIDDEN_EVIDENCE_KEYS and walk(val)
                for key, val in node.items())
        if isinstance(node, list):
            return all(walk(item) for item in node)
        if isinstance(node, str):
            return len(node) <= EVIDENCE_STRING_MAX
        return node is None or isinstance(node, (bool, int, float))

    return walk(evidence)


def report_wire(report: ScannerReport) -> dict:
    return {
        "id": str(report.id),
        "device_id": str(report.device_id) if report.device_id else None,
        "report_type": report.report_type,
        "status": report.status,
        "summary": report.summary,
        "started_at": _iso(report.started_at),
        "completed_at": _iso(report.completed_at),
        "created_at": _iso(report.created_at),
    }


def finding_wire(finding: ScannerFinding) -> dict:
    return {
        "id": str(finding.id),
        "report_id": str(finding.report_id),
        "category": finding.category,
        "severity": finding.severity,
        "title": finding.title,
        "description": finding.description,
        "evidence": finding.evidence,
        "confidence": float(finding.confidence) if finding.confidence is not None else None,
        "recommendation": finding.recommendation,
        "status": finding.status,
        "created_at": _iso(finding.created_at),
        "updated_at": _iso(finding.updated_at),
    }


def _encode_cursor(created_at: datetime, entity_id: uuid.UUID) -> str:
    raw = f"{_db_utc(created_at).isoformat()}|{entity_id}"
    return base64.urlsafe_b64encode(raw.encode("utf-8")).decode("ascii")


def _decode_cursor(cursor: str | None) -> tuple[datetime, uuid.UUID] | None:
    if not cursor:
        return None
    try:
        raw = base64.urlsafe_b64decode(cursor.encode("ascii")).decode("utf-8")
        iso, _, entity_id = raw.partition("|")
        return as_utc(datetime.fromisoformat(iso)), uuid.UUID(entity_id)
    except Exception:
        raise ValidationAppError("Invalid cursor.",
                                 details=[{"field": "cursor", "value": str(cursor)[:80]}])


def _clamp_limit(limit: int | None) -> int:
    return max(1, min(100, int(limit) if limit else 30))


class ScannerService:
    def __init__(self, session_factory):
        self._factory = session_factory

    # -- idempotency (same semantics as PlannerService.run_idempotent) --

    async def run_idempotent(self, user_id, *, scope: str, key: str | None,
                             request_obj: dict,
                             producer: Callable[[AsyncSession], Awaitable[tuple[int, dict]]],
                             ) -> tuple[int, dict]:
        if not key:
            async with self._factory() as session:
                status, body = await producer(session)
                await session.commit()
                return status, body
        request_hash = hashlib.sha256(
            json.dumps(request_obj, sort_keys=True, default=str).encode()).hexdigest()
        record_id = uuid.uuid4()
        async with self._factory() as session:
            existing = await session.execute(select(IdempotencyRecord).where(
                IdempotencyRecord.user_id == _uid(user_id),
                IdempotencyRecord.operation_scope == scope,
                IdempotencyRecord.idempotency_key == key))
            record = existing.scalar_one_or_none()
            if record is not None:
                if record.request_hash != request_hash:
                    raise ConflictAppError("Idempotency key reused with a different payload.",
                                           code="IDEMPOTENCY_KEY_REUSED")
                if record.status == "completed" and record.response_reference:
                    ref = record.response_reference
                    return int(ref.get("status", 200)), ref.get("body") or {}
                if record.expires_at and _db_utc(record.expires_at) > _now():
                    raise ConflictAppError("Request with this idempotency key is in progress.",
                                           details=[{"field": "Idempotency-Key", "type": "processing"}])
                await session.delete(record)
                await session.flush()
            session.add(IdempotencyRecord(
                id=record_id, user_id=_uid(user_id), operation_scope=scope,
                idempotency_key=key, request_hash=request_hash, status="processing",
                expires_at=_now() + _IDEMPOTENCY_TTL))
            await session.commit()
        try:
            async with self._factory() as session:
                status, body = await producer(session)
                await session.commit()
        except Exception:
            async with self._factory() as cleanup:
                stale = await cleanup.get(IdempotencyRecord, record_id)
                if stale is not None:
                    await cleanup.delete(stale)
                    await cleanup.commit()
            raise
        async with self._factory() as session:
            record = await session.get(IdempotencyRecord, record_id)
            if record is not None:
                record.status = "completed"
                record.response_reference = {"status": status, "body": body}
                await session.commit()
        return status, body

    # -- sessions ---------------------------------------------------------

    async def create_session(self, user_id, data: dict) -> dict:
        if not isinstance(data, dict):
            raise ValidationAppError("Session payload must be a JSON object.")
        report_type = data.get("report_type")
        if report_type not in REPORT_TYPES:
            raise ValidationAppError(
                f"report_type must be one of {list(REPORT_TYPES)}.",
                details=[{"field": "report_type", "value": str(report_type)}])
        status = data.get("status") or "queued"
        if status not in REPORT_STATUSES:
            raise ValidationAppError(
                f"status must be one of {list(REPORT_STATUSES)}.",
                details=[{"field": "status", "value": str(status)}])
        summary = data.get("summary")
        if summary is not None and (not isinstance(summary, dict)
                                    or _canonical_size(summary) > SUMMARY_MAX_BYTES):
            raise ValidationAppError("summary must be an object within the size limit.",
                                     details=[{"field": "summary", "type": "invalid_or_oversized"}])
        started_at = _parse_dt(data.get("started_at"), "started_at")
        completed_at = _parse_dt(data.get("completed_at"), "completed_at")
        uid = _uid(user_id)
        # Phase 7 completion (architect decision): a session must belong
        # to a valid registered device. Clients without authenticated
        # device identity keep results locally (deferred sync) and
        # never send null/fabricated ids.
        if not data.get("device_id"):
            raise ValidationAppError(
                "device_id is required and must reference a registered device.",
                details=[{"field": "device_id", "type": "missing"}])
        try:
            device_id = _uid(data["device_id"])
        except (ValueError, TypeError):
            raise ValidationAppError("device_id must be a UUID.",
                                     details=[{"field": "device_id", "value": str(data["device_id"])[:80]}])
        async with self._factory() as session:
            if device_id is not None:
                if await repository.get_owned_device(session, uid, device_id) is None:
                    raise NotFoundAppError("Device not found.")
            report = ScannerReport(
                user_id=uid, device_id=device_id, report_type=report_type,
                status=status, summary=summary,
                started_at=started_at, completed_at=completed_at)
            session.add(report)
            await session.commit()
            await session.refresh(report)
            return report_wire(report)

    async def get_session(self, user_id, session_id) -> dict:
        async with self._factory() as session:
            report = await repository.get_report(session, _uid(user_id), _uid(session_id))
            if report is None:
                raise NotFoundAppError("Scanner session not found.")
            return report_wire(report)

    async def list_sessions(self, user_id, *, cursor: str | None = None,
                            limit: int | None = 30) -> dict:
        page_limit = _clamp_limit(limit)
        async with self._factory() as session:
            rows = await repository.list_reports(
                session, _uid(user_id), cursor=_decode_cursor(cursor), limit=page_limit)
            items = rows[:page_limit]
            next_cursor = (_encode_cursor(items[-1].created_at, items[-1].id)
                           if len(rows) > page_limit and items else None)
            return {"items": [report_wire(r) for r in items], "next_cursor": next_cursor}

    # -- findings sync ------------------------------------------------------

    @staticmethod
    def _validated_finding(raw, report_id: uuid.UUID):
        """Return normalized fields dict, or None when the finding must be rejected."""
        if not isinstance(raw, dict):
            return None
        category = raw.get("category")
        severity = raw.get("severity")
        title = raw.get("title")
        if not (isinstance(category, str) and 1 <= len(category) <= 32):
            return None
        if severity not in FINDING_SEVERITIES:
            return None
        if not (isinstance(title, str) and 1 <= len(title) <= 240):
            return None
        description = raw.get("description")
        if description is not None and (not isinstance(description, str) or len(description) > 4000):
            return None
        confidence = raw.get("confidence")
        if confidence is not None and (isinstance(confidence, bool)
                                       or not isinstance(confidence, (int, float))
                                       or not 0 <= float(confidence) <= 1):
            return None
        status = raw.get("status") or "open"
        if status not in FINDING_STATUSES:
            return None
        evidence = raw.get("evidence")
        if not _evidence_ok(evidence):
            return None
        recommendation = raw.get("recommendation")
        if recommendation is not None and (not isinstance(recommendation, dict)
                                        or _canonical_size(recommendation) > EVIDENCE_MAX_BYTES):
            return None
        if raw.get("report_id"):
            try:
                if _uid(raw["report_id"]) != report_id:
                    return None
            except (ValueError, TypeError):
                return None
        finding_id = None
        if raw.get("id"):
            try:
                finding_id = _uid(raw["id"])
            except (ValueError, TypeError):
                return None
        return {
            "id": finding_id, "category": category, "severity": severity,
            "title": title, "description": description, "evidence": evidence,
            "confidence": float(confidence) if confidence is not None else None,
            "recommendation": recommendation, "status": status,
        }

    async def sync_session(self, user_id, session_id, data: dict) -> dict:
        if not isinstance(data, dict):
            raise ValidationAppError("Sync payload must be a JSON object.")
        findings = data.get("findings") or []
        if not isinstance(findings, list) or len(findings) > FINDINGS_PER_SYNC_MAX:
            raise ValidationAppError(
                f"findings must be an array of at most {FINDINGS_PER_SYNC_MAX} items.",
                details=[{"field": "findings", "type": "invalid_or_oversized"}])
        status = data.get("status")
        if status is not None and status not in REPORT_STATUSES:
            raise ValidationAppError(
                f"status must be one of {list(REPORT_STATUSES)}.",
                details=[{"field": "status", "value": str(status)}])
        uid, sid = _uid(user_id), _uid(session_id)
        accepted = rejected = 0
        async with self._factory() as session:
            report = await repository.get_report(session, uid, sid)
            if report is None:
                raise NotFoundAppError("Scanner session not found.")
            for raw in findings:
                fields = self._validated_finding(raw, sid)
                if fields is None:
                    rejected += 1
                    continue
                finding_id = fields.pop("id") or uuid.uuid4()
                existing = await repository.get_finding(session, uid, finding_id)
                if existing is not None and existing.report_id != sid:
                    rejected += 1
                    continue
                if existing is None:
                    session.add(ScannerFinding(
                        id=finding_id, user_id=uid, report_id=sid, **fields))
                else:
                    for key, value in fields.items():
                        setattr(existing, key, value)
                    existing.updated_at = _now()
                accepted += 1
            if status is not None:
                report.status = status
                if status in _TERMINAL_STATUSES and report.completed_at is None:
                    report.completed_at = _now()
            await session.commit()
        return {"accepted": accepted, "rejected": rejected}

    async def list_findings(self, user_id, *, report_id: str | None = None,
                            cursor: str | None = None, limit: int | None = 30) -> dict:
        page_limit = _clamp_limit(limit)
        rid = None
        if report_id:
            try:
                rid = _uid(report_id)
            except (ValueError, TypeError):
                raise ValidationAppError("report_id must be a UUID.",
                                         details=[{"field": "report_id", "value": str(report_id)[:80]}])
        async with self._factory() as session:
            rows = await repository.list_findings(
                session, _uid(user_id), report_id=rid,
                cursor=_decode_cursor(cursor), limit=page_limit)
            items = rows[:page_limit]
            next_cursor = (_encode_cursor(items[-1].created_at, items[-1].id)
                           if len(rows) > page_limit and items else None)
            return {"items": [finding_wire(f) for f in items], "next_cursor": next_cursor}

    async def get_finding(self, user_id, finding_id) -> dict:
        async with self._factory() as session:
            finding = await repository.get_finding(session, _uid(user_id), _uid(finding_id))
            if finding is None:
                raise NotFoundAppError("Scanner finding not found.")
            return finding_wire(finding)
