"""Deterministic natural-language -> SMS rule specification parser.

The parser extracts a concrete sender and at least one real content condition
from the user's instruction. It never emits a match-all rule (blank sender or
empty conditions) and never marks a rule approved/active: the result is always
a v1 ``proposed`` spec that awaits explicit user approval and device
acknowledgement.
"""
from __future__ import annotations

import re
from dataclasses import dataclass

from app.core.errors import ValidationAppError
from app.feature.sms.sms_models import (
    SmsAction,
    SmsContentCondition,
    SmsRuleSpec,
    SmsRuleStatus,
    SmsSenderCondition,
    SmsSpecError,
)

_DIGIT_TRANSLATION = str.maketrans(
    "۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "01234567890123456789"
)

# Order matters: specific banks before the generic "bank" alias.
_SENDER_ALIASES: tuple[tuple[str, str, tuple[str, ...]], ...] = (
    ("snap", "Snap", ("snap", "اسنپ")),
    ("digikala", "Digikala", ("digikala", "دیجی کالا", "دیجی‌کالا")),
    ("alibaba", "Alibaba", ("alibaba", "علی بابا", "علی‌بابا")),
    ("tapsi", "Tapsi", ("tapsi", "tap30", "تپسی")),
    ("bank_melli", "Bank Melli", ("bank melli", "melli bank", "بانک ملی", "بانک‌ملی")),
    ("bank_mellat", "Bank Mellat", ("bank mellat", "mellat", "بانک ملت", "ملت")),
    ("bank_tejarat", "Bank Tejarat", ("bank tejarat", "tejarat", "بانک تجارت", "تجارت")),
    ("bank_saderat", "Bank Saderat", ("bank saderat", "saderat", "بانک صادرات", "صادرات")),
    ("bank_sepah", "Bank Sepah", ("bank sepah", "sepah", "بانک سپه", "سپه")),
    ("bank_pasargad", "Bank Pasargad", ("bank pasargad", "pasargad", "بانک پاسارگاد", "پاسارگاد")),
    ("bank_saman", "Bank Saman", ("bank saman", "saman", "بانک سامان", "سامان")),
    ("bank_parsian", "Bank Parsian", ("bank parsian", "parsian", "بانک پارسیان", "پارسیان")),
    ("bank_refah", "Bank Refah", ("bank refah", "refah", "بانک رفاه", "رفاه")),
    ("bank_keshavarzi", "Bank Keshavarzi", ("bank keshavarzi", "keshavarzi", "بانک کشاورزی", "کشاورزی")),
    ("bank_maskan", "Bank Maskan", ("bank maskan", "maskan", "بانک مسکن", "مسکن")),
    ("bank", "Bank", ("bank", "بانک")),
)

# Semantic intent keywords (checked against normalized lowercase text).
_INTENT_KEYWORDS: tuple[tuple[str, tuple[str, ...]], ...] = (
    ("discount", ("تخفیف", "discount", "حراج", "sale", "off")),
    ("promo", ("promo", "promotional", "کد تخفیف", "کد معرف")),
    ("delivery", ("delivery", "ارسال", "مرسوله", "بسته", "پست", "پیک", "shipment")),
    ("payment", ("payment", "پرداخت", "قسط", "صورتحساب", "bill", "invoice")),
    ("appointment", ("appointment", "نوبت", "قرار ملاقات")),
    ("booking", ("booking", "رزرو", "بلیت", "بلیط", "reservation")),
    ("deadline", ("deadline", "مهلت", "سررسید", "due date")),
    ("bank", ("bank", "بانک", "برداشت", "واریز", "تراکنش", "transaction")),
    ("otp", ("otp", "رمز یکبار", "رمز یک بار", "کد تایید", "کد ورود", "verification code")),
)

_KEYWORD_LEXICON: tuple[str, ...] = (
    "کد تخفیف", "کد معرف", "promo code", "discount code",
    "تخفیف", "discount", "حراج", "sale", "ارسال رایگان", "free shipping",
    "پرداخت", "payment", "مرسوله", "delivery", "نوبت", "appointment",
)

_PERSIAN_ALIAS_RE = re.compile(r"[\u0600-\u06FF\u200c]+")
_ASCII_ALIAS_RE = re.compile(r"[a-z0-9]+")


@dataclass
class ParsedRuleInstruction:
    spec: SmsRuleSpec
    summary: str
    confirmation_question: str


def _normalize(text: str) -> str:
    normalized = text.translate(_DIGIT_TRANSLATION).lower()
    return normalized.replace("ي", "ی").replace("ك", "ک").strip()


def _contains_alias(text: str, alias: str) -> bool:
    if _PERSIAN_ALIAS_RE.search(alias):
        return alias in text
    return re.search(rf"(?<![a-z0-9]){re.escape(alias)}(?![a-z0-9])", text) is not None


def _detect_sender(instruction: str, norm: str) -> tuple[str, str]:
    """Return ``(sender_value, display_label)`` or raise ValidationAppError."""
    for value, display, aliases in _SENDER_ALIASES:
        if any(_contains_alias(norm, alias) for alias in aliases):
            return value, display

    # Explicit "from <sender>" / "از <فرستنده>" phrase.
    match = re.search(
        r"(?:from|sender|فرستنده|از)\s*[:=]?\s*([a-z0-9@._+\-]{3,40}|[\u0600-\u06FF\u200c]{3,40})",
        norm,
    )
    if match:
        candidate = match.group(1).strip()
        if candidate not in {"me", "my", "the", "a", "an", "این", "اون", "پیام", "پیامک"}:
            display = candidate if not candidate.isdigit() else candidate
            return candidate, display

    # Explicit phone/short-code number mentioned in the instruction.
    phone = re.search(r"\+?(\d{4,15})", norm)
    if phone:
        return phone.group(1), phone.group(1)

    raise ValidationAppError(
        "Could not determine the SMS sender. Specify a sender (for example "
        "Snap, Digikala, a bank, or a sender number).",
        details=[{"field": "instruction", "type": "missing_sender"}],
    )


def _detect_intents(norm: str) -> list[str]:
    intents: list[str] = []
    for intent, keywords in _INTENT_KEYWORDS:
        if any(_contains_alias(norm, kw) for kw in keywords):
            intents.append(intent)
    return intents


def _extract_discount_conditions(norm: str, intents: list[str]) -> list[SmsContentCondition]:
    if "discount" not in intents and "promo" not in intents:
        return []
    conditions: list[SmsContentCondition] = []
    percent_re = re.compile(r"(\d{1,3})\s*(?:%|درصد|percent)")
    match = percent_re.search(norm)
    if match:
        percent = int(match.group(1))
        if 0 <= percent <= 100:
            if re.search(r"(?:کمتر از|حداکثر|at most|less than|under|زیر)\s*" + re.escape(match.group(1)), norm) or \
                    re.search(re.escape(match.group(0)) + r"\s*(?:یا کمتر|or less)", norm):
                conditions.append(SmsContentCondition(type="maximum_discount", percent=percent))
            else:
                conditions.append(SmsContentCondition(type="minimum_discount", percent=percent))
    return conditions


def _extract_expiration(norm: str) -> list[SmsContentCondition]:
    match = re.search(
        r"(?:تا|within|in|حداکثر)\s*(\d{1,3})\s*(?:روز|day|days)",
        norm,
    )
    if not match:
        return []
    days = int(match.group(1))
    if days <= 0:
        return []
    return [SmsContentCondition(type="expiration_window", days=days, from_receipt=True)]


def _extract_currency_threshold(norm: str) -> list[SmsContentCondition]:
    match = re.search(
        r"(بیشتر از|بالاتر از|بیش از|حداقل|more than|greater than|over|at least|"
        r"کمتر از|کمتراز|حداکثر|less than|under|at most)\s*"
        r"([\d,]+(?:\.\d+)?)\s*(تومان|ریال|toman|rial|irr|dollar|دلار)?",
        norm,
    )
    if not match:
        return []
    amount = float(match.group(2).replace(",", ""))
    if amount <= 0:
        return []
    comparator = (
        "less" if match.group(1).startswith(("کمتر", "حداکثر")) or match.group(1) in {"less than", "under", "at most"}
        else "greater"
    )
    return [SmsContentCondition(type="currency_threshold", amount=amount, comparator=comparator)]


def _extract_keyword_conditions(norm: str) -> list[SmsContentCondition]:
    conditions: list[SmsContentCondition] = []
    seen: set[str] = set()
    for keyword in _KEYWORD_LEXICON:
        if keyword in seen:
            continue
        if _contains_alias(norm, keyword):
            seen.add(keyword)
            conditions.append(
                SmsContentCondition(type="keyword", value=keyword, is_normalized=False)
            )
    return conditions


def _build_conditions(norm: str, intents: list[str]) -> list[SmsContentCondition]:
    if "otp" in intents:
        raise ValidationAppError(
            "OTP and verification-code messages are always skipped for privacy. "
            "Choose a different kind of message to monitor.",
            details=[{"field": "instruction", "type": "sensitive_content"}],
        )
    conditions: list[SmsContentCondition] = []
    # Prefer concrete structured conditions over bare keywords.
    conditions.extend(_extract_discount_conditions(norm, intents))
    conditions.extend(_extract_expiration(norm))
    conditions.extend(_extract_currency_threshold(norm))
    if "promo code" in norm or "کد تخفیف" in norm or "کد معرف" in norm or "promo code" in norm:
        conditions.append(SmsContentCondition(type="contains_promo_code", expected=True))
    if any(word in norm for word in ("لینک", "link", "url", "آدرس سایت")):
        conditions.append(SmsContentCondition(type="contains_url", expected=True))
    for intent in intents:
        if intent == "otp":
            continue
        if intent == "promo" and any(c.type == "contains_promo_code" for c in conditions):
            # The promo intent adds real semantic narrowing when discount is absent.
            pass
        conditions.append(
            SmsContentCondition(type="semantic_intent", intent_type=intent, confidence_threshold=0.7)
        )
    conditions.extend(_extract_keyword_conditions(norm))

    # De-duplicate by wire shape while preserving order.
    unique: list[SmsContentCondition] = []
    seen_wire: list[dict] = []
    for cond in conditions:
        wire = cond.to_wire()
        if wire not in seen_wire:
            seen_wire.append(wire)
            unique.append(cond)
    if not unique:
        quoted = re.search(r"[\"«“]([^\"»”]{2,60})[\"»”]", norm)
        if quoted:
            unique.append(SmsContentCondition(type="keyword", value=quoted.group(1).strip()))
    if not unique:
        raise ValidationAppError(
            "Could not derive a concrete monitoring condition from the instruction. "
            "Say what to look for (for example a keyword, discount percentage, "
            "intent such as delivery/payment, or an amount).",
            details=[{"field": "instruction", "type": "missing_conditions"}],
        )
    return unique


def _describe_conditions(conditions: list[SmsContentCondition]) -> str:
    parts: list[str] = []
    for cond in conditions:
        if cond.type == "keyword":
            parts.append(f"contains '{cond.value}'")
        elif cond.type == "semantic_intent":
            parts.append(f"matches a {cond.intent_type} message")
        elif cond.type == "minimum_discount":
            parts.append(f"discount is at least {cond.percent}%")
        elif cond.type == "maximum_discount":
            parts.append(f"discount is at most {cond.percent}%")
        elif cond.type == "expiration_window":
            parts.append(f"expires within {cond.days} days")
        elif cond.type == "currency_threshold":
            op = {"greater": "more than", "less": "less than", "equal": "equal to"}.get(
                cond.comparator or "", "compared to"
            )
            parts.append(f"amount is {op} {cond.amount:g}")
        elif cond.type == "contains_url":
            parts.append("contains a link")
        elif cond.type == "contains_promo_code":
            parts.append("contains a promo code")
    return ", ".join(parts)


def _build_actions(intents: list[str], sender_display: str, norm: str) -> list[SmsAction]:
    actions = [
        SmsAction(
            type="notify_user",
            channel_id="sms_monitoring_default",
            importance="default",
        )
    ]
    planner_intents = [i for i in intents if i in {"appointment", "deadline", "payment", "booking"}]
    wants_reminder = planner_intents or any(
        word in norm for word in ("یادآوری", "remind", "plan", "برنامه", "قرار")
    )
    if wants_reminder:
        focus = planner_intents[0] if planner_intents else "actionable"
        actions.append(
            SmsAction(
                type="create_planner_proposal",
                proposal_summary=f"Review {focus} SMS from {sender_display}",
            )
        )
    return actions


def _validate_structured_schedule(raw: object) -> dict | None:
    """Validate the rule schedule produced by Central Agent reasoning.

    The schema mirrors ``SmsSchedule``/Android camelCase wire fields. Unknown
    keys and raw-body fields are rejected rather than silently forwarded.
    """
    if raw is None:
        return None
    if not isinstance(raw, dict):
        raise ValidationAppError("schedule must be an object or null.")
    unknown = set(raw) - {"activeWindows", "quietHours"}
    if unknown:
        raise ValidationAppError(f"Unknown schedule fields: {sorted(unknown)}")
    windows = raw.get("activeWindows", [])
    if not isinstance(windows, list):
        raise ValidationAppError("activeWindows must be an array.")
    normalized_windows: list[dict] = []
    for window in windows:
        if not isinstance(window, dict):
            raise ValidationAppError("activeWindows entries must be objects.")
        extra = set(window) - {"dayOfWeek", "startMinutesOfDay", "endMinutesOfDay"}
        if extra:
            raise ValidationAppError("Unknown activeWindow fields.")
        day = window.get("dayOfWeek")
        if day is not None and (
            isinstance(day, bool) or not isinstance(day, int) or not (0 <= day <= 6)
        ):
            raise ValidationAppError("dayOfWeek must be an integer in [0, 6].")
        start = window.get("startMinutesOfDay", 0)
        end = window.get("endMinutesOfDay", 1439)
        for field_name, value in (("startMinutesOfDay", start), ("endMinutesOfDay", end)):
            if isinstance(value, bool) or not isinstance(value, int) or not (0 <= value <= 1439):
                raise ValidationAppError(f"{field_name} must be an integer in [0, 1439].")
        normalized_windows.append({
            "dayOfWeek": day,
            "startMinutesOfDay": start,
            "endMinutesOfDay": end,
        })
    quiet = raw.get("quietHours")
    if quiet is not None:
        if not isinstance(quiet, dict) or set(quiet) - {"startMinutesOfDay", "endMinutesOfDay"}:
            raise ValidationAppError("quietHours must be an object with start/end minutes.")
        for field_name in ("startMinutesOfDay", "endMinutesOfDay"):
            value = quiet.get(field_name, 0)
            if isinstance(value, bool) or not isinstance(value, int) or not (0 <= value <= 1439):
                raise ValidationAppError(f"quietHours.{field_name} must be an integer in [0, 1439].")
        quiet = {
            "startMinutesOfDay": quiet.get("startMinutesOfDay", 0),
            "endMinutesOfDay": quiet.get("endMinutesOfDay", 0),
        }
    return {"activeWindows": normalized_windows, "quietHours": quiet}


def parse_structured_rule_proposal(
    proposal: object,
    *,
    rule_id: str,
    suggested_name: str | None = None,
) -> ParsedRuleInstruction:
    """Deterministically validate a Central Agent structured rule proposal.

    Central Agent provider-neutral reasoning interprets the Persian/English
    request and emits typed fields; this function is the security boundary
    that validates every field, rejects raw SMS/body-like values, never
    grants approval/activation, and requires explicit sender and conditions.
    """
    if not isinstance(proposal, dict):
        raise ValidationAppError(
            "proposal must be a structured object.",
            details=[{"field": "proposal", "type": "invalid"}],
        )
    from app.feature.sms.sms_rule_codec import SmsRuleCodec

    aliases = {
        "name": "name",
        "senderCondition": "senderCondition",
        "sender_condition": "senderCondition",
        "contentConditions": "contentConditions",
        "content_conditions": "contentConditions",
        "actions": "actions",
        "schedule": "schedule",
        "executionLocation": "executionLocation",
        "execution_location": "executionLocation",
        "status": "status",
        "version": "version",
    }
    unknown = set(proposal) - set(aliases)
    if unknown:
        raise ValidationAppError(
            f"Unsupported structured proposal fields: {sorted(unknown)}",
            details=[{"field": "proposal", "type": "unknown_fields"}],
        )
    normalized: dict = {}
    for key, value in proposal.items():
        canonical = aliases[key]
        if canonical in normalized:
            raise ValidationAppError(f"Duplicate structured proposal field: {canonical}")
        normalized[canonical] = value
    try:
        SmsRuleCodec._assert_no_body_keys(proposal)
    except SmsSpecError as exc:
        raise ValidationAppError(str(exc)) from exc

    if "status" in normalized:
        try:
            status = SmsRuleStatus(normalized["status"])
        except (TypeError, ValueError):
            raise ValidationAppError("proposal.status must be a valid rule status.")
        if status != SmsRuleStatus.proposed:
            raise ValidationAppError(
                "A new SMS rule proposal must have status 'proposed'; "
                "approval and activation are never AI-controlled.",
                details=[{"field": "proposal.status", "type": "not_proposed"}],
            )
    version = normalized.get("version", 1)
    if version != 1:
        raise ValidationAppError("A new SMS rule proposal must use version 1.")
    location = normalized.get("executionLocation", "device")
    if location != "device":
        raise ValidationAppError("SMS rules execute on the device only.")

    display_name = suggested_name if suggested_name is not None else normalized.get("name")
    if not isinstance(display_name, str) or not display_name.strip():
        raise ValidationAppError(
            "A rule name is required.",
            details=[{"field": "proposal.name", "type": "required"}],
        )
    if len(display_name.strip()) > 255:
        raise ValidationAppError("proposal.name exceeds 255 characters.")

    raw_conditions = normalized.get("contentConditions")
    if not isinstance(raw_conditions, list) or not raw_conditions:
        raise ValidationAppError(
            "At least one concrete content condition is required; "
            "unrestricted match-all rules are rejected.",
            details=[{"field": "proposal.contentConditions", "type": "missing_conditions"}],
        )
    try:
        sender = SmsSenderCondition.from_wire(normalized.get("senderCondition"))
        conditions = [SmsContentCondition.from_wire(item) for item in raw_conditions]
    except SmsSpecError as exc:
        raise ValidationAppError(str(exc)) from exc
    if any(
        condition.type == "semantic_intent" and condition.intent_type == "otp"
        for condition in conditions
    ):
        raise ValidationAppError(
            "OTP and verification-code messages cannot be monitored or extracted.",
            details=[{"field": "proposal.contentConditions", "type": "sensitive_content"}],
        )

    raw_actions = normalized.get("actions")
    if raw_actions is None:
        raw_actions = [{"type": "notify_user"}]
    if not isinstance(raw_actions, list) or not raw_actions:
        raise ValidationAppError("proposal.actions must be a non-empty array.")
    try:
        SmsRuleCodec._assert_no_body_keys(raw_actions)
        actions = [SmsAction.from_wire(item) for item in raw_actions]
    except SmsSpecError as exc:
        raise ValidationAppError(str(exc)) from exc
    if not any(action.type == "notify_user" for action in actions):
        raise ValidationAppError("SMS rule actions must include notify_user.")

    schedule = _validate_structured_schedule(normalized.get("schedule"))
    spec = SmsRuleSpec(
        rule_id=rule_id,
        name=display_name.strip(),
        status=SmsRuleStatus.proposed,
        sender_condition=SmsSenderCondition(value=sender.value, alias=sender.alias),
        content_conditions=conditions,
        schedule=schedule,
        actions=actions,
        execution_location="device",
        version=1,
    )
    try:
        SmsRuleCodec.validate(spec)
    except SmsSpecError as exc:
        raise ValidationAppError(str(exc)) from exc

    condition_text = _describe_conditions(conditions)
    summary = (
        f"Monitor SMS from {sender.value} when it {condition_text}; "
        "notify you and never store the raw message on the server."
    )
    confirmation = (
        f"Should I create this monitoring rule for SMS from {sender.value} "
        f"({condition_text})? It will stay inactive until you approve it and "
        "your device confirms installation."
    )
    return ParsedRuleInstruction(
        spec=spec,
        summary=summary,
        confirmation_question=confirmation,
    )


def parse_rule_instruction(
    instruction: str,
    *,
    rule_id: str,
    suggested_name: str | None = None,
    constraints: dict | None = None,
) -> ParsedRuleInstruction:
    if not isinstance(instruction, str) or not instruction.strip():
        raise ValidationAppError(
            "instruction must be a non-empty string.",
            details=[{"field": "instruction", "type": "invalid"}],
        )
    if len(instruction) > 2000:
        raise ValidationAppError("instruction is too long (max 2000 characters).")

    norm = _normalize(instruction)
    sender_value, sender_display = _detect_sender(instruction, norm)
    intents = _detect_intents(norm)
    try:
        conditions = _build_conditions(norm, intents)
    except SmsSpecError as exc:
        raise ValidationAppError(str(exc)) from exc

    if suggested_name is not None:
        if not isinstance(suggested_name, str) or not suggested_name.strip():
            raise ValidationAppError("suggested_name must be non-empty when provided.")
        name = suggested_name.strip()[:255]
    else:
        focus = intents[0] if intents else conditions[0].type.replace("_", " ")
        name = f"{sender_display} {focus} alerts"[:255]

    actions = _build_actions(intents, sender_display, norm)
    if constraints is not None:
        if not isinstance(constraints, dict):
            raise ValidationAppError("constraints must be an object.")
        # Constraints are advisory; only a default execution location override
        # is recognized and non-device execution is rejected.
        location = constraints.get("execution_location", "device")
        if location != "device":
            raise ValidationAppError("SMS rules execute on the device only.")
    try:
        spec = SmsRuleSpec(
            rule_id=rule_id,
            name=name,
            status=SmsRuleStatus.proposed,
            sender_condition=SmsSenderCondition(value=sender_value, alias=None),
            content_conditions=conditions,
            actions=actions,
            execution_location="device",
            version=1,
        )
    except SmsSpecError as exc:
        raise ValidationAppError(str(exc)) from exc

    condition_text = _describe_conditions(conditions)
    summary = (
        f"Monitor SMS from {sender_display} when it {condition_text}; "
        "notify you and never store the raw message on the server."
    )
    confirmation = (
        f"Should I create this monitoring rule for SMS from {sender_display} "
        f"({condition_text})? It will stay inactive until you approve it and "
        "your device confirms installation."
    )
    return ParsedRuleInstruction(spec=spec, summary=summary, confirmation_question=confirmation)
