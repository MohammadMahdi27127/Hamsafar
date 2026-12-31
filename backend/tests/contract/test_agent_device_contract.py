"""Contract parity for the confirmation and Android device-result boundaries.

The Android transport uses the live FastAPI request models, not the older
TOOL_JSON_SCHEMA envelope.  These tests keep the published OpenAPI contract
aligned with the actual endpoint fields and response shape.
"""
from __future__ import annotations

from pathlib import Path

from app.api.v1.endpoints.agent import ConfirmBody, DeviceResultBody
from tools import validate_openapi_drift as vod
from tools.validate_openapi_drift import load_yaml


CONTRACT = load_yaml(vod.CONTRACT_PATH)


def test_confirmation_decision_matches_live_request_model():
    schema = CONTRACT["components"]["schemas"]["ConfirmationDecision"]
    assert set(schema["properties"]) == set(ConfirmBody.model_fields)
    assert set(schema["required"]) == {
        name for name, field in ConfirmBody.model_fields.items() if field.is_required()
    }
    assert schema["properties"]["input_hash"]["pattern"] == "^[0-9a-f]{64}$"
    assert "bound_input_hash" not in schema["properties"]


def test_device_result_matches_live_request_model():
    schema = CONTRACT["components"]["schemas"]["ToolResultSubmission"]
    assert set(schema["properties"]) == set(DeviceResultBody.model_fields)
    assert set(schema["required"]) == {
        name for name, field in DeviceResultBody.model_fields.items() if field.is_required()
    }
    assert schema["properties"]["status"]["enum"] == ["succeeded", "failed"]
    assert "output_schema_version" not in schema["properties"]
    assert "started_at" not in schema["properties"]
    assert "finished_at" not in schema["properties"]


def test_confirmation_responses_document_the_actual_continuation_shape():
    for path in (
        "/agent/invocations/{invocation_id}/confirm",
        "/agent/invocations/{invocation_id}/reject",
    ):
        response = CONTRACT["paths"][path]["post"]["responses"]["200"]
        assert response["content"]["application/json"]["schema"]["$ref"] == (
            "#/components/schemas/AgentContinuationResponse"
        )
    schema = CONTRACT["components"]["schemas"]["AgentContinuationResponse"]
    assert set(schema["required"]) == {"run_id", "status"}
