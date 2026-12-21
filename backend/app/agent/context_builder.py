"""Context Builder (Phase 4, §65).

Assembles the provider request from server-side sources only: the
versioned system prompt (+ injected tool list), bounded conversation
history supplied by the Conversation Manager, the current user message,
and validated tool results from earlier steps of the same run. Roles are
fixed here so model output can never smuggle a ``system`` message in.
"""
from __future__ import annotations

from dataclasses import dataclass, field

from app.agent.prompt_manager import PromptManager
from app.agent.tool_registry import ToolManifest
from app.providers.base import ProviderRequest


@dataclass
class RunContext:
    """Everything the Context Builder is allowed to use for one model call."""

    system_prompt: str
    history: list[dict] = field(default_factory=list)  # [{role: user|assistant, content}]
    tool_results: list[dict] = field(default_factory=list)  # validated envelopes as dicts


class ContextBuilder:
    def __init__(self, prompt_manager: PromptManager, *, max_history_messages: int = 50):
        self._prompts = prompt_manager
        self._max_history = max_history_messages

    def build(
        self,
        *,
        manifests: list[ToolManifest],
        history: list[dict],
        user_message: str,
        tool_results: list[dict] | None = None,
        prompt_version: str | None = None,
        run_id: str | None = None,
        user_id: str | None = None,
        memory_items: list[dict] | None = None,
    ) -> ProviderRequest:
        context = RunContext(
            system_prompt=self._prompts.render(manifests, prompt_version),
            history=list(history)[-self._max_history:] if self._max_history else list(history),
            tool_results=list(tool_results or []),
        )
        messages: list[dict] = [{"role": "system", "content": context.system_prompt}]
        if memory_items:
            for item in memory_items:
                content = str(item.get("content", ""))[:500]  # bounded per item
                if content:
                    messages.append({"role": "user", "content": f"[memory] {content}"})
        for item in context.history:
            role = item.get("role")
            if role not in ("user", "assistant"):
                continue  # never forward history-supplied system/tool roles raw
            messages.append({"role": role, "content": str(item.get("content", ""))})
        messages.append({"role": "user", "content": user_message})
        for result in context.tool_results:
            messages.append({"role": "tool", "content": result})
        return ProviderRequest(
            messages=messages,
            tools=[m.to_provider_dict() for m in manifests],
            run_id=run_id,
            user_id=user_id,
        )

