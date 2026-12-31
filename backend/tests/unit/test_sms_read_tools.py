"""Phase 3: android-executed local-first SMS read tool (registry contract).

The manifest is the backend half of the device capability: the Central Agent
may request it, policy allows it only against a bound device, and the actual
inbox read happens on Android (``feature/sms/SmsReadTools.kt``). These tests
pin the canonical name, bounds and the exact output shape the Android
executor returns, plus the deliberate absence of backend permission ids.
"""
from __future__ import annotations

import pytest

from app.agent.sms_read_tools import (
    TOOL_NAME,
    TOOL_VERSION,
    register_sms_read_tools,
    sms_read_manifest,
)
from app.agent.tool_registry import ToolRegistry, ToolValidationError


def _registry() -> ToolRegistry:
    registry = ToolRegistry()
    register_sms_read_tools(registry)
    return registry


def test_sms_read_manifest_is_android_local_readonly():
    manifest = sms_read_manifest()
    assert manifest.tool_name == "sms.read_messages"
    assert manifest.tool_version == TOOL_VERSION
    assert manifest.execution_target == "android"
    assert manifest.confirmation_policy == "never"
    assert manifest.risk_level == "low"
    assert manifest.idempotent is True
    # Phase 4: the canonical Android capability id. The identity layer now
    # resolves device capability reports, so Policy can distinguish
    # granted/not_determined/denied/unsupported before dispatch.
    assert manifest.required_permissions == ["android.permission.READ_SMS"]


def test_sms_read_input_schema_bounds_are_enforced():
    registry = _registry()
    manifest = registry.lookup(TOOL_NAME, TOOL_VERSION)
    registry.validate_input(manifest, {})
    registry.validate_input(manifest, {"mode": "latest", "since_hours": 48, "limit": 5})
    registry.validate_input(
        manifest,
        {"mode": "exists", "sender_contains": "بانک", "body_contains": "تخفیف"},
    )
    for invalid in (
        {"mode": "wipe"},
        {"mode": None},
        {"limit": 500},
        {"limit": 0},
        {"since_hours": 0},
        {"since_hours": 9000},
        {"body_contains": "x" * 201},
        {"sender_contains": "x" * 101},
        {"sender": "x"},
    ):
        with pytest.raises(ToolValidationError):
            registry.validate_input(manifest, invalid)


def test_sms_read_output_schema_matches_android_envelopes():
    registry = _registry()
    manifest = registry.lookup(TOOL_NAME)
    # Phase 4: an empty inbox / no matches is a valid zero result and must be
    # schema-valid (it is structurally different from a failed query, which is
    # a failed envelope with error_code INBOX_UNAVAILABLE and no output).
    registry.validate_output(manifest, {
        "status": "succeeded",
        "observed_at": "2027-01-01T00:00:00Z",
        "matched_count": 0,
        "exists": False,
        "messages": [],
        "limitations": [],
    })
    # exists mode: a yes/no answer with no message content at all.
    registry.validate_output(manifest, {
        "status": "succeeded",
        "observed_at": "2027-01-01T00:00:00Z",
        "matched_count": 1,
        "exists": True,
        "messages": [],
        "limitations": [],
    })
    # latest/list modes: a bounded page of truncated snippets.
    registry.validate_output(manifest, {
        "status": "succeeded",
        "observed_at": "2027-01-01T00:00:00Z",
        "matched_count": 2,
        "exists": True,
        "messages": [{
            "sender": "30001234",
            "received_at_epoch_ms": 1,
            "snippet": "متن کوتاه",
            "truncated": False,
        }],
        "limitations": ["scan_window_capped"],
    })
    with pytest.raises(ToolValidationError):
        registry.validate_output(manifest, {"status": "succeeded", "extra": "field"})
    with pytest.raises(ToolValidationError):
        registry.validate_output(manifest, {"status": "unknown_status"})
