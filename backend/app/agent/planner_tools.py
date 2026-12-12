"""Planner as a Central Agent tool (not a second agent).

Canonical example manifest (TOOL_JSON_SCHEMA.json examples):
planner.create_task_proposal — backend, low risk, no confirmation,
creates a *proposal only*; Task creation happens exclusively through
the user approval transaction in PlannerService. The executor is a
plain registry callable: (arguments, dispatcher context) -> output.
"""
from __future__ import annotations

from app.agent.tool_registry import ToolManifest, ToolRegistry

TOOL_NAME = "planner.create_task_proposal"
TOOL_VERSION = "1.0.0"

PROPOSAL_INPUT_SCHEMA = {
    "type": "object",
    "required": ["summary", "items"],
    "properties": {
        "summary": {"type": "string"},
        "items": {
            "type": "array", "minItems": 1,
            "items": {
                "type": "object", "required": ["item_type", "payload"],
                "properties": {
                    "item_type": {"type": "string", "enum": ["task", "reminder"]},
                    "payload": {"type": "object"},
                    "schema_version": {"type": "string"},
                    "position": {"type": "integer", "minimum": 0},
                },
                "additionalProperties": False,
            },
        },
    },
    "additionalProperties": False,
}

PROPOSAL_OUTPUT_SCHEMA = {
    "type": "object",
    "required": ["proposal_id", "status", "version"],
    "properties": {
        "proposal_id": {"type": "string"},
        "status": {"type": "string"},
        "version": {"type": "integer"},
    },
    "additionalProperties": False,
}


def planner_proposal_manifest() -> ToolManifest:
    return ToolManifest(
        tool_name=TOOL_NAME, tool_version=TOOL_VERSION,
        description="Create a planning proposal (never a Task directly); "
                    "approval is a separate user action.",
        input_schema=PROPOSAL_INPUT_SCHEMA, output_schema=PROPOSAL_OUTPUT_SCHEMA,
        execution_target="backend", risk_level="low", confirmation_policy="never",
        required_permissions=[], timeout_seconds=30, idempotent=False)


def make_planner_executor(service):
    """Backend executor bound to a PlannerService (session_factory-owned)."""

    async def executor(arguments: dict, context: dict) -> dict:
        proposal = await service.create_proposal(
            context["user_id"],
            summary=arguments.get("summary") or "",
            items=arguments.get("items") or [],
            agent_run_id=context.get("run_id"))
        return {"proposal_id": proposal["id"], "status": proposal["status"],
                "version": int(proposal["version"])}

    return executor


def register_planner_tools(registry: ToolRegistry, executor) -> ToolManifest:
    manifest = registry.register(planner_proposal_manifest())
    return manifest
