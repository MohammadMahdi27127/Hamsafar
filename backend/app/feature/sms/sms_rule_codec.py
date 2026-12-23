import json
from typing import Any, Dict
from app.feature.sms.sms_models import SmsRuleSpec, SmsSenderCondition, SmsRuleStatus

class SmsRuleCodec:
    @staticmethod
    def encode(spec: SmsRuleSpec) -> str:
        return json.dumps({
            "ruleId": spec.rule_id,
            "name": spec.name,
            "status": spec.status.value,
            "senderCondition": {
                "value": spec.sender_condition.value,
                "alias": spec.sender_condition.alias
            },
            "contentConditions": spec.content_conditions,
            "schedule": spec.schedule,
            "actions": spec.actions,
            "executionLocation": spec.execution_location,
            "version": spec.version
        })

    @staticmethod
    def decode(json_str: str) -> Dict[str, Any]:
        return json.loads(json_str)
