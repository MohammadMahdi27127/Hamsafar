"""Canonical JSON codec for SMS monitoring rule specs.

Round-trips :class:`SmsRuleSpec` through the camelCase wire format shared
with the Android client. Validation is strict: unknown statuses, malformed
conditions and raw-body-like keys are rejected instead of silently ignored.
"""
from __future__ import annotations

import json
from typing import Any

from app.feature.sms.sms_models import (
    SmsContentCondition,
    SmsRuleSpec,
    SmsRuleStatus,
    SmsSenderCondition,
    SmsSpecError,
)

# Keys that could carry raw SMS/message content; rule specs must never embed
# raw bodies, OTPs or message text (only rule configuration).
FORBIDDEN_BODY_KEYS = frozenset({
    "body", "rawBody", "raw_body", "messageBody", "message_body",
    "text", "smsBody", "sms_body", "content", "rawContent", "otp", "otpCode",
    "password", "fullMessage",
})


class SmsRuleCodec:
    @staticmethod
    def validate(spec: SmsRuleSpec) -> None:
        if not isinstance(spec, SmsRuleSpec):
            raise SmsSpecError("spec must be an SmsRuleSpec")
        if not isinstance(spec.rule_id, str) or not spec.rule_id.strip():
            raise SmsSpecError("ruleId is required")
        if not isinstance(spec.name, str) or not spec.name.strip():
            raise SmsSpecError("name is required")
        if len(spec.name) > 255:
            raise SmsSpecError("name exceeds 255 characters")
        if not isinstance(spec.status, SmsRuleStatus):
            raise SmsSpecError("status must be an SmsRuleStatus")
        if not isinstance(spec.sender_condition, SmsSenderCondition):
            raise SmsSpecError("senderCondition is required")
        if not spec.sender_condition.value.strip():
            raise SmsSpecError("senderCondition.value is required")
        if not spec.content_conditions:
            raise SmsSpecError("at least one content condition is required")
        if not isinstance(spec.version, int) or isinstance(spec.version, bool) or spec.version < 1:
            raise SmsSpecError("version must be a positive integer")
        if spec.execution_location != "device":
            raise SmsSpecError("executionLocation must be 'device'")

    @staticmethod
    def encode(spec: SmsRuleSpec) -> str:
        SmsRuleCodec.validate(spec)
        wire = spec.to_wire()
        SmsRuleCodec._assert_no_body_keys(wire)
        return json.dumps(wire, ensure_ascii=False, separators=(",", ":"))

    @staticmethod
    def decode(json_str: str) -> SmsRuleSpec:
        if not isinstance(json_str, str) or not json_str.strip():
            raise SmsSpecError("rule spec JSON must be a non-empty string")
        try:
            raw: Any = json.loads(json_str)
        except (TypeError, ValueError) as exc:
            raise SmsSpecError(f"rule spec is not valid JSON: {exc}") from exc
        spec = SmsRuleSpec.from_wire(raw)
        SmsRuleCodec.validate(spec)
        return spec

    @staticmethod
    def decode_or_none(json_str: str | None) -> SmsRuleSpec | None:
        try:
            return SmsRuleCodec.decode(json_str) if json_str else None
        except SmsSpecError:
            return None

    @staticmethod
    def parse_content_conditions(raw: Any) -> list[SmsContentCondition]:
        if not isinstance(raw, list) or not raw:
            raise SmsSpecError("content conditions must be a non-empty array")
        items = [SmsContentCondition.from_wire(item) for item in raw]
        SmsRuleCodec._assert_no_body_keys([c.to_wire() for c in items])
        return items

    @staticmethod
    def _assert_no_body_keys(value: Any) -> None:
        if isinstance(value, dict):
            for key, nested in value.items():
                if key in FORBIDDEN_BODY_KEYS:
                    raise SmsSpecError(f"rule spec must not contain raw message field '{key}'")
                SmsRuleCodec._assert_no_body_keys(nested)
        elif isinstance(value, list):
            for item in value:
                SmsRuleCodec._assert_no_body_keys(item)
