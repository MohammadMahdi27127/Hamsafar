"""Google Calendar AI tool definitions for the Central Agent.

Versioned manifests, executor functions, and registration helpers for
all calendar read/write tools exposed to the AI tool-calling loop.

## Arvan native tool calling note

``AI_NATIVE_TOOL_CALLING_ENABLED`` defaults to ``False``; the Arvan
provider does NOT send tools to the model unless that env var is explicitly
set to ``true``. When native tool calling is disabled, the orchestrator
falls back to a text response — these tools are silently not invoked.
The tools registered here are available and exercised only when
``AI_NATIVE_TOOL_CALLING_ENABLED=true`` is set in the server environment.
No structured-output fallback is implemented; that is a future concern.

## Security invariants

1. ``user_id`` is always extracted from ``context["user_id"]`` — never
   trusted from ``arguments``.
2. Tokens, credentials, and secrets are never returned in any tool output.
3. Write operations always check ``write_enabled`` before making any
   provider API call.
4. Patch semantics: ``update_event`` uses HTTP PATCH and sends only the
   fields explicitly present in ``arguments`` — absent fields are never
   sent to the provider.
5. ETag handling: ``If-Match`` is passed when ``etag`` is provided; a 412
   response is returned as a structured ``ETAG_CONFLICT`` error.
"""
from __future__ import annotations

from app.agent.tool_registry import ToolManifest, ToolRegistry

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


# ---------------------------------------------------------------------------
# Manifest builders
# ---------------------------------------------------------------------------

def _read_manifest(name: str, description: str, input_schema: dict) -> ToolManifest:
    return ToolManifest(
        tool_name=name,
        tool_version=TOOL_VERSION,
        description=description,
        input_schema=input_schema,
        output_schema=_OUTPUT,
        execution_target="backend",
        risk_level="low",
        confirmation_policy="never",
        required_permissions=[],
        timeout_seconds=30,
        idempotent=True,
    )


def _write_manifest(name: str, description: str, input_schema: dict,
                    risk_level: str = "medium") -> ToolManifest:
    return ToolManifest(
        tool_name=name,
        tool_version=TOOL_VERSION,
        description=description,
        input_schema=input_schema,
        output_schema=_OUTPUT,
        execution_target="backend",
        risk_level=risk_level,
        confirmation_policy="always",
        required_permissions=[],
        timeout_seconds=45,
        idempotent=False,
    )


def calendar_read_tool_manifests() -> list[ToolManifest]:
    """Return manifests for all calendar read tools."""
    return [
        _read_manifest(
            "calendar.get_connection_status",
            "Return connection metadata, capabilities, scopes, and last sync. "
            "Never returns token material.",
            _input(),
        ),
        _read_manifest(
            "calendar.get_events",
            "Read events from Google Calendar for the authenticated user. "
            "Requires connection_id and an explicit time range (RFC3339).",
            _input(
                {
                    "connection_id": {"type": "string", "minLength": 1},
                    "time_min": {"type": "string", "minLength": 1},
                    "time_max": {"type": "string", "minLength": 1},
                    "timezone": {"type": "string", "minLength": 1},
                    "calendar_id": {"type": "string"},
                    "page_token": {"type": "string"},
                    "max_results": {"type": "integer", "minimum": 1, "maximum": 250, "default": 50},
                    "search_query": {"type": "string"},
                },
                ["connection_id", "time_min", "time_max", "timezone"],
            ),
        ),
        _read_manifest(
            "calendar.get_events_for_range",
            "Convenience wrapper that resolves a named relative date range "
            "(today, tomorrow, this_week, next_week, this_month) and returns "
            "events from Google Calendar.",
            _input(
                {
                    "connection_id": {"type": "string", "minLength": 1},
                    "range": {
                        "type": "string",
                        "enum": ["today", "tomorrow", "this_week", "next_week", "this_month"],
                    },
                    "timezone": {"type": "string", "minLength": 1},
                },
                ["connection_id", "range", "timezone"],
            ),
        ),
        _read_manifest(
            "calendar.search_events",
            "Search Google Calendar events by a full-text query string.",
            _input(
                {
                    "connection_id": {"type": "string", "minLength": 1},
                    "query": {"type": "string", "minLength": 1, "maxLength": 500},
                    "time_min": {"type": "string"},
                    "time_max": {"type": "string"},
                    "timezone": {"type": "string", "minLength": 1},
                    "max_results": {"type": "integer", "minimum": 1, "maximum": 100, "default": 25},
                },
                ["connection_id", "query", "timezone"],
            ),
        ),
        _read_manifest(
            "calendar.get_free_busy",
            "Query the Google FreeBusy API and return busy intervals and "
            "computed free windows for the specified calendars.",
            _input(
                {
                    "connection_id": {"type": "string", "minLength": 1},
                    "time_min": {"type": "string", "minLength": 1},
                    "time_max": {"type": "string", "minLength": 1},
                    "timezone": {"type": "string", "minLength": 1},
                    "calendar_ids": {"type": "array", "items": {"type": "string"}},
                },
                ["connection_id", "time_min", "time_max", "timezone"],
            ),
        ),
        _read_manifest(
            "calendar.get_conflicts_with_tasks",
            "Compare Google Calendar events against Hamsafar tasks in a time "
            "range and return any scheduling conflicts.",
            _input(
                {
                    "connection_id": {"type": "string", "minLength": 1},
                    "time_min": {"type": "string", "minLength": 1},
                    "time_max": {"type": "string", "minLength": 1},
                    "timezone": {"type": "string", "minLength": 1},
                },
                ["connection_id", "time_min", "time_max", "timezone"],
            ),
        ),
    ]


def calendar_write_tool_manifests() -> list[ToolManifest]:
    """Return manifests for all calendar write tools."""
    return [
        _write_manifest(
            "calendar.create_event",
            "Create a new Google Calendar event. Requires write access on the "
            "connection and explicit user confirmation.",
            _input(
                {
                    "connection_id": {"type": "string", "minLength": 1},
                    "summary": {"type": "string", "minLength": 1, "maxLength": 240},
                    "start": {"type": "string", "minLength": 1},
                    "end": {"type": "string", "minLength": 1},
                    "timezone": {"type": "string", "minLength": 1},
                    "description": {"type": "string"},
                    "location": {"type": "string"},
                    "all_day": {"type": "boolean"},
                    "calendar_id": {"type": "string"},
                },
                ["connection_id", "summary", "start", "end", "timezone"],
            ),
        ),
        _write_manifest(
            "calendar.update_event",
            "Partially update a Google Calendar event using PATCH semantics. "
            "Only fields explicitly provided in the arguments are modified; "
            "absent fields remain unchanged on the provider.",
            _input(
                {
                    "connection_id": {"type": "string", "minLength": 1},
                    "event_id": {"type": "string", "minLength": 1},
                    "calendar_id": {"type": "string"},
                    "etag": {"type": "string"},
                    "summary": {"type": "string", "maxLength": 240},
                    "description": {"type": "string"},
                    "location": {"type": "string"},
                    "start": {"type": "string"},
                    "end": {"type": "string"},
                    "timezone": {"type": "string"},
                },
                ["connection_id", "event_id"],
            ),
        ),
        _write_manifest(
            "calendar.delete_event",
            "Delete a Google Calendar event. Requires write access and explicit "
            "user confirmation. Uses If-Match when etag is provided.",
            _input(
                {
                    "connection_id": {"type": "string", "minLength": 1},
                    "event_id": {"type": "string", "minLength": 1},
                    "calendar_id": {"type": "string"},
                    "etag": {"type": "string"},
                },
                ["connection_id", "event_id"],
            ),
            risk_level="high",
        ),
        _write_manifest(
            "calendar.move_event",
            "Move a Google Calendar event to a new time slot. Requires write "
            "access and explicit user confirmation.",
            _input(
                {
                    "connection_id": {"type": "string", "minLength": 1},
                    "event_id": {"type": "string", "minLength": 1},
                    "new_start": {"type": "string", "minLength": 1},
                    "new_end": {"type": "string", "minLength": 1},
                    "timezone": {"type": "string", "minLength": 1},
                    "calendar_id": {"type": "string"},
                    "etag": {"type": "string"},
                },
                ["connection_id", "event_id", "new_start", "new_end", "timezone"],
            ),
        ),
        _write_manifest(
            "calendar.create_events_from_approved_plan",
            "Write all tasks from an approved Planner proposal to Google Calendar. "
            "Requires write access and explicit user confirmation. "
            "Already-synced tasks are skipped (idempotent per task).",
            _input(
                {
                    "connection_id": {"type": "string", "minLength": 1},
                    "proposal_id": {"type": "string", "minLength": 1},
                },
                ["connection_id", "proposal_id"],
            ),
        ),
    ]


# ---------------------------------------------------------------------------
# Executor helpers
# ---------------------------------------------------------------------------

def _error_result(error_code: str, message: str) -> dict:
    return {"status": "error", "error_code": error_code, "message": message}


def _ok_or_error(result: dict) -> dict:
    """Service methods return structured ``error_code`` dicts for provider
    outcomes (ETAG_CONFLICT / EVENT_NOT_FOUND). Never wrap those as a
    successful tool result."""
    if isinstance(result, dict) and result.get("error_code"):
        return {
            "status": "error",
            "error_code": result["error_code"],
            "message": result.get("message"),
            **{k: v for k, v in result.items() if k not in ("error_code", "message")},
        }
    return {"status": "ok", **(result or {})}


# ---------------------------------------------------------------------------
# Executor factories
# ---------------------------------------------------------------------------

def make_calendar_executors(calendar_service, planner_service) -> dict[tuple[str, str], object]:
    """Return a dict mapping (tool_name, tool_version) -> executor coroutine."""

    # -- read tools ----------------------------------------------------------

    async def exec_get_connection_status(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        result = await calendar_service.get_connection_status(user_id)
        return {"status": "ok", **result}

    async def exec_get_events(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        result = await calendar_service.get_events(
            user_id,
            arguments["connection_id"],
            time_min=arguments["time_min"],
            time_max=arguments["time_max"],
            timezone=arguments["timezone"],
            calendar_id=arguments.get("calendar_id"),
            page_token=arguments.get("page_token"),
            max_results=arguments.get("max_results", 50),
            search_query=arguments.get("search_query"),
        )
        return {"status": "ok", **result}

    async def exec_get_events_for_range(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        result = await calendar_service.get_events_for_range(
            user_id,
            arguments["connection_id"],
            range_name=arguments["range"],
            timezone=arguments["timezone"],
        )
        return {"status": "ok", **result}

    async def exec_search_events(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        result = await calendar_service.search_events(
            user_id,
            arguments["connection_id"],
            query=arguments["query"],
            timezone=arguments["timezone"],
            time_min=arguments.get("time_min"),
            time_max=arguments.get("time_max"),
            max_results=arguments.get("max_results", 25),
        )
        return {"status": "ok", **result}

    async def exec_get_free_busy(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        result = await calendar_service.get_free_busy(
            user_id,
            arguments["connection_id"],
            time_min=arguments["time_min"],
            time_max=arguments["time_max"],
            timezone=arguments["timezone"],
            calendar_ids=arguments.get("calendar_ids"),
        )
        return {"status": "ok", **result}

    async def exec_get_conflicts_with_tasks(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        result = await calendar_service.get_events(
            user_id,
            arguments["connection_id"],
            time_min=arguments["time_min"],
            time_max=arguments["time_max"],
            timezone=arguments["timezone"],
        )
        # Cross-reference against planner availability
        try:
            from datetime import datetime, timezone as _tz

            def _parse(v: str) -> datetime:
                v = v.strip()
                if v.endswith("Z"):
                    v = v[:-1] + "+00:00"
                return datetime.fromisoformat(v)

            t_min = _parse(arguments["time_min"])
            t_max = _parse(arguments["time_max"])
            availability = await planner_service.availability(user_id, t_min, t_max)
            busy_tasks = availability.get("busy", [])
        except Exception:  # noqa: BLE001
            busy_tasks = []

        events = result.get("events", [])
        conflicts: list[dict] = []
        for event in events:
            ev_start = event.get("start")
            ev_end = event.get("end")
            for task_window in busy_tasks:
                tw_start = task_window.get("start")
                tw_end = task_window.get("end")
                if ev_start and ev_end and tw_start and tw_end:
                    if ev_start < tw_end and ev_end > tw_start:
                        conflicts.append({
                            "event_id": event.get("event_id"),
                            "event_summary": event.get("summary"),
                            "event_start": ev_start,
                            "event_end": ev_end,
                            "task_id": task_window.get("task_id"),
                            "task_title": task_window.get("title"),
                        })
        return {"status": "ok", "conflicts": conflicts, "total_events": len(events),
                "total_conflicts": len(conflicts)}

    # -- write tools ---------------------------------------------------------

    async def exec_create_event(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        connections = await calendar_service.list_connections(user_id)
        conn = next(
            (c for c in connections.get("items", [])
             if str(c.get("id")) == str(arguments["connection_id"])),
            None,
        )
        if conn is None:
            return _error_result("NOT_FOUND", "Calendar connection not found.")
        if not conn.get("write_enabled"):
            return _error_result(
                "WRITE_NOT_ENABLED",
                "Write access is not enabled for this connection. "
                "Ask the user to enable write access first.",
            )
        result = await calendar_service.create_event(
            user_id,
            arguments["connection_id"],
            summary=arguments["summary"],
            start=arguments["start"],
            end=arguments["end"],
            timezone=arguments["timezone"],
            description=arguments.get("description"),
            location=arguments.get("location"),
            all_day=arguments.get("all_day", False),
            calendar_id=arguments.get("calendar_id"),
        )
        return _ok_or_error(result)

    async def exec_update_event(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        connections = await calendar_service.list_connections(user_id)
        conn = next(
            (c for c in connections.get("items", [])
             if str(c.get("id")) == str(arguments["connection_id"])),
            None,
        )
        if conn is None:
            return _error_result("NOT_FOUND", "Calendar connection not found.")
        if not conn.get("write_enabled"):
            return _error_result(
                "WRITE_NOT_ENABLED",
                "Write access is not enabled for this connection. "
                "Ask the user to enable write access first.",
            )
        # Build patch dict: only fields explicitly present in arguments
        # (excluding routing/meta fields). CRITICAL: absent fields must NOT
        # be sent — this is PATCH, not PUT.
        _excluded = {"connection_id", "event_id", "calendar_id", "etag"}
        _patchable = {"summary", "description", "location", "start", "end", "timezone"}
        patch_fields = {
            k: v for k, v in arguments.items()
            if k in _patchable
        }
        result = await calendar_service.patch_event(
            user_id,
            arguments["connection_id"],
            event_id=arguments["event_id"],
            patch_fields=patch_fields,
            calendar_id=arguments.get("calendar_id"),
            etag=arguments.get("etag"),
        )
        return _ok_or_error(result)

    async def exec_delete_event(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        connections = await calendar_service.list_connections(user_id)
        conn = next(
            (c for c in connections.get("items", [])
             if str(c.get("id")) == str(arguments["connection_id"])),
            None,
        )
        if conn is None:
            return _error_result("NOT_FOUND", "Calendar connection not found.")
        if not conn.get("write_enabled"):
            return _error_result(
                "WRITE_NOT_ENABLED",
                "Write access is not enabled for this connection. "
                "Ask the user to enable write access first.",
            )
        result = await calendar_service.delete_event(
            user_id,
            arguments["connection_id"],
            event_id=arguments["event_id"],
            calendar_id=arguments.get("calendar_id"),
            etag=arguments.get("etag"),
        )
        return _ok_or_error(result)

    async def exec_move_event(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        connections = await calendar_service.list_connections(user_id)
        conn = next(
            (c for c in connections.get("items", [])
             if str(c.get("id")) == str(arguments["connection_id"])),
            None,
        )
        if conn is None:
            return _error_result("NOT_FOUND", "Calendar connection not found.")
        if not conn.get("write_enabled"):
            return _error_result(
                "WRITE_NOT_ENABLED",
                "Write access is not enabled for this connection. "
                "Ask the user to enable write access first.",
            )
        result = await calendar_service.move_event(
            user_id,
            arguments["connection_id"],
            event_id=arguments["event_id"],
            new_start=arguments["new_start"],
            new_end=arguments["new_end"],
            timezone=arguments["timezone"],
            calendar_id=arguments.get("calendar_id"),
            etag=arguments.get("etag"),
        )
        return _ok_or_error(result)

    async def exec_create_events_from_approved_plan(arguments: dict, context: dict) -> dict:
        user_id = context["user_id"]
        connections = await calendar_service.list_connections(user_id)
        conn = next(
            (c for c in connections.get("items", [])
             if str(c.get("id")) == str(arguments["connection_id"])),
            None,
        )
        if conn is None:
            return _error_result("NOT_FOUND", "Calendar connection not found.")
        if not conn.get("write_enabled"):
            return _error_result(
                "WRITE_NOT_ENABLED",
                "Write access is not enabled for this connection. "
                "Ask the user to enable write access first.",
            )
        result = await calendar_service.sync_approved_plan(
            user_id,
            arguments["connection_id"],
            arguments["proposal_id"],
        )
        return {"status": "ok", **result}

    return {
        ("calendar.get_connection_status", TOOL_VERSION): exec_get_connection_status,
        ("calendar.get_events", TOOL_VERSION): exec_get_events,
        ("calendar.get_events_for_range", TOOL_VERSION): exec_get_events_for_range,
        ("calendar.search_events", TOOL_VERSION): exec_search_events,
        ("calendar.get_free_busy", TOOL_VERSION): exec_get_free_busy,
        ("calendar.get_conflicts_with_tasks", TOOL_VERSION): exec_get_conflicts_with_tasks,
        ("calendar.create_event", TOOL_VERSION): exec_create_event,
        ("calendar.update_event", TOOL_VERSION): exec_update_event,
        ("calendar.delete_event", TOOL_VERSION): exec_delete_event,
        ("calendar.move_event", TOOL_VERSION): exec_move_event,
        ("calendar.create_events_from_approved_plan", TOOL_VERSION): exec_create_events_from_approved_plan,
    }


# ---------------------------------------------------------------------------
# Registration
# ---------------------------------------------------------------------------

def register_calendar_tools(registry: ToolRegistry) -> list[ToolManifest]:
    """Register all calendar read/write tool manifests. Returns registered manifests."""
    manifests = calendar_read_tool_manifests() + calendar_write_tool_manifests()
    return [registry.register(m) for m in manifests]
