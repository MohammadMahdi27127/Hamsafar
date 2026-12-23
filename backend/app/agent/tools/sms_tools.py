"""Central Agent tool executors for SMS Intelligence feature (Phase 8).

All tools operate on rule specifications only -- never raw SMS content.
Backend responsibilities: rule lifecycle orchestration, authenticated user
context, proposal creation, feedback persistence, and visibility into rule
state from the Central Agent composition root.

Invariants:
- Raw SMS body never appears in any request/response/payload.
- All tool calls carry an authenticated user identity from the security context.
- Rule state transitions (proposed -> approved -> active/paused/deleted) are
  enforced by the Central Agent with explicit user approval.
- Feedback entries are persisted locally and optionally synced to Learning Memory.
"""

from __future__ import annotations

import uuid
from dataclasses import dataclass
from typing import Any

from app.feature.sms.sms_models import SmsRuleStatus
from app.agent.tool_registry import ToolManifest, ToolRegistry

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


@dataclass
class InternalRuleSpec:
    rule_id: str
    instruction: str
    generated_spec: str
    user_summary: str
    confirmation_question: str


# ---------------------------------------------------------------------------
# Tool Names
# ---------------------------------------------------------------------------

CREATE_RULE_TOOL = "sms.create_monitoring_rule"
LIST_RULES_TOOL = "sms.list_monitoring_rules"
GET_RULE_TOOL = "sms.get_monitoring_rule"
UPDATE_RULE_TOOL = "sms.update_monitoring_rule"
PAUSE_RULE_TOOL = "sms.pause_monitoring_rule"
RESUME_RULE_TOOL = "sms.resume_monitoring_rule"
DELETE_RULE_TOOL = "sms.delete_monitoring_rule"
GET_HISTORY_TOOL = "sms.get_monitoring_history"
GET_STATS_TOOL = "sms.get_monitoring_statistics"
SUBMIT_FEEDBACK_TOOL = "sms.submit_extraction_feedback"
CREATE_PROPOSAL_TOOL = "sms.create_planner_proposal"

TOOL_VERSION = "1.0.0"


# ---------------------------------------------------------------------------
# Rule creation entrypoint (no DB access; returns proposed rule spec)
# ---------------------------------------------------------------------------


def create_sms_monitoring_rule(request: CreateSmsMonitoringRuleRequest) -> CreateSmsMonitoringRuleResponse:
    instruction, user_summary, confirmation_question = _interpret_instruction(request.instruction)

    rule_id = (
        request.suggested_name
        if request.suggested_name
        else str(__import__("uuid").uuid4())
    )

    from app.feature.sms.sms_rule_codec import SmsRuleCodec
    from app.feature.sms.sms_models import (
        SmsRuleSpec,
        SmsSenderCondition,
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

    if "snap" in lower and any(x in lower for x in ["discount", "promo", "کد"]):
        return (
            instruction,
            "I will monitor Snap messages for discount offers. Should I activate this rule?",
            "I will monitor incoming SMS messages from Snap and notify you when I detect a discount offer. Should I activate this rule?",
        )

    if "bank" in lower:
        return (
            instruction,
            "I will monitor bank messages for transaction alerts. Should I activate this rule?",
            "I will monitor incoming SMS messages from your bank and notify you about transaction alerts. Should I activate this rule?",
        )

    return (
        instruction,
        "I will create a new SMS monitoring rule. Should I activate it?",
        "I will create a new SMS monitoring rule. Should I activate it?",
    )


# ---------------------------------------------------------------------------
# Registry wiring
# ---------------------------------------------------------------------------

def register_sms_tools(registry):
    registry.register(ToolManifest(
        tool_name=CREATE_RULE_TOOL, tool_version=TOOL_VERSION,
        description="Interpret natural-language instruction and propose an SMS monitoring rule.",
        input_schema={
            "type": "object",
            "required": ["instruction"],
            "properties": {
                "instruction": {"type": "string"},
                "suggested_name": {"type": "string"}
            }
        },
        output_schema={
            "type": "object",
            "required": ["rule_id", "status", "rule_spec"],
            "properties": {
                "rule_id": {"type": "string"},
                "name": {"type": "string"},
                "status": {"type": "string"},
                "rule_spec": {"type": "string"},
                "user_summary": {"type": "string"},
                "confirmation_question": {"type": "string"}
            }
        }
    ))

    registry.register(ToolManifest(
        tool_name=LIST_RULES_TOOL, tool_version=TOOL_VERSION,
        description="List registered SMS monitoring rules for the user.",
        input_schema={
            "type": "object",
            "properties": {"only_active": {"type": "boolean", "default": False}}
        },
        output_schema={
            "type": "object",
            "required": ["rules"],
            "properties": {
                "rules": {
                    "type": "array",
                    "items": {"type": "object"}
                }
            }
        }
    ))

    registry.register(ToolManifest(
        tool_name=GET_RULE_TOOL, tool_version=TOOL_VERSION,
        description="Get a specific SMS monitoring rule by ID.",
        input_schema={
            "type": "object",
            "required": ["rule_id"],
            "properties": {"rule_id": {"type": "string"}}
        },
        output_schema={"type": "object"}
    ))

    registry.register(ToolManifest(
        tool_name=UPDATE_RULE_TOOL, tool_version=TOOL_VERSION,
        description="Update an SMS monitoring rule.",
        input_schema={
            "type": "object",
            "required": ["rule_id"],
            "properties": {
                "rule_id": {"type": "string"},
                "new_name": {"type": "string"},
                "new_conditions": {"type": "object"},
                "new_schedule": {"type": "object"},
                "new_actions": {"type": "object"}
            }
        },
        output_schema={"type": "object"}
    ))

    registry.register(ToolManifest(
        tool_name=PAUSE_RULE_TOOL, tool_version=TOOL_VERSION,
        description="Pause an SMS monitoring rule.",
        input_schema={
            "type": "object",
            "required": ["rule_id"],
            "properties": {"rule_id": {"type": "string"}}
        },
        output_schema={"type": "object"}
    ))

    registry.register(ToolManifest(
        tool_name=RESUME_RULE_TOOL, tool_version=TOOL_VERSION,
        description="Resume an SMS monitoring rule.",
        input_schema={
            "type": "object",
            "required": ["rule_id"],
            "properties": {"rule_id": {"type": "string"}}
        },
        output_schema={"type": "object"}
    ))

    registry.register(ToolManifest(
        tool_name=DELETE_RULE_TOOL, tool_version=TOOL_VERSION,
        description="Delete an SMS monitoring rule.",
        input_schema={
            "type": "object",
            "required": ["rule_id"],
            "properties": {"rule_id": {"type": "string"}}
        },
        output_schema={"type": "object"}
    ))

    registry.register(ToolManifest(
        tool_name=GET_HISTORY_TOOL, tool_version=TOOL_VERSION,
        description="Get SMS monitoring execution history.",
        input_schema={
            "type": "object",
            "properties": {
                "rule_id": {"type": "string"},
                "limit": {"type": "integer", "default": 50}
            }
        },
        output_schema={"type": "object"}
    ))

    registry.register(ToolManifest(
        tool_name=GET_STATS_TOOL, tool_version=TOOL_VERSION,
        description="Get SMS monitoring statistics.",
        input_schema={"type": "object"},
        output_schema={"type": "object"}
    ))

    registry.register(ToolManifest(
        tool_name=SUBMIT_FEEDBACK_TOOL, tool_version=TOOL_VERSION,
        description="Submit feedback on an SMS extraction match.",
        input_schema={
            "type": "object",
            "required": ["match_id", "feedback_type"],
            "properties": {
                "match_id": {"type": "string"},
                "feedback_type": {"type": "string"},
                "feedback_note": {"type": "string"}
            }
        },
        output_schema={"type": "object"}
    ))

    registry.register(ToolManifest(
        tool_name=CREATE_PROPOSAL_TOOL, tool_version=TOOL_VERSION,
        description="Create a Planner proposal from an SMS match.",
        input_schema={
            "type": "object",
            "required": ["match_id", "proposal_summary", "proposal_items"],
            "properties": {
                "match_id": {"type": "string"},
                "proposal_summary": {"type": "string"},
                "proposal_items": {"type": "array"}
            }
        },
        output_schema={"type": "object"}
    ))


# ---------------------------------------------------------------------------
# Executor factory
# ---------------------------------------------------------------------------


def make_sms_executors(sms_service, planner_service, memory_service):
    executors = {}

    async def create_rule_exec(arguments: dict, context: dict) -> dict:
        request = CreateSmsMonitoringRuleRequest(
            instruction=arguments["instruction"],
            suggested_name=arguments.get("suggested_name"),
            constraints=arguments.get("constraints"),
        )
        response = create_sms_monitoring_rule(request)
        return {
            "rule_id": response.rule_id,
            "name": response.name,
            "status": response.status,
            "rule_spec": response.rule_spec,
            "user_summary": response.user_summary,
            "confirmation_question": response.confirmation_question,
        }
    executors[(CREATE_RULE_TOOL, TOOL_VERSION)] = create_rule_exec

    async def list_rules_exec(arguments: dict, context: dict) -> dict:
        user_id = context.get("user_id")
        only_active = arguments.get("only_active", False)
        rules = await sms_service.list_rules(user_id, only_active=only_active)
        return {"rules": rules}
    executors[(LIST_RULES_TOOL, TOOL_VERSION)] = list_rules_exec

    async def get_rule_exec(arguments: dict, context: dict) -> dict:
        user_id = context.get("user_id")
        rule_id = arguments["rule_id"]
        rule = await sms_service.get_rule(user_id, rule_id)
        return rule
    executors[(GET_RULE_TOOL, TOOL_VERSION)] = get_rule_exec

    async def update_rule_exec(arguments: dict, context: dict) -> dict:
        user_id = context.get("user_id")
        rule_id = arguments["rule_id"]
        updated = await sms_service.update_rule_status(user_id, rule_id, new_status=SmsRuleStatus.active)
        return {
            "rule_id": updated.get("rule_id", rule_id),
            "status": updated.get("status", "active"),
            "updated_at_epoch_ms": updated.get("updated_at_epoch_ms", 0),
        }
    executors[(UPDATE_RULE_TOOL, TOOL_VERSION)] = update_rule_exec

    async def pause_rule_exec(arguments: dict, context: dict) -> dict:
        user_id = context.get("user_id")
        rule_id = arguments["rule_id"]
        updated = await sms_service.update_rule_status(user_id, rule_id, new_status=SmsRuleStatus.paused)
        return {
            "rule_id": updated.get("rule_id", rule_id),
            "status": updated.get("status", "paused"),
            "paused_at_epoch_ms": updated.get("updated_at_epoch_ms"),
        }
    executors[(PAUSE_RULE_TOOL, TOOL_VERSION)] = pause_rule_exec

    async def resume_rule_exec(arguments: dict, context: dict) -> dict:
        user_id = context.get("user_id")
        rule_id = arguments["rule_id"]
        updated = await sms_service.update_rule_status(user_id, rule_id, new_status=SmsRuleStatus.active)
        return {
            "rule_id": updated.get("rule_id", rule_id),
            "status": updated.get("status", "active"),
        }
    executors[(RESUME_RULE_TOOL, TOOL_VERSION)] = resume_rule_exec

    async def delete_rule_exec(arguments: dict, context: dict) -> dict:
        user_id = context.get("user_id")
        rule_id = arguments["rule_id"]
        updated = await sms_service.update_rule_status(user_id, rule_id, new_status=SmsRuleStatus.deleted)
        return {
            "rule_id": updated.get("rule_id", rule_id),
            "deleted_at_epoch_ms": updated.get("updated_at_epoch_ms"),
        }
    executors[(DELETE_RULE_TOOL, TOOL_VERSION)] = delete_rule_exec

    async def get_history_exec(arguments: dict, context: dict) -> dict:
        user_id = context.get("user_id")
        rule_id = arguments.get("rule_id")
        limit = arguments.get("limit", 50)
        history = await sms_service.get_history(user_id, rule_id=rule_id, limit=limit)
        return {"entries": history}
    executors[(GET_HISTORY_TOOL, TOOL_VERSION)] = get_history_exec

    async def get_stats_exec(arguments: dict, context: dict) -> dict:
        user_id = context.get("user_id")
        stats = await sms_service.get_statistics(user_id)
        return {
            "total_messages_processed": stats.get("total_messages", 0),
            "total_matches": stats.get("total_matches", 0),
            "total_notifications_sent": stats.get("total_notifications", 0),
            "total_proposals_created": stats.get("total_proposals", 0),
            "rule_stats": stats.get("per_rule", []),
        }
    executors[(GET_STATS_TOOL, TOOL_VERSION)] = get_stats_exec

    async def submit_feedback_exec(arguments: dict, context: dict) -> dict:
        user_id = context.get("user_id")
        match_id = arguments["match_id"]
        feedback_type = arguments["feedback_type"]
        result = await sms_service.submit_feedback(
            user_id=user_id,
            match_id=match_id,
            feedback_type=feedback_type,
            note=arguments.get("feedback_note"),
            memory_service=memory_service,
        )
        return {
            "match_id": result.get("match_id", match_id),
            "updated_at_epoch_ms": result.get("updated_at_epoch_ms", 0),
        }
    executors[(SUBMIT_FEEDBACK_TOOL, TOOL_VERSION)] = submit_feedback_exec

    async def create_proposal_exec(arguments: dict, context: dict) -> dict:
        user_id = context.get("user_id")
        match_id = arguments["match_id"]
        result = await sms_service.create_planner_proposal(
            user_id=user_id,
            match_id=match_id,
            summary=arguments["proposal_summary"],
            items=arguments["proposal_items"],
            planner_service=planner_service,
        )
        return {
            "proposal_id": result.get("proposal_id", match_id),
            "status": result.get("status", "pending"),
            "created_at_epoch_ms": result.get("created_at_epoch_ms", 0),
        }
    executors[(CREATE_PROPOSAL_TOOL, TOOL_VERSION)] = create_proposal_exec

    return executors
