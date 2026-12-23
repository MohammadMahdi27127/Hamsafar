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

@dataclass
class SmsSenderCondition:
    value: str
    alias: Optional[str] = None

@dataclass
class SmsRuleSpec:
    rule_id: str
    name: str
    sender_condition: SmsSenderCondition
    status: SmsRuleStatus = SmsRuleStatus.proposed
    content_conditions: List[dict] = field(default_factory=list)
    schedule: Optional[dict] = None
    actions: List[dict] = field(default_factory=list)
    execution_location: str = "device"
    version: int = 1
