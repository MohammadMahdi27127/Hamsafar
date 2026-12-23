from __future__ import annotations

import uuid
import time
from datetime import datetime, timezone
from typing import Any, List, Optional, Tuple

from sqlalchemy.ext.asyncio import AsyncSession

from app.feature.sms.sms_repository import (
    SmsRuleRepository,
    SmsHistoryRepository,
    SmsStatisticsRepository,
    SmsMatchRepository,
    SmsFeedbackRepository
)
from app.feature.sms.sms_models import SmsRuleSpec, SmsSenderCondition, SmsRuleStatus
from app.feature.sms.sms_rule_codec import SmsRuleCodec
from app.core.errors import ValidationAppError, NotFoundAppError


class SmsService:
    def __init__(self, session_factory):
        self._factory = session_factory

    async def create_monitoring_rule(
        self, user_id: uuid.UUID, instruction: str, suggested_name: str | None = None
    ) -> dict:
        summary, confirmation = self._interpret_instruction(instruction)
        rule_id = str(uuid.uuid4())
        
        spec = SmsRuleSpec(
            rule_id=rule_id,
            name=suggested_name or "New SMS Rule",
            status=SmsRuleStatus.proposed,
            sender_condition=SmsSenderCondition(value=""),
            content_conditions=[],
        )
        spec_json = SmsRuleCodec.encode(spec)
        
        async with self._factory() as session:
            await SmsRuleRepository.upsert(session, user_id, {
                "rule_id": rule_id,
                "name": spec.name,
                "status": "proposed",
                "spec_json": spec_json,
                "version": 1
            })
            await session.commit()
            
        return {
            "rule_id": rule_id,
            "name": spec.name,
            "status": "proposed",
            "rule_spec": spec_json,
            "user_summary": summary,
            "confirmation_question": confirmation,
        }

    def _interpret_instruction(self, instruction: str) -> Tuple[str, str]:
        lower = instruction.lower()
        if "snap" in lower and any(x in lower for x in ["discount", "promo", "کد"]):
            return (
                "I will monitor Snap messages for discount offers. Should I activate this rule?",
                "I will monitor incoming SMS messages from Snap and notify you when I detect a discount offer. Should I activate this rule?",
            )
        if "bank" in lower:
            return (
                "I will monitor bank messages for transaction alerts. Should I activate this rule?",
                "I will monitor incoming SMS messages from your bank and notify you about transaction alerts. Should I activate this rule?",
            )
        return (
            "I will create a new SMS monitoring rule. Should I activate it?",
            "I will create a new SMS monitoring rule. Should I activate it?",
        )

    async def list_rules(self, user_id: uuid.UUID, only_active: bool = False) -> List[dict]:
        async with self._factory() as session:
            return await SmsRuleRepository.list_for_user(session, user_id, only_active)

    async def get_rule(self, user_id: uuid.UUID, rule_id: str) -> dict:
        async with self._factory() as session:
            rule = await SmsRuleRepository.get_by_id(session, user_id, rule_id)
            if not rule:
                raise NotFoundAppError("SMS rule not found")
            return rule

    async def update_rule_status(self, user_id: uuid.UUID, rule_id: str, new_status: SmsRuleStatus) -> dict:
        async with self._factory() as session:
            rule = await SmsRuleRepository.get_by_id(session, user_id, rule_id)
            if not rule:
                raise NotFoundAppError("SMS rule not found")
            
            rule["status"] = new_status.value
            rule["updated_at_epoch_ms"] = int(time.time() * 1000)
            await SmsRuleRepository.upsert(session, user_id, rule)
            await session.commit()
            return rule

    async def get_history(self, user_id: uuid.UUID, rule_id: str | None = None, limit: int = 50) -> List[Any]:
        async with self._factory() as session:
            return await SmsHistoryRepository.list(session, user_id, rule_id, limit)

    async def get_statistics(self, user_id: uuid.UUID) -> dict:
        async with self._factory() as session:
            return await SmsStatisticsRepository.get(session, user_id)

    async def submit_feedback(self, user_id: uuid.UUID, match_id: str, feedback_type: str, note: str | None = None, memory_service=None) -> dict:
        async with self._factory() as session:
            feedback_id = str(uuid.uuid4())
            await SmsFeedbackRepository.insert(session, user_id, {
                "id": feedback_id,
                "match_id": match_id,
                "feedback_type": feedback_type,
                "feedback_note": note,
                "created_at_epoch_ms": int(time.time() * 1000)
            })
            
            if memory_service and feedback_type in ["wrong_sender", "wrong_classification", "useful"]:
                content = f"SMS Intelligence Feedback: match {match_id} was {feedback_type}."
                if note:
                    content += f" Note: {note}"
                
                await memory_service.create_item(
                    user_id=user_id,
                    memory_type="learning",
                    content=content,
                    source_type="tool_result",
                    activation_mode="explicit",
                    confirmation_status="confirmed",
                    sensitivity_level="normal",
                    confidence=1.0,
                    structured_value={
                        "match_id": match_id,
                        "feedback_type": feedback_type,
                        "feature": "sms_intelligence"
                    }
                )

            await session.commit()
            return {"match_id": match_id, "updated_at_epoch_ms": int(time.time() * 1000)}

    async def create_planner_proposal(
        self, user_id: uuid.UUID, match_id: str, summary: str, items: List[dict], planner_service
    ) -> dict:
        async with self._factory() as session:
            match_entity = await SmsMatchRepository.get_by_id(session, user_id, match_id)
            if not match_entity:
                raise NotFoundAppError("SMS match not found")
            
            if match_entity["proposal_status"] != "pending":
                raise ValidationAppError(f"Match already has a proposal in state: {match_entity['proposal_status']}")
            
            # Create the actual planner proposal
            planner_result = await planner_service.create_proposal(
                user_id=user_id,
                summary=summary,
                items=items,
                status="pending_approval"
            )
            
            match_entity["proposal_status"] = "created"
            await SmsMatchRepository.upsert(session, user_id, match_entity)
            await session.commit()
            
            return {
                "proposal_id": planner_result["id"],
                "status": planner_result["status"],
                "created_at_epoch_ms": int(time.time() * 1000)
            }
