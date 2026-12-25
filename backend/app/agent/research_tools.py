"""Typed Central Agent tool manifests for read-only Search & Research.

Registered in the existing ToolRegistry and dispatched through the existing
PolicyEngine / ToolDispatcher. Model-supplied budgets are clamped to the
server-side ceiling and source restrictions are enforced in code.
"""
from __future__ import annotations

from typing import Any
from uuid import uuid4

from app.agent.tool_registry import ToolManifest, ToolRegistry
from app.feature.research.research_models import ResearchMode
from app.feature.research.research_service import ResearchService

TOOL_VERSION = "1.0.0"
WEB_SEARCH_TOOL = "research.web_search"
TARGETED_SEARCH_TOOL = "research.targeted_search"
DEEP_RESEARCH_TOOL = "research.deep_research"


def _input_schema(mode: str) -> dict[str, Any]:
    return {
        "type": "object",
        "additionalProperties": False,
        "required": ["query"],
        "properties": {
            "query": {"type": "string", "minLength": 1, "maxLength": 1000},
            "mode": {"type": "string", "const": mode},
            "locale": {"type": "string", "maxLength": 32},
            "allowed_domains": {
                "type": "array", "maxItems": 10,
                "items": {"type": "string", "maxLength": 255},
            },
            "allowed_urls": {
                "type": "array", "maxItems": 5,
                "items": {"type": "string", "maxLength": 2048},
            },
            "exact_match": {"type": "boolean"},
            "max_steps": {"type": "integer", "minimum": 1, "maximum": 20},
            "max_sources": {"type": "integer", "minimum": 1, "maximum": 20},
            "max_fetches": {"type": "integer", "minimum": 1, "maximum": 25},
            "max_duration_seconds": {"type": "number", "minimum": 1, "maximum": 300},
        },
    }


OUTPUT_SCHEMA: dict[str, Any] = {
    "type": "object",
    "additionalProperties": False,
    "required": ["status", "answer", "citations", "warnings", "partial", "observed_at"],
    "properties": {
        "job_id": {"type": "string"},
        "status": {"type": "string"},
        "answer": {"type": "string"},
        "citations": {"type": "array", "items": {"type": "object"}},
        "sources": {"type": "array", "items": {"type": "object"}},
        "warnings": {"type": "array", "items": {"type": "object"}},
        "partial": {"type": "boolean"},
        "observed_at": {"type": "string"},
        "usage": {"type": "object"},
    },
}


def research_tool_manifests(*, deep_enabled: bool = False) -> list[ToolManifest]:
    base = dict(
        tool_version=TOOL_VERSION,
        output_schema=OUTPUT_SCHEMA,
        execution_target="backend",
        risk_level="low",
        confirmation_policy="never",
        required_permissions=[],
        timeout_seconds=120,
        idempotent=True,
    )
    manifests = [
        ToolManifest(
            tool_name=WEB_SEARCH_TOOL,
            description="Read-only web search with evidence-backed citations (server-side only).",
            input_schema=_input_schema(ResearchMode.SEARCH.value),
            **base,
        ),
        ToolManifest(
            tool_name=TARGETED_SEARCH_TOOL,
            description="Read-only search restricted to user-specified domains/URLs with exact-match support.",
            input_schema=_input_schema(ResearchMode.TARGETED_SEARCH.value),
            **base,
        ),
    ]
    if deep_enabled:
        manifests.append(
            ToolManifest(
                tool_name=DEEP_RESEARCH_TOOL,
                description="Bounded multi-step read-only research with source comparison and partial results.",
                input_schema=_input_schema(ResearchMode.DEEP_RESEARCH.value),
                **base,
            )
        )
    return manifests


def register_research_tools(registry: ToolRegistry, *, deep_enabled: bool = False) -> None:
    for manifest in research_tool_manifests(deep_enabled=deep_enabled):
        registry.register(manifest)


def make_research_executors(service: ResearchService) -> dict[tuple[str, str], Any]:
    mode_by_tool = {
        WEB_SEARCH_TOOL: ResearchMode.SEARCH,
        TARGETED_SEARCH_TOOL: ResearchMode.TARGETED_SEARCH,
        DEEP_RESEARCH_TOOL: ResearchMode.DEEP_RESEARCH,
    }
    executors: dict[tuple[str, str], Any] = {}
    for name, mode in mode_by_tool.items():
        def _make(tool_name: str, research_mode: ResearchMode):
            async def _executor(arguments: dict[str, Any], context: dict[str, Any]) -> dict[str, Any]:
                user_id = context.get("user_id")
                if not user_id:
                    raise ValueError("Missing authenticated user_id")
                payload = dict(arguments)
                payload.pop("mode", None)
                payload["mode"] = research_mode.value
                created = await service.create_request(
                    user_id=str(user_id),
                    payload=payload,
                    idempotency_key=f"agent-tool:{context.get('invocation_id') or uuid4()}",
                )
                return await service.execute_inline(
                    user_id=str(user_id),
                    job_id=created["job_id"],
                    worker_id=f"agent-tool:{tool_name}",
                    correlation_id=context.get("run_id"),
                )
            return _executor

        executors[(name, TOOL_VERSION)] = _make(name, mode)
    return executors
