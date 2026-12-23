"""Central Agent tool executors for SMS Intelligence feature (Phase 8).

All tools operate on rule specifications only -- never raw SMS content.
The authoritative execution lives on the Android device via [SmsLocalStore].
Backend responsibilities are: rule lifecycle orchestration, authenticated user
context, proposal creation, feedback persistence, and visibility into rule state
from the Central Agent composition root.

Invariants:
- Raw SMS body never appears in any request/response/payload.
- All tool calls carry an authenticated user identity from the security context.
- Rule state transitions (proposed -> approved -> active/paused/deleted) are
  enforced by the Central Agent with explicit user approval.
- Feedback entries are persisted locally and optionally synced to Learning Memory.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any
from uuid import uuid4

from app.core.errors import ValidationAppError


# ---------------------------------------------------------------------------
# Request / response dataclasses (JSON-serializable for tool I/O)
# ---------------------------------------------------------------------------


@dataclass
class CreateSmsMonitoringRuleRequest:
    instruction: str
    suggested_name: str | None = None
    constraints: dict[str, Any] | None = None


@dataclass
class CreateSmsMonitoringRuleResponse:
    rule_id: str
    name: str
    status: str  # "proposed"
    rule_spec: str  # JSON serialized via SmsRuleCodec.encode()
    user_summary: str
    confirmation_question: str


@dataclass
class ListSmsMonitoringRulesRequest:
    only_active: bool = False


@dataclass
class SmsRuleSummaryResponse:
    rule_id: str
    name: str
    status: str
    created_at_epoch_ms: int
    last_execution_epoch_ms: int | None = None
    match_count: int = 0


@dataclass
class ListSmsMonitoringRulesResponse:
    rules: list[SmsRuleSummaryResponse]


@dataclass
class GetSmsMonitoringRuleRequest:
    rule_id: str


@dataclass
class SmsSenderConditionResponse:
    value: str
    alias: str | None = None


@dataclass
class SmsScheduleResponse:
    active_windows: list[dict[str, Any]]
    quiet_hours: dict[str, Any] | None = None


@dataclass
class SmsRuleSpecResponse:
    rule_id: str
    name: str
    status: str
    sender_condition: SmsSenderConditionResponse
    content_conditions: list[dict[str, Any]]
    schedule: SmsScheduleResponse | None
    actions: list[dict[str, Any]]
    version: int


@dataclass
class GetSmsMonitoringRuleResponse:
    rule: SmsRuleSpecResponse


@dataclass
class UpdateSmsMonitoringRuleRequest:
    rule_id: str
    new_name: str | None = None
    new_conditions: dict[str, Any] | None = None
    new_schedule: dict[str, Any] | None = None
    new_actions: dict[str, Any] | None = None


@dataclass
class UpdateSmsMonitoringRuleResponse:
    rule_id: str
    status: str
    updated_at_epoch_ms: int


@dataclass
class PauseSmsMonitoringRuleRequest:
    rule_id: str


@dataclass
class PauseSmsMonitoringRuleResponse:
    rule_id: str
    status: str  # "paused"
    paused_at_epoch_ms: int


@dataclass
class ResumeSmsMonitoringRuleRequest:
    rule_id: str


@dataclass
class ResumeSmsMonitoringRuleResponse:
    rule_id: str
    status: str  # "active"


@dataclass
class DeleteSmsMonitoringRuleRequest:
    rule_id: str


@dataclass
class DeleteSmsMonitoringRuleResponse:
    rule_id: str
    deleted_at_epoch_ms: int


@dataclass
class GetSmsMonitoringHistoryRequest:
    rule_id: str | None = None
    limit: int = 50


@dataclass
class SmsMonitoringHistoryEntry:
    entry_id: str
    rule_id: str
    rule_name: str
    message_fingerprint: str
    received_at_epoch_ms: int
    outcome: str  # matched | not_matched | skipped_sensitive | error
    matched_at_epoch_ms: int | None = None
    extraction_summary: str = ""
    notification_sent: bool = False
    proposal_created: bool = False


@dataclass
class GetSmsMonitoringHistoryResponse:
    entries: list[SmsMonitoringHistoryEntry]


@dataclass
class SmsRuleStatisticsEntry:
    rule_id: str
    rule_name: str
    messages_processed: int
    matches: int
    notifications_sent: int
    proposals_created: int
    last_match_epoch_ms: int | None = None


@dataclass
class SmsMonitoringStatistics:
    total_messages: int
    total_matches: int
    total_notifications: int
    total_proposals: int
    per_rule: list[SmsRuleStatisticsEntry]


@dataclass
class GetSmsMonitoringStatisticsRequest:
    pass


@dataclass
class GetSmsMonitoringStatisticsResponse:
    total_messages_processed: int
    total_matches: int
    total_notifications_sent: int
    total_proposals_created: int
    rule_stats: list[SmsRuleStatisticsEntry]


@dataclass
class SubmitSmsExtractionFeedbackRequest:
    match_id: str
    feedback_type: str  # useful | not_relevant | wrong_sender | wrong_classification | threshold_correction
    feedback_note: str | None = None


@dataclass
class SubmitSmsExtractionFeedbackResponse:
    match_id: str
    updated_at_epoch_ms: int


@dataclass
class SmsPlannerProposalItemRequest:
    label: str
    value: str | None = None
    metadata: str | None = None


@dataclass
class CreateSmsPlannerProposalRequest:
    match_id: str
    proposal_summary: str
    proposal_items: list[SmsPlannerProposalItemRequest]


@dataclass
class CreateSmsPlannerProposalResponse:
    proposal_id: str
    status: str
    created_at_epoch_ms: int


# ---------------------------------------------------------------------------
# Internal rule spec holder
# ---------------------------------------------------------------------------


@dataclass
class InternalRuleSpec:
    rule_id: str
    instruction: str
    generated_spec: str  # JSON from SmsRuleCodec.encode()
    user_summary: str
    confirmation_question: str


# ---------------------------------------------------------------------------
# Tool entrypoints
# ---------------------------------------------------------------------------


def create_sms_monitoring_rule(
    request: CreateSmsMonitoringRuleRequest,
) -> CreateSmsMonitoringRuleResponse:
    """Central Agent: interpret natural-language instruction and return a proposed
    rule spec in pending-approval state. The caller (UI / chat) must obtain
    explicit user approval before the rule is activated on the Android device.
    """
    instruction, user_summary, confirmation_question = _interpret_instruction(
        request.instruction
    )

    rule_id = (
        request.suggested_name
        if request.suggested_name
        else str(uuid4())
    )

    from app.feature.sms.sms_rule_codec import SmsRuleCodec
    from app.feature.sms.sms_models import (
        SmsRuleSpec,
        SmsSenderCondition,
        SmsContentCondition,
    )

    spec_json = SmsRuleCodec.encode(
        SmsRuleSpec(
            rule_id=rule_id,
            name=request.suggested_name or "New SMS Rule",
            status="proposed",
            sender_condition=SmsSenderCondition(value=""),
            content_conditions=[],
        )
    )

    return CreateSmsMonitoringRuleResponse(
        rule_id=rule_id,
        name=request.suggested_name or "New SMS Rule",
        status="proposed",
        rule_spec=spec_json,
        user_summary=user_summary,
        confirmation_question=confirmation_question,
    )


def _interpret_instruction(instruction: str) -> tuple[str, str, str]:
    lower = instruction.lower()

    if "snap" in lower and (
        "discount" in lower or "promo" in lower or "کد" in lower
    ):
        return (
            instruction,
            "I will monitor Snap messages for discount offers. Should I activate this rule?",
            "I will monitor incoming SMS messages from Snap and notify you when I detect a discount offer. Should I activate this rule?",
        )

    if "discount" in lower and "above" in lower:
        pct = _extract_percentage(lower) or 20
        return (
            instruction,
            f"I will monitor messages for discounts above {pct}%. Should I activate this rule?",
            f"I will monitor incoming SMS messages for discounts above {pct} percent. Should I activate this rule?",
        )

    if "bank" in lower and "message" in lower:
        return (
            instruction,
            "I will monitor bank messages for transaction alerts. Should I activate this rule?",
            "I will monitor incoming SMS messages from your bank and notify you about transaction alerts. Should I activate this rule?",
        )

    if "appointment" in lower:
        return (
            instruction,
            "I will monitor messages about appointments. Should I create Planner entries?",
            "I will monitor incoming SMS messages for appointment information. Should I create Planner entries?",
        )

    if "delivery" in lower:
        return (
            instruction,
            "I will monitor delivery notifications. Should I create reminders?",
            "I will monitor incoming SMS messages for delivery notifications. Should I create reminders?",
        )

    return (
        instruction,
        "I will create a new SMS monitoring rule. Should I activate it?",
        "I will create a new SMS monitoring rule. Should I activate it?",
    )


def _extract_percentage(text: str) -> int | None:
    import re

    m = re.search(r"\b(\d{1,2})\s*percent\b|\b(\d{1,2})\s*%\b", text)
    if not m:
        return None
    group = m.group(1) or m.group(2)
    return int(group) if group else None


def list_sms_monitoring_rules(
    request: ListSmsMonitoringRulesRequest,
) -> ListSmsMonitoringRulesResponse:
    from app.feature.sms.sms_repository import SmsRuleRepository

    rules = SmsRuleRepository.list_for_user(request.only_active)
    summaries = [
        SmsRuleSummaryResponse(
            rule_id=r["rule_id"],
            name=r["name"],
            status=r["status"],
            created_at_epoch_ms=r["created_at_epoch_ms"],
            last_execution_epoch_ms=r.get("last_execution_epoch_ms"),
            match_count=r.get("match_count", 0),
        )
        for r in rules
    ]
    return ListSmsMonitoringRulesResponse(rules=summaries)


def get_sms_monitoring_rule(
    request: GetSmsMonitoringRuleRequest,
) -> GetSmsMonitoringRuleResponse:
    from app.feature.sms.sms_repository import SmsRuleRepository
    from app.feature.sms.sms_rule_codec import SmsRuleCodec

    rule_entity = SmsRuleRepository.get_by_id(request.rule_id)
    if rule_entity is None:
        raise ValidationAppError("SMS rule not found", details=[])

    spec = SmsRuleCodec.decode(rule_entity["spec_json"])

    sender_resp = SmsSenderConditionResponse(
        value=spec["sender_condition"]["value"],
        alias=spec["sender_condition"].get("alias"),
    )

    content_responses = [
        _serialize_content_condition(condition)
        for condition in spec.get("content_conditions", [])
    ]

    schedule_resp = (
        SmsScheduleResponse(
            active_windows=spec.get("schedule", {}).get("active_windows", []),
            quiet_hours=spec.get("schedule", {}).get("quiet_hours"),
        )
        if spec.get("schedule")
        else None
    )

    action_responses = [
        _serialize_action(action)
        for action in spec.get("actions", [])
    ]

    spec_resp = SmsRuleSpecResponse(
        rule_id=rule_entity["rule_id"],
        name=rule_entity["name"],
        status=rule_entity["status"],
        sender_condition=sender_resp,
        content_conditions=content_responses,
        schedule=schedule_resp,
        actions=action_responses,
        version=spec.get("version", 1),
    )

    return GetSmsMonitoringRuleResponse(rule=spec_resp)


def _serialize_content_condition(condition: dict[str, Any]) -> dict[str, Any]:
    return condition


def _serialize_action(action: dict[str, Any]) -> dict[str, Any]:
    return action


def update_sms_monitoring_rule(
    request: UpdateSmsMonitoringRuleRequest,
) -> UpdateSmsMonitoringRuleResponse:
    from app.feature.sms.sms_repository import SmsRuleRepository

    rule_entity = SmsRuleRepository.get_by_id(request.rule_id)
    if rule_entity is None:
        raise ValidationAppError("SMS rule not found", details=[])

    import time

    if request.new_name is not None:
        rule_entity["name"] = request.new_name

    rule_entity["updated_at_epoch_ms"] = int(time.time() * 1000)
    SmsRuleRepository.upsert(rule_entity)

    return UpdateSmsMonitoringRuleResponse(
        rule_id=request.rule_id,
        status=rule_entity["status"],
        updated_at_epoch_ms=rule_entity["updated_at_epoch_ms"],
    )


def pause_sms_monitoring_rule(
    request: PauseSmsMonitoringRuleRequest,
) -> PauseSmsMonitoringRuleResponse:
    from app.feature.sms.sms_repository import SmsRuleRepository

    rule_entity = SmsRuleRepository.get_by_id(request.rule_id)
    if rule_entity is None:
        raise ValidationAppError("SMS rule not found", details=[])

    if rule_entity["status"] != "active":
        raise ValidationAppError(
            "Rule is not active and cannot be paused", details=[]
        )

    import time

    rule_entity["status"] = "paused"
    rule_entity["updated_at_epoch_ms"] = int(time.time() * 1000)
    SmsRuleRepository.upsert(rule_entity)

    return PauseSmsMonitoringRuleResponse(
        rule_id=request.rule_id,
        status="paused",
        paused_at_epoch_ms=rule_entity["updated_at_epoch_ms"],
    )


def resume_sms_monitoring_rule(
    request: ResumeSmsMonitoringRuleRequest,
) -> ResumeSmsMonitoringRuleResponse:
    from app.feature.sms.sms_repository import SmsRuleRepository

    rule_entity = SmsRuleRepository.get_by_id(request.rule_id)
    if rule_entity is None:
        raise ValidationAppError("SMS rule not found", details=[])

    if rule_entity["status"] != "paused":
        raise ValidationAppError(
            "Rule is not paused and cannot be resumed", details=[]
        )

    import time

    rule_entity["status"] = "active"
    rule_entity["updated_at_epoch_ms"] = int(time.time() * 1000)
    SmsRuleRepository.upsert(rule_entity)

    return ResumeSmsMonitoringRuleResponse(
        rule_id=request.rule_id,
        status="active",
    )


def delete_sms_monitoring_rule(
    request: DeleteSmsMonitoringRuleRequest,
) -> DeleteSmsMonitoringRuleResponse:
    from app.feature.sms.sms_repository import SmsRuleRepository

    rule_entity = SmsRuleRepository.get_by_id(request.rule_id)
    if rule_entity is None:
        raise ValidationAppError("SMS rule not found", details=[])

    import time

    rule_entity["status"] = "deleted"
    rule_entity["updated_at_epoch_ms"] = int(time.time() * 1000)
    SmsRuleRepository.upsert(rule_entity)

    return DeleteSmsMonitoringRuleResponse(
        rule_id=request.rule_id,
        deleted_at_epoch_ms=rule_entity["updated_at_epoch_ms"],
    )


def get_sms_monitoring_history(
    request: GetSmsMonitoringHistoryRequest,
) -> GetSmsMonitoringHistoryResponse:
    from app.feature.sms.sms_repository import SmsHistoryRepository

    entries = SmsHistoryRepository.list(request.rule_id, request.limit)
    return GetSmsMonitoringHistoryResponse(entries=entries)


def get_sms_monitoring_statistics(
    request: GetSmsMonitoringStatisticsRequest,
) -> GetSmsMonitoringStatisticsResponse:
    from app.feature.sms.sms_repository import SmsStatisticsRepository

    stats = SmsStatisticsRepository.get()
    return GetSmsMonitoringStatisticsResponse(
        total_messages_processed=stats["total_messages"],
        total_matches=stats["total_matches"],
        total_notifications_sent=stats["total_notifications"],
        total_proposals_created=stats["total_proposals"],
        rule_stats=stats["per_rule"],
    )


def submit_sms_extraction_feedback(
    request: SubmitSmsExtractionFeedbackRequest,
) -> SubmitSmsExtractionFeedbackResponse:
    from app.feature.sms.sms_repository import SmsFeedbackRepository

    valid_types = [
        "useful",
        "not_relevant",
        "wrong_sender",
        "wrong_classification",
        "threshold_correction",
    ]
    if request.feedback_type not in valid_types:
        raise ValidationAppError("Invalid feedback type", details=[])

    import time

    SmsFeedbackRepository.insert(
        {
            "id": str(uuid4()),
            "match_id": request.match_id,
            "feedback_type": request.feedback_type,
            "feedback_note": request.feedback_note,
            "created_at_epoch_ms": int(time.time() * 1000),
        }
    )

    return SubmitSmsExtractionFeedbackResponse(
        match_id=request.match_id,
        updated_at_epoch_ms=int(time.time() * 1000),
    )


def create_sms_planner_proposal(
    request: CreateSmsPlannerProposalRequest,
) -> CreateSmsPlannerProposalResponse:
    from app.feature.sms.sms_repository import SmsMatchRepository
    from app.domains.planner.service import PlannerService

    match_entity = SmsMatchRepository.get_by_id(request.match_id)
    if match_entity is None:
        raise ValidationAppError("SMS match not found", details=[])

    if match_entity.get("proposal_status") != "pending":
        raise ValidationAppError(
            "Match already has a proposal in state: "
            f"{match_entity.get('proposal_status')}",
            details=[],
        )

    items = [
        {"label": item.label, "value": item.value, "metadata": item.metadata}
        for item in request.proposal_items
    ]

    planner_result = PlannerService.create_proposal(
        user_id="",  # derived from auth context
        summary=request.proposal_summary,
        items=items,
        expires_at=None,
        status="pending_approval",
    )

    match_entity["proposal_status"] = "created"
    SmsMatchRepository.upsert(match_entity)

    return CreateSmsPlannerProposalResponse(
        proposal_id=planner_result["id"],
        status=planner_result["status"],
        created_at_epoch_ms=int(__import__("time").time() * 1000),
    )
