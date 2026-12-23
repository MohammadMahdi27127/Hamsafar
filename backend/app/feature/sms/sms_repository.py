from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Any, List, Optional

from sqlalchemy import select, update, func
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.sms import SmsMonitoringRule, SmsMonitoringHistory, SmsExtractionFeedback
from app.feature.sms.sms_models import SmsRuleStatus


def _uid(value: str | uuid.UUID) -> uuid.UUID:
    return value if isinstance(value, uuid.UUID) else uuid.UUID(str(value))


class SmsRuleRepository:
    @staticmethod
    async def list_for_user(session: AsyncSession, user_id: uuid.UUID, only_active: bool = False) -> List[dict]:
        stmt = select(SmsMonitoringRule).where(SmsMonitoringRule.user_id == _uid(user_id))
        if only_active:
            stmt = stmt.where(SmsMonitoringRule.status == SmsRuleStatus.active)
        
        result = await session.execute(stmt.order_by(SmsMonitoringRule.created_at.desc()))
        rules = result.scalars().all()
        return [
            {
                "rule_id": str(r.id),
                "name": r.name,
                "status": r.status.value,
                "created_at_epoch_ms": int(r.created_at.timestamp() * 1000),
                "last_execution_epoch_ms": int(r.last_execution_at.timestamp() * 1000) if r.last_execution_at else None,
                "match_count": r.match_count,
                "spec_json": r.spec_json
            }
            for r in rules
        ]

    @staticmethod
    async def get_by_id(session: AsyncSession, user_id: uuid.UUID, rule_id: str) -> Optional[dict]:
        stmt = select(SmsMonitoringRule).where(
            SmsMonitoringRule.id == _uid(rule_id),
            SmsMonitoringRule.user_id == _uid(user_id)
        )
        result = await session.execute(stmt)
        r = result.scalar_one_or_none()
        if not r:
            return None
        return {
            "rule_id": str(r.id),
            "name": r.name,
            "status": r.status.value,
            "spec_json": r.spec_json,
            "version": r.version,
            "updated_at_epoch_ms": int(r.updated_at.timestamp() * 1000)
        }

    @staticmethod
    async def upsert(session: AsyncSession, user_id: uuid.UUID, rule_data: dict) -> None:
        rule_id = _uid(rule_data["rule_id"])
        stmt = select(SmsMonitoringRule).where(
            SmsMonitoringRule.id == rule_id,
            SmsMonitoringRule.user_id == _uid(user_id)
        )
        result = await session.execute(stmt)
        rule = result.scalar_one_or_none()
        
        if rule:
            rule.name = rule_data.get("name", rule.name)
            rule.status = SmsRuleStatus(rule_data.get("status", rule.status.value))
            rule.spec_json = rule_data.get("spec_json", rule.spec_json)
            rule.version = rule_data.get("version", rule.version)
            await session.flush()
        else:
            rule = SmsMonitoringRule(
                id=rule_id,
                user_id=_uid(user_id),
                name=rule_data["name"],
                status=SmsRuleStatus(rule_data.get("status", "proposed")),
                spec_json=rule_data["spec_json"],
                version=rule_data.get("version", 1)
            )
            session.add(rule)
            await session.flush()


class SmsHistoryRepository:
    @staticmethod
    async def list(session: AsyncSession, user_id: uuid.UUID, rule_id: Optional[str] = None, limit: int = 50) -> List[Any]:
        stmt = select(SmsMonitoringHistory).where(SmsMonitoringHistory.user_id == _uid(user_id))
        if rule_id:
            stmt = stmt.where(SmsMonitoringHistory.rule_id == _uid(rule_id))
        
        result = await session.execute(stmt.order_by(SmsMonitoringHistory.received_at.desc()).limit(limit))
        entries = result.scalars().all()
        return entries


class SmsStatisticsRepository:
    @staticmethod
    async def get(session: AsyncSession, user_id: uuid.UUID) -> dict:
        total_stmt = select(
            func.count(SmsMonitoringHistory.id),
            func.sum(func.cast(SmsMonitoringHistory.outcome == 'matched', func.Integer)),
            func.sum(func.cast(SmsMonitoringHistory.notification_sent, func.Integer)),
            func.sum(func.cast(SmsMonitoringHistory.proposal_created, func.Integer))
        ).where(SmsMonitoringHistory.user_id == _uid(user_id))
        
        total_res = await session.execute(total_stmt)
        total_messages, total_matches, total_notifications, total_proposals = total_res.one()
        
        per_rule_stmt = select(
            SmsMonitoringRule.id,
            SmsMonitoringRule.name,
            func.count(SmsMonitoringHistory.id),
            func.sum(func.cast(SmsMonitoringHistory.outcome == 'matched', func.Integer)),
            func.sum(func.cast(SmsMonitoringHistory.notification_sent, func.Integer)),
            func.sum(func.cast(SmsMonitoringHistory.proposal_created, func.Integer)),
            func.max(SmsMonitoringHistory.matched_at)
        ).join(SmsMonitoringHistory, SmsMonitoringRule.id == SmsMonitoringHistory.rule_id, isouter=True) \
         .where(SmsMonitoringRule.user_id == _uid(user_id)) \
         .group_by(SmsMonitoringRule.id, SmsMonitoringRule.name)
        
        per_rule_res = await session.execute(per_rule_stmt)
        per_rule = [
            {
                "rule_id": str(r[0]),
                "rule_name": r[1],
                "messages_processed": r[2] or 0,
                "matches": r[3] or 0,
                "notifications_sent": r[4] or 0,
                "proposals_created": r[5] or 0,
                "last_match_epoch_ms": int(r[6].timestamp() * 1000) if r[6] else None
            }
            for r in per_rule_res.all()
        ]
        
        return {
            "total_messages": total_messages or 0,
            "total_matches": total_matches or 0,
            "total_notifications": total_notifications or 0,
            "total_proposals": total_proposals or 0,
            "per_rule": per_rule
        }


class SmsMatchRepository:
    @staticmethod
    async def get_by_id(session: AsyncSession, user_id: uuid.UUID, match_id: str) -> Optional[dict]:
        stmt = select(SmsMonitoringHistory).where(
            SmsMonitoringHistory.id == _uid(match_id),
            SmsMonitoringHistory.user_id == _uid(user_id)
        )
        result = await session.execute(stmt)
        m = result.scalar_one_or_none()
        if not m:
            return None
        return {
            "id": str(m.id),
            "proposal_status": "created" if m.proposal_created else "pending",
            "user_id": str(m.user_id)
        }

    @staticmethod
    async def upsert(session: AsyncSession, user_id: uuid.UUID, match_data: dict) -> None:
        match_id = _uid(match_data["id"])
        stmt = select(SmsMonitoringHistory).where(
            SmsMonitoringHistory.id == match_id,
            SmsMonitoringHistory.user_id == _uid(user_id)
        )
        result = await session.execute(stmt)
        m = result.scalar_one_or_none()
        if m:
            if match_data.get("proposal_status") == "created":
                m.proposal_created = True
            await session.flush()


class SmsFeedbackRepository:
    @staticmethod
    async def insert(session: AsyncSession, user_id: uuid.UUID, feedback_data: dict) -> None:
        feedback = SmsExtractionFeedback(
            id=_uid(feedback_data["id"]),
            user_id=_uid(user_id),
            match_id=_uid(feedback_data["match_id"]),
            feedback_type=feedback_data["feedback_type"],
            feedback_note=feedback_data.get("feedback_note"),
            created_at=datetime.fromtimestamp(feedback_data["created_at_epoch_ms"] / 1000, tz=timezone.utc)
        )
        session.add(feedback)
        await session.flush()
