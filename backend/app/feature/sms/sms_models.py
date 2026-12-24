"""SMS Intelligence domain models (backend mirror of the Android spec).

The wire format produced by :class:`app.feature.sms.sms_rule_codec.SmsRuleCodec`
must match the Android ``SmsRuleCodec`` DTOs exactly (camelCase keys). Raw SMS
bodies, OTP codes, passwords and full message text are never part of any model
here.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum
from typing import Any, List, Optional


class SmsRuleStatus(str, Enum):
    proposed = "proposed"
    approved = "approved"
    active = "active"
    paused = "paused"
    failed = "failed"
    deleted = "deleted"


# Lifecycle transitions enforced on the backend. ``approved`` means the user
# approved the rule and a device installation command is pending; the backend
# must never move a rule to ``active`` before the device acknowledges the
# installation/update.
RULE_STATUS_TRANSITIONS: dict[SmsRuleStatus, frozenset[SmsRuleStatus]] = {
    SmsRuleStatus.proposed: frozenset({
        SmsRuleStatus.approved, SmsRuleStatus.failed, SmsRuleStatus.deleted,
    }),
    SmsRuleStatus.approved: frozenset({
        SmsRuleStatus.active, SmsRuleStatus.failed, SmsRuleStatus.deleted,
    }),
    SmsRuleStatus.active: frozenset({
        SmsRuleStatus.paused, SmsRuleStatus.failed, SmsRuleStatus.deleted,
    }),
    SmsRuleStatus.paused: frozenset({
        SmsRuleStatus.approved, SmsRuleStatus.failed, SmsRuleStatus.deleted,
    }),
    SmsRuleStatus.failed: frozenset({SmsRuleStatus.deleted}),
    SmsRuleStatus.deleted: frozenset(),
}


def can_transition_rule_status(current: SmsRuleStatus, target: SmsRuleStatus) -> bool:
    return target in RULE_STATUS_TRANSITIONS.get(current, frozenset())


class SmsSemanticIntent(str, Enum):
    discount = "discount"
    otp = "otp"
    appointment = "appointment"
    bank = "bank"
    delivery = "delivery"
    payment = "payment"
    promo = "promo"
    info = "info"
    notification = "notification"
    custom = "custom"
    booking = "booking"
    transaction = "transaction"
    deadline = "deadline"


class SmsConfidenceBucket(str, Enum):
    high = "high"
    medium = "medium"
    low = "low"
    uncertain = "uncertain"


class SmsCurrencyComparator(str, Enum):
    greater = "greater"
    less = "less"
    equal = "equal"


# Condition ``type`` values (Android SmsContentConditionDto.type).
CONDITION_TYPES = frozenset({
    "keyword",
    "semantic_intent",
    "minimum_discount",
    "maximum_discount",
    "expiration_window",
    "currency_threshold",
    "contains_url",
    "contains_promo_code",
})
ACTION_TYPES = frozenset({
    "notify_user",
    "create_planner_proposal",
    "create_reminder",
})


class SmsSpecError(ValueError):
    """Raised when a rule spec or condition payload is invalid."""


@dataclass
class SmsSenderCondition:
    value: str
    alias: Optional[str] = None

    def to_wire(self) -> dict:
        return {"value": self.value, "alias": self.alias}

    @classmethod
    def from_wire(cls, raw: Any) -> "SmsSenderCondition":
        if not isinstance(raw, dict):
            raise SmsSpecError("senderCondition must be an object")
        value = raw.get("value")
        if not isinstance(value, str) or not value.strip():
            raise SmsSpecError("senderCondition.value must be a non-blank string")
        alias = raw.get("alias")
        if alias is not None and not isinstance(alias, str):
            raise SmsSpecError("senderCondition.alias must be a string or null")
        return cls(value=value.strip(), alias=alias.strip() if alias else None)


@dataclass(frozen=True)
class SmsContentCondition:
    """One typed content condition (mirrors Android ``SmsContentCondition``)."""

    type: str
    value: Optional[str] = None
    is_normalized: Optional[bool] = None
    intent_type: Optional[str] = None
    confidence_threshold: Optional[float] = None
    percent: Optional[int] = None
    days: Optional[int] = None
    from_receipt: Optional[bool] = None
    amount: Optional[float] = None
    comparator: Optional[str] = None
    expected: Optional[bool] = None

    def to_wire(self) -> dict:
        out: dict[str, Any] = {"type": self.type}
        mapping = (
            ("value", self.value),
            ("isNormalized", self.is_normalized),
            ("intentType", self.intent_type),
            ("confidenceThreshold", self.confidence_threshold),
            ("percent", self.percent),
            ("days", self.days),
            ("fromReceipt", self.from_receipt),
            ("amount", self.amount),
            ("comparator", self.comparator),
            ("expected", self.expected),
        )
        for key, val in mapping:
            if val is not None:
                out[key] = val
        return out

    @classmethod
    def from_wire(cls, raw: Any) -> "SmsContentCondition":
        if not isinstance(raw, dict):
            raise SmsSpecError("content condition must be an object")
        allowed = {
            "type", "value", "isNormalized", "intentType", "confidenceThreshold",
            "percent", "days", "fromReceipt", "amount", "comparator", "expected",
        }
        unknown = set(raw) - allowed
        if unknown:
            raise SmsSpecError(f"Unknown content condition fields: {sorted(unknown)}")
        cond_type = raw.get("type")
        if cond_type not in CONDITION_TYPES:
            raise SmsSpecError(f"Unknown content condition type: {cond_type!r}")
        if cond_type == "keyword":
            value = raw.get("value")
            if not isinstance(value, str) or not value.strip():
                raise SmsSpecError("keyword condition requires a non-blank value")
            return cls(type=cond_type, value=value.strip(),
                       is_normalized=bool(raw.get("isNormalized", False)))
        if cond_type == "semantic_intent":
            intent = raw.get("intentType")
            if intent not in {i.value for i in SmsSemanticIntent}:
                raise SmsSpecError(f"Unknown semantic intent: {intent!r}")
            threshold = raw.get("confidenceThreshold", 0.7)
            if isinstance(threshold, bool) or not isinstance(threshold, (int, float)) or not (0 <= threshold <= 1):
                raise SmsSpecError("confidenceThreshold must be in [0, 1]")
            return cls(type=cond_type, intent_type=intent, confidence_threshold=float(threshold))
        if cond_type in ("minimum_discount", "maximum_discount"):
            percent = raw.get("percent")
            if isinstance(percent, bool) or not isinstance(percent, int) or not (0 <= percent <= 100):
                raise SmsSpecError("discount percent must be an integer in [0, 100]")
            return cls(type=cond_type, percent=percent)
        if cond_type == "expiration_window":
            days = raw.get("days")
            if isinstance(days, bool) or not isinstance(days, int) or days <= 0:
                raise SmsSpecError("expiration_window.days must be a positive integer")
            return cls(type=cond_type, days=days, from_receipt=bool(raw.get("fromReceipt", True)))
        if cond_type == "currency_threshold":
            amount = raw.get("amount")
            if isinstance(amount, bool) or not isinstance(amount, (int, float)) or amount < 0:
                raise SmsSpecError("currency_threshold.amount must be a non-negative number")
            comparator = raw.get("comparator")
            if comparator not in {c.value for c in SmsCurrencyComparator}:
                raise SmsSpecError(f"Unknown currency comparator: {comparator!r}")
            return cls(type=cond_type, amount=float(amount), comparator=comparator)
        # contains_url / contains_promo_code
        return cls(type=cond_type, expected=bool(raw.get("expected", True)))


@dataclass(frozen=True)
class SmsAction:
    type: str
    channel_id: Optional[str] = None
    importance: Optional[str] = None
    proposal_summary: Optional[str] = None
    title: Optional[str] = None
    at_epoch_ms: Optional[int] = None
    timezone: Optional[str] = None

    def to_wire(self) -> dict:
        out: dict[str, Any] = {"type": self.type}
        mapping = (
            ("channelId", self.channel_id),
            ("importance", self.importance),
            ("proposalSummary", self.proposal_summary),
            ("title", self.title),
            ("atEpochMs", self.at_epoch_ms),
            ("timezone", self.timezone),
        )
        for key, val in mapping:
            if val is not None:
                out[key] = val
        return out

    @classmethod
    def from_wire(cls, raw: Any) -> "SmsAction":
        if not isinstance(raw, dict):
            raise SmsSpecError("action must be an object")
        allowed = {
            "type", "channelId", "importance", "proposalSummary",
            "title", "atEpochMs", "timezone",
        }
        unknown = set(raw) - allowed
        if unknown:
            raise SmsSpecError(f"Unknown action fields: {sorted(unknown)}")
        action_type = raw.get("type")
        if action_type not in ACTION_TYPES:
            raise SmsSpecError(f"Unknown action type: {action_type!r}")
        if action_type == "notify_user":
            return cls(
                type=action_type,
                channel_id=raw.get("channelId") or "sms_monitoring_default",
                importance=raw.get("importance") or "default",
            )
        if action_type == "create_planner_proposal":
            summary = raw.get("proposalSummary")
            if not isinstance(summary, str) or not summary.strip():
                raise SmsSpecError("create_planner_proposal requires proposalSummary")
            return cls(type=action_type, proposal_summary=summary.strip())
        title = raw.get("title")
        at_epoch_ms = raw.get("atEpochMs")
        timezone = raw.get("timezone")
        if not isinstance(title, str) or not title.strip():
            raise SmsSpecError("create_reminder requires title")
        if isinstance(at_epoch_ms, bool) or not isinstance(at_epoch_ms, int):
            raise SmsSpecError("create_reminder requires integer atEpochMs")
        if not isinstance(timezone, str) or not timezone.strip():
            raise SmsSpecError("create_reminder requires timezone")
        return cls(type=action_type, title=title.strip(),
                   at_epoch_ms=at_epoch_ms, timezone=timezone.strip())


@dataclass
class SmsRuleSpec:
    rule_id: str
    name: str
    sender_condition: SmsSenderCondition
    status: SmsRuleStatus = SmsRuleStatus.proposed
    content_conditions: List[SmsContentCondition] = field(default_factory=list)
    schedule: Optional[dict] = None
    actions: List[SmsAction] = field(default_factory=list)
    execution_location: str = "device"
    version: int = 1

    def to_wire(self) -> dict:
        return {
            "ruleId": self.rule_id,
            "name": self.name,
            "status": self.status.value if isinstance(self.status, SmsRuleStatus) else str(self.status),
            "senderCondition": self.sender_condition.to_wire(),
            "contentConditions": [c.to_wire() for c in self.content_conditions],
            "schedule": self.schedule,
            "actions": [a.to_wire() for a in self.actions],
            "executionLocation": self.execution_location,
            "version": self.version,
        }

    @classmethod
    def from_wire(cls, raw: Any) -> "SmsRuleSpec":
        if not isinstance(raw, dict):
            raise SmsSpecError("rule spec must be an object")
        allowed = {
            "ruleId", "name", "status", "senderCondition", "contentConditions",
            "schedule", "actions", "executionLocation", "version",
        }
        unknown = set(raw) - allowed
        if unknown:
            raise SmsSpecError(f"Unknown rule spec fields: {sorted(unknown)}")
        rule_id = raw.get("ruleId")
        if not isinstance(rule_id, str) or not rule_id.strip():
            raise SmsSpecError("ruleId is required")
        name = raw.get("name")
        if not isinstance(name, str) or not name.strip():
            raise SmsSpecError("name is required")
        status_raw = raw.get("status", "proposed")
        try:
            status = SmsRuleStatus(status_raw)
        except ValueError:
            raise SmsSpecError(f"Unknown rule status: {status_raw!r}")
        sender = SmsSenderCondition.from_wire(raw.get("senderCondition"))
        raw_conditions = raw.get("contentConditions", [])
        if not isinstance(raw_conditions, list):
            raise SmsSpecError("contentConditions must be an array")
        conditions = [SmsContentCondition.from_wire(item) for item in raw_conditions]
        raw_actions = raw.get("actions", [])
        if not isinstance(raw_actions, list):
            raise SmsSpecError("actions must be an array")
        actions = [SmsAction.from_wire(item) for item in raw_actions]
        schedule = raw.get("schedule")
        if schedule is not None and not isinstance(schedule, dict):
            raise SmsSpecError("schedule must be an object or null")
        version = raw.get("version", 1)
        if isinstance(version, bool) or not isinstance(version, int) or version < 1:
            raise SmsSpecError("version must be a positive integer")
        execution_location = raw.get("executionLocation", "device")
        if execution_location != "device":
            raise SmsSpecError("executionLocation must be 'device'")
        return cls(
            rule_id=rule_id.strip(), name=name.strip(), status=status,
            sender_condition=sender, content_conditions=conditions,
            schedule=schedule, actions=actions,
            execution_location=execution_location, version=version,
        )
