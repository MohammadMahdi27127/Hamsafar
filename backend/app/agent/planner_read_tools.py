"""Read-only Planner/Calendar tools for the single Central Agent.

All tools are backend read models scoped by the dispatcher-owned
``context["user_id"]``. None mutate state; mutations remain proposal-only
through ``planner.create_task_proposal`` and explicit user approval.
"""
from __future__ import annotations

from datetime import datetime, timezone

from app.agent.tool_registry import ToolManifest, ToolRegistry
from app.core.errors import ValidationAppError

TOOL_VERSION = "1.0.0"

_OUTPUT = {
    "type": "object",
    "required": ["status"],
    "properties": {"status": {"type": "string"}},
    "additionalProperties": True,
}


def _input(properties: dict | None = None, required: list[str] | None = None) -> dict:
    return {
        "type": "object",
        "properties": properties or {},
        "required": required or [],
        "additionalProperties": False,
    }


def _range_input() -> dict:
    return _input({
        "from": {"type": "string", "minLength": 1},
        "to": {"type": "string", "minLength": 1},
    }, ["from", "to"])


def planner_read_manifests() -> list[ToolManifest]:
    def manifest(name: str, description: str, input_schema: dict) -> ToolManifest:
        return ToolManifest(
            tool_name=name, tool_version=TOOL_VERSION, description=description,
            input_schema=input_schema, output_schema=_OUTPUT,
            execution_target="backend", risk_level="low",
            confirmation_policy="never", required_permissions=[],
            timeout_seconds=30, idempotent=True)

    return [
        manifest("planner.get_agenda",
                 "Read the user's tasks, reminders and recurring occurrences in a date range.",
                 _range_input()),
        manifest("planner.list_tasks",
                 "List the user's non-deleted Planner tasks with cursor pagination.",
                 _input({"limit": {"type": "integer", "minimum": 1, "maximum": 100},
                         "cursor": {"type": "string"}})),
        manifest("planner.get_task",
                 "Read one Planner task owned by the user.",
                 _input({"task_id": {"type": "string", "minLength": 1}}, ["task_id"])),
        manifest("planner.list_proposals",
                 "List the user's planning proposals, optionally filtered by status.",
                 _input({"status": {"type": "string"},
                         "limit": {"type": "integer", "minimum": 1, "maximum": 100}})),
        manifest("planner.get_proposal",
                 "Read one planning proposal and its editable items.",
                 _input({"proposal_id": {"type": "string", "minLength": 1}}, ["proposal_id"])),
        manifest("planner.get_upcoming_commitments",
                 "Read upcoming tasks, reminders and recurring occurrences in a date range.",
                 _range_input()),
        manifest("planner.get_availability",
                 "Compute busy intervals and free windows in a date range (max 62 days).",
                 _range_input()),
    ]


def calendar_read_manifests() -> list[ToolManifest]:
    def manifest(name: str, description: str, input_schema: dict) -> ToolManifest:
        return ToolManifest(
            tool_name=name, tool_version=TOOL_VERSION, description=description,
            input_schema=input_schema, output_schema=_OUTPUT,
            execution_target="backend", risk_level="low",
            confirmation_policy="never", required_permissions=[],
            timeout_seconds=30, idempotent=True)

    return [
        manifest("calendar.get_connection",
                 "Read the user's Google Calendar connection metadata (never tokens).",
                 _input()),
        manifest("calendar.list_calendars",
                 "List Google calendars available to a user-owned connection.",
                 _input({"connection_id": {"type": "string", "minLength": 1}},
                        ["connection_id"])),
        manifest("calendar.get_sync_status",
                 "Read sync state and recent records for a user-owned calendar connection.",
                 _input({"connection_id": {"type": "string", "minLength": 1}},
                        ["connection_id"])),
        manifest("calendar.list_conflicts",
                 "List unresolved calendar conflicts and externally deleted records.",
                 _input({"connection_id": {"type": "string", "minLength": 1}})),
    ]


def _parse_dt(value: object, field: str) -> datetime:
    if not isinstance(value, str) or not value.strip():
        raise ValidationAppError(f"{field} must be an RFC 3339 string.",
                                 details=[{"field": field, "type": "invalid"}])
    text = value.strip()
    if text.endswith("Z"):
        text = text[:-1] + "+00:00"
    try:
        parsed = datetime.fromisoformat(text)
    except ValueError as exc:
        raise ValidationAppError(f"{field} must be an RFC 3339 string.",
                                 details=[{"field": field, "type": "invalid"}]) from exc
    if parsed.tzinfo is None:
        raise ValidationAppError(f"{field} must carry an offset.",
                                 details=[{"field": field, "type": "missing_offset"}])
    return parsed.astimezone(timezone.utc)


def make_planner_tool_executors(service) -> dict[str, object]:
    async def agenda(arguments: dict, context: dict) -> dict:
        data = await service.agenda(
            context["user_id"], _parse_dt(arguments["from"], "from"),
            _parse_dt(arguments["to"], "to"))
        return {"status": "ok", **data}

    async def list_tasks(arguments: dict, context: dict) -> dict:
        data = await service.list_tasks(
            context["user_id"], cursor=arguments.get("cursor"),
            limit=arguments.get("limit", 30))
        return {"status": "ok", **data}

    async def get_task(arguments: dict, context: dict) -> dict:
        data = await service.get_task(context["user_id"], arguments["task_id"])
        return {"status": "ok", "task": data}

    async def list_proposals(arguments: dict, context: dict) -> dict:
        data = await service.list_proposals(
            context["user_id"], status=arguments.get("status"),
            limit=arguments.get("limit", 50))
        return {"status": "ok", **data}

    async def get_proposal(arguments: dict, context: dict) -> dict:
        data = await service.get_proposal(context["user_id"], arguments["proposal_id"])
        return {"status": "ok", "proposal": data}

    async def upcoming(arguments: dict, context: dict) -> dict:
        data = await service.agenda(
            context["user_id"], _parse_dt(arguments["from"], "from"),
            _parse_dt(arguments["to"], "to"))
        return {"status": "ok", **data}

    async def availability(arguments: dict, context: dict) -> dict:
        data = await service.availability(
            context["user_id"], _parse_dt(arguments["from"], "from"),
            _parse_dt(arguments["to"], "to"))
        return {"status": "ok", **data}

    return {
        "planner.get_agenda": agenda,
        "planner.list_tasks": list_tasks,
        "planner.get_task": get_task,
        "planner.list_proposals": list_proposals,
        "planner.get_proposal": get_proposal,
        "planner.get_upcoming_commitments": upcoming,
        "planner.get_availability": availability,
    }


def make_calendar_tool_executors(service) -> dict[str, object]:
    async def get_connection(arguments: dict, context: dict) -> dict:
        data = await service.list_connections(context["user_id"])
        return {"status": "ok", **data}

    async def list_calendars(arguments: dict, context: dict) -> dict:
        data = await service.list_calendars(
            context["user_id"], arguments["connection_id"])
        return {"status": "ok", **data}

    async def get_sync_status(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        connection_id = arguments["connection_id"]
        connections = await service.list_connections(user_id)
        selected = next((c for c in connections.get("items", [])
                         if str(c.get("id")) == str(connection_id)), None)
        if selected is None:
            from app.core.errors import NotFoundAppError
            raise NotFoundAppError("Calendar connection not found.")
        records = await service.list_records(user_id, connection_id)
        return {"status": "ok", "connection": selected, "records": records}

    async def list_conflicts(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        connections = (await service.list_connections(user_id)).get("items", [])
        connection_id = arguments.get("connection_id")
        if connection_id:
            connections = [c for c in connections if str(c.get("id")) == str(connection_id)]
        items: list[dict] = []
        for conn in connections:
            cid = str(conn["id"])
            for status in ("conflict", "deleted"):
                result = await service.list_records(user_id, cid, status=status)
                for record in result.get("items", []):
                    if status == "deleted" and record.get("error_code") != "external_deleted":
                        continue
                    items.append({"connection_id": cid, **record})
        return {"status": "ok", "items": items}

    return {
        "calendar.get_connection": get_connection,
        "calendar.list_calendars": list_calendars,
        "calendar.get_sync_status": get_sync_status,
        "calendar.list_conflicts": list_conflicts,
    }


def register_planner_read_tools(registry: ToolRegistry) -> list[ToolManifest]:
    return [registry.register(m) for m in planner_read_manifests()]


def register_calendar_read_tools(registry: ToolRegistry) -> list[ToolManifest]:
    return [registry.register(m) for m in calendar_read_manifests()]
