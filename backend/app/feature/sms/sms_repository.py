"""Persistence helpers for the SMS Intelligence domain (Phase 7).

Every query is scoped by ``user_id`` so a rule/history/feedback row can only
ever be read or mutated by its owner. Invalid UUID inputs raise
``ValidationAppError`` (never a bare ``ValueError`` leaking as HTTP 500).
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Any, Optional

import sqlalchemy as sa
from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import ValidationAppError
from app.db.models.sms import (
    SmsExtractionFeedback,
    SmsMonitoringHistory,
    SmsMonitoringRule,
)
from app.feature.sms.sms_models import SmsRuleStatus


def _uid(value: str | uuid.UUID, field: str = "id") -> uuid.UUID:
    if isinstance(value, uuid.UUID):
        return value
    try:
        return uuid.UUID(str(value))
    except (TypeError, ValueError, AttributeError):
        raise ValidationAppError(
            f"{field} must be a valid UUID.",
            details=[{"field": field, "type": "invalid"}],
        )


def _epoch_ms(value: datetime | None) -> int | None:
    if value is None:
        return None
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return int(value.timestamp() * 1000)


def _status_of(value: Any) -> str:
    if isinstance(value, SmsRuleStatus):
        return value.value
    if isinstance(value, str):
        return SmsRuleStatus(value).value
    return str(value)


class SmsRuleRepository:
    @staticmethod
    async def list_for_user(
        session: AsyncSession, user_id: uuid.UUID, only_active: bool = False
    ) -> list[dict]:
        stmt = select(SmsMonitoringRule).where(SmsMonitoringRule.user_id == _uid(user_id, "user_id"))
        if only_active:
            stmt = stmt.where(SmsMonitoringRule.status == SmsRuleStatus.active)
        result = await session.execute(stmt.order_by(SmsMonitoringRule.created_at.desc()))
        rules = result.scalars().all()
        return [
            {
                "rule_id": str(r.id),
                "name": r.name,
                "status": _status_of(r.status),
                "version": r.version,
                "created_at_epoch_ms": _epoch_ms(r.created_at),
                "last_execution_epoch_ms": _epoch_ms(r.last_execution_at),
                "match_count": r.match_count,
                "spec_json": r.spec_json,
            }
            for r in rules
        ]

    @staticmethod
    async def get_row(
        session: AsyncSession, user_id: uuid.UUID, rule_id: str | uuid.UUID
    ) -> Optional[SmsMonitoringRule]:
        stmt = select(SmsMonitoringRule).where(
            SmsMonitoringRule.id == _uid(rule_id, "rule_id"),
            SmsMonitoringRule.user_id == _uid(user_id, "user_id"),
        )
        return (await session.execute(stmt)).scalar_one_or_none()

    @staticmethod
    async def get_by_id(
        session: AsyncSession, user_id: uuid.UUID, rule_id: str | uuid.UUID
    ) -> Optional[dict]:
        r = await SmsRuleRepository.get_row(session, user_id, rule_id)
        if r is None:
            return None
        return {
            "rule_id": str(r.id),
            "name": r.name,
            "status": _status_of(r.status),
            "spec_json": r.spec_json,
            "version": r.version,
            "created_at_epoch_ms": _epoch_ms(r.created_at),
            "updated_at_epoch_ms": _epoch_ms(r.updated_at),
            "last_execution_epoch_ms": _epoch_ms(r.last_execution_at),
            "match_count": r.match_count,
        }

    @staticmethod
    async def upsert(session: AsyncSession, user_id: uuid.UUID, rule_data: dict) -> SmsMonitoringRule:
        rule_id = _uid(rule_data["rule_id"], "rule_id")
        owner = _uid(user_id, "user_id")
        stmt = select(SmsMonitoringRule).where(
            SmsMonitoringRule.id == rule_id,
            SmsMonitoringRule.user_id == owner,
        )
        rule = (await session.execute(stmt)).scalar_one_or_none()
        status_value = rule_data.get("status")
        if status_value is None:
            status = rule.status if rule is not None else SmsRuleStatus.proposed
        else:
            try:
                status = SmsRuleStatus(status_value)
            except ValueError:
                raise ValidationAppError(
                    f"Unsupported SMS rule status: {status_value!r}",
                    details=[{"field": "status", "type": "invalid"}],
                )
        now = datetime.now(timezone.utc)
        if rule is not None:
            if "name" in rule_data:
                rule.name = rule_data["name"]
            rule.status = status
            if "spec_json" in rule_data:
                rule.spec_json = rule_data["spec_json"]
            if "version" in rule_data:
                rule.version = int(rule_data["version"])
            rule.updated_at = now
            if "last_execution_at" in rule_data:
                rule.last_execution_at = rule_data["last_execution_at"]
            if "match_count" in rule_data:
                rule.match_count = int(rule_data["match_count"])
            await session.flush()
            return rule

        rule = SmsMonitoringRule(
            id=rule_id,
            user_id=owner,
            name=rule_data["name"],
            status=status,
            spec_json=rule_data["spec_json"],
            version=int(rule_data.get("version", 1)),
            created_at=now,
            updated_at=now,
        )
        session.add(rule)
        await session.flush()
        return rule


class SmsHistoryRepository:
    @staticmethod
    async def list(
        session: AsyncSession, user_id: uuid.UUID, rule_id: Optional[str] = None,
        limit: int = 50,
    ) -> list[dict]:
        try:
            limit = max(1, min(int(limit), 200))
        except (TypeError, ValueError):
            raise ValidationAppError("limit must be an integer.")
        stmt = select(SmsMonitoringHistory).where(
            SmsMonitoringHistory.user_id == _uid(user_id, "user_id")
        )
        if rule_id:
            stmt = stmt.where(SmsMonitoringHistory.rule_id == _uid(rule_id, "rule_id"))
        result = await session.execute(
            stmt.order_by(SmsMonitoringHistory.received_at.desc()).limit(limit)
        )
        entries = result.scalars().all()
        return [
            {
                "match_id": str(e.id),
                "rule_id": str(e.rule_id),
                "message_fingerprint": e.message_fingerprint,
                "received_at_epoch_ms": _epoch_ms(e.received_at),
                "outcome": e.outcome,
                "matched_at_epoch_ms": _epoch_ms(e.matched_at),
                "extraction_summary": e.extraction_summary,
                "notification_sent": bool(e.notification_sent),
                "proposal_created": bool(e.proposal_created),
                "proposal_id": str(e.proposal_id) if e.proposal_id else None,
            }
            for e in entries
        ]


class SmsStatisticsRepository:
    @staticmethod
    async def get(session: AsyncSession, user_id: uuid.UUID) -> dict:
        owner = _uid(user_id, "user_id")
        matched_case = sa.case((SmsMonitoringHistory.outcome == "matched", 1), else_=0)
        notified_case = sa.case((SmsMonitoringHistory.notification_sent.is_(True), 1), else_=0)
        proposed_case = sa.case((SmsMonitoringHistory.proposal_created.is_(True), 1), else_=0)

        total_stmt = select(
            func.count(SmsMonitoringHistory.id),
            func.coalesce(func.sum(matched_case), 0),
            func.coalesce(func.sum(notified_case), 0),
            func.coalesce(func.sum(proposed_case), 0),
        ).where(SmsMonitoringHistory.user_id == owner)
        total_messages, total_matches, total_notifications, total_proposals = (
            await session.execute(total_stmt)
        ).one()

        per_rule_stmt = (
            select(
                SmsMonitoringRule.id,
                SmsMonitoringRule.name,
                func.count(SmsMonitoringHistory.id),
                func.coalesce(func.sum(matched_case), 0),
                func.coalesce(func.sum(notified_case), 0),
                func.coalesce(func.sum(proposed_case), 0),
                func.max(SmsMonitoringHistory.matched_at),
            )
            .join(
                SmsMonitoringHistory,
                sa.and_(
                    SmsMonitoringRule.id == SmsMonitoringHistory.rule_id,
                    SmsMonitoringRule.user_id == SmsMonitoringHistory.user_id,
                ),
                isouter=True,
            )
            .where(SmsMonitoringRule.user_id == owner)
            .group_by(SmsMonitoringRule.id, SmsMonitoringRule.name)
        )
        per_rule = [
            {
                "rule_id": str(r[0]),
                "rule_name": r[1],
                "messages_processed": int(r[2] or 0),
                "matches": int(r[3] or 0),
                "notifications_sent": int(r[4] or 0),
                "proposals_created": int(r[5] or 0),
                "last_match_epoch_ms": _epoch_ms(r[6]),
            }
            for r in (await session.execute(per_rule_stmt)).all()
        ]
        return {
            "total_messages": int(total_messages or 0),
            "total_matches": int(total_matches or 0),
            "total_notifications": int(total_notifications or 0),
            "total_proposals": int(total_proposals or 0),
            "per_rule": per_rule,
        }


class SmsMatchRepository:
    @staticmethod
    async def get_row(
        session: AsyncSession, user_id: uuid.UUID, match_id: str | uuid.UUID
    ) -> Optional[SmsMonitoringHistory]:
        stmt = select(SmsMonitoringHistory).where(
            SmsMonitoringHistory.id == _uid(match_id, "match_id"),
            SmsMonitoringHistory.user_id == _uid(user_id, "user_id"),
        )
        return (await session.execute(stmt)).scalar_one_or_none()

    @staticmethod
    async def get_by_id(
        session: AsyncSession, user_id: uuid.UUID, match_id: str
    ) -> Optional[dict]:
        m = await SmsMatchRepository.get_row(session, user_id, match_id)
        if m is None:
            return None
        return {
            "id": str(m.id),
            "rule_id": str(m.rule_id),
            "proposal_status": "created" if m.proposal_created else "pending",
            "proposal_id": str(m.proposal_id) if m.proposal_id else None,
            "user_id": str(m.user_id),
        }

    @staticmethod
    async def mark_proposal_created(
        session: AsyncSession, user_id: uuid.UUID, match_id: str | uuid.UUID,
        proposal_id: str | uuid.UUID,
    ) -> None:
        m = await SmsMatchRepository.get_row(session, user_id, match_id)
        if m is None:
            raise ValidationAppError("SMS match not found.")
        m.proposal_created = True
        m.proposal_id = _uid(proposal_id, "proposal_id")
        await session.flush()


class SmsFeedbackRepository:
    @staticmethod
    async def insert(session: AsyncSession, user_id: uuid.UUID, feedback_data: dict) -> None:
        feedback = SmsExtractionFeedback(
            id=_uid(feedback_data["id"], "id"),
            user_id=_uid(user_id, "user_id"),
            match_id=_uid(feedback_data["match_id"], "match_id"),
            feedback_type=feedback_data["feedback_type"],
            feedback_note=feedback_data.get("feedback_note"),
            created_at=datetime.fromtimestamp(
                feedback_data["created_at_epoch_ms"] / 1000, tz=timezone.utc
            ),
        )
        session.add(feedback)
        await session.flush()
