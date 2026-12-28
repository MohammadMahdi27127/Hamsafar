"""Bounded live compatibility probe for Arvan Cloud AI (DeepSeek V4.1).

Run ONLY on a server where AI_BASE_URL, AI_API_KEY, and AI_MODEL are already
configured in the environment. NEVER prints or logs AI_API_KEY or raw secrets.

Uses a single harmless synthetic function (``probe.echo@1.0.0``) that touches
no database, no user data, no Gmail, and no Calendar.

Usage (from ``backend/``):
    python -m tools.arvan_tool_probe
"""
from __future__ import annotations

import asyncio
import json
import sys

from app.core.config import Settings
from app.providers.arvan.client import ArvanProvider, encode_provider_tool_name, provider_from_settings
from app.providers.base import ProviderError, ProviderProtocolError, ProviderRequest

PROBE_TOOL = {
    "tool_name": "probe.echo",
    "tool_version": "1.0.0",
    "description": "Harmless diagnostic echo tool. Returns the provided marker string.",
    "input_schema": {
        "type": "object",
        "properties": {"marker": {"type": "string", "minLength": 1, "maxLength": 64}},
        "required": ["marker"],
        "additionalProperties": False,
    },
}


async def run_probe(provider: ArvanProvider | None = None) -> dict:
    report: dict = {"steps": {}, "ok": False}
    if provider is None:
        settings = Settings()
        if not settings.ai_configured:
            report["error"] = (
                "AI_BASE_URL, AI_API_KEY, and AI_MODEL must all be set in the server environment."
            )
            return report
        provider = ArvanProvider(
            base_url=settings.ai_base_url,
            api_key=settings.ai_api_key,
            model=settings.ai_model,
            timeout_seconds=settings.ai_timeout_seconds,
            max_retries=settings.ai_max_retries,
            native_tool_calling=True,  # probe-only; does not change server config
        )

    safe_name = encode_provider_tool_name(PROBE_TOOL["tool_name"], PROBE_TOOL["tool_version"])
    report["model"] = provider.model
    report["encoded_probe_tool_name"] = safe_name

    # Step 1: Plain text request
    try:
        plain = await provider.complete(
            ProviderRequest(
                messages=[{"role": "user", "content": "Reply with exactly: OK"}],
            )
        )
        report["steps"]["plain_text"] = {"ok": bool(plain.text), "outcome": plain.primary_outcome()}
    except ProviderError as exc:
        report["steps"]["plain_text"] = {"ok": False, "error_code": exc.code, "message": exc.message}
        return report

    # Step 2: Harmless tool call request
    try:
        first = await provider.complete(
            ProviderRequest(
                messages=[
                    {
                        "role": "system",
                        "content": "Call the probe echo tool once with marker='hamsafar-check'.",
                    },
                    {"role": "user", "content": "Run the probe echo check now."},
                ],
                tools=[PROBE_TOOL],
            )
        )
    except ProviderError as exc:
        report["steps"]["tool_call"] = {"ok": False, "error_code": exc.code, "message": exc.message}
        return report

    if first.primary_outcome() != "tool_calls" or not first.tool_calls:
        report["steps"]["tool_call"] = {
            "ok": False,
            "outcome": first.primary_outcome(),
            "reason": "Model did not return a structured tool_calls response.",
        }
        return report

    proposal = first.tool_calls[0]
    if (
        proposal.tool_name != PROBE_TOOL["tool_name"]
        or proposal.tool_version != PROBE_TOOL["tool_version"]
        or not isinstance(proposal.arguments.get("marker"), str)
    ):
        report["steps"]["tool_call"] = {
            "ok": False,
            "reason": "Returned tool call did not match expected schema/mapping.",
        }
        return report

    report["steps"]["tool_call"] = {
        "ok": True,
        "mapped_tool": f"{proposal.tool_name}@{proposal.tool_version}",
        "has_call_id": bool(proposal.call_id),
    }

    # Step 3-5: Execute controlled echo locally and send paired tool result
    call_id = proposal.call_id or "probe-call-1"
    echo_result = {"echoed": proposal.arguments["marker"], "status": "ok"}
    try:
        final = await provider.complete(
            ProviderRequest(
                messages=[
                    {
                        "role": "system",
                        "content": "Use the tool result to reply concisely to the user.",
                    },
                    {"role": "user", "content": "Run the probe echo check now."},
                    {
                        "role": "assistant",
                        "content": None,
                        "tool_calls": [
                            {
                                "id": call_id,
                                "type": "function",
                                "function": {
                                    "name": proposal.tool_name,
                                    "version": proposal.tool_version,
                                    "arguments": dict(proposal.arguments),
                                },
                            }
                        ],
                    },
                    {
                        "role": "tool",
                        "tool_call_id": call_id,
                        "content": echo_result,
                    },
                ],
                tools=[PROBE_TOOL],
            )
        )
        report["steps"]["tool_continuation"] = {
            "ok": final.primary_outcome() == "text" and bool(final.text),
            "outcome": final.primary_outcome(),
        }
    except ProviderError as exc:
        report["steps"]["tool_continuation"] = {
            "ok": False,
            "error_code": exc.code,
            "message": exc.message,
        }
        return report

    report["ok"] = all(step.get("ok") for step in report["steps"].values())
    return report


def main() -> int:
    result = asyncio.run(run_probe())
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if result.get("ok") else 1


if __name__ == "__main__":
    sys.exit(main())
