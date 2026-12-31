"""Local-first SMS inbox reading as a Central Agent tool (Phase 3).

``sms.read_messages`` is an Android-executed tool: the Central Agent requests
it, the existing device-delivery path dispatches it to the authenticated
device, and the Android side reads the platform SMS inbox locally, filters
locally and returns the minimum result the task needs. The backend never
reads, stores or forwards raw SMS content.

Privacy boundary (enforced by the Android executor, described here so the
registry contract is explicit):

- ``mode="exists"`` returns no message content at all (yes/no questions);
- ``mode="latest"``/``"list"`` return at most a small bounded page of
  truncated snippets — never the whole inbox;
- reading is a single bounded query per invocation; there is no background
  scanning, no stored copy and no upload.

The manifest declares the canonical Android capability id
(``android.permission.READ_SMS``). Phase 4 added the authenticated device
capability synchronization, so the Policy Engine can evaluate it: granted ->
dispatch; not_determined -> dispatch so the existing on-device permission
flow asks the user (the OS gate still blocks execution until granted);
denied/unsupported/unknown -> denied before dispatch. The Android runtime
re-validates the OS permission at execution time regardless.
"""
from __future__ import annotations

from app.agent.tool_registry import ToolManifest, ToolRegistry

TOOL_NAME = "sms.read_messages"
TOOL_VERSION = "1.0.0"

_STATUS_ENUM = ["succeeded", "partial", "permission_required", "unsupported",
                "failed", "cancelled", "expired"]


def sms_read_manifest() -> ToolManifest:
    return ToolManifest(
        tool_name=TOOL_NAME,
        tool_version=TOOL_VERSION,
        description=(
            "Read the device SMS inbox locally and return only the minimum "
            "result of the requested question: exists (boolean, no content), "
            "latest (single newest matching message), or list (bounded page). "
            "Optional local filters: sender_contains, body_contains, "
            "since_hours. Raw SMS content stays on the device except the "
            "bounded/truncated snippet the latest/list modes explicitly ask for."
        ),
        input_schema={
            "type": "object",
            "properties": {
                "mode": {
                    "type": "string",
                    "enum": ["exists", "latest", "list"],
                    "description": (
                        "exists: only whether a matching message was received. "
                        "latest: the newest matching message. list: up to `limit` "
                        "newest matching messages."
                    ),
                },
                "sender_contains": {"type": "string", "maxLength": 100},
                "body_contains": {"type": "string", "maxLength": 200},
                "since_hours": {"type": "integer", "minimum": 1, "maximum": 8760},
                "limit": {"type": "integer", "minimum": 1, "maximum": 10},
            },
            "additionalProperties": False,
        },
        output_schema={
            "type": "object",
            "required": ["status"],
            "properties": {
                "status": {"type": "string", "enum": _STATUS_ENUM},
                "observed_at": {"type": ["string", "null"]},
                "matched_count": {"type": "integer"},
                "exists": {"type": "boolean"},
                "messages": {"type": "array", "items": {"type": "object"}},
                "limitations": {"type": "array", "items": {"type": "string"}},
            },
            "additionalProperties": False,
        },
        execution_target="android",
        risk_level="low",
        confirmation_policy="never",
        required_permissions=["android.permission.READ_SMS"],
        timeout_seconds=30,
        idempotent=True,
    )


def register_sms_read_tools(registry: ToolRegistry) -> ToolManifest:
    """Register the Android-executed SMS read manifest (no backend executor)."""
    return registry.register(sms_read_manifest())
