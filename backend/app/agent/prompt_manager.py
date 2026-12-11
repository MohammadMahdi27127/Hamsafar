"""Versioned prompt management (Phase 4).

Prompts are data keyed by version; the manager only selects and renders.
The tool list is injected deterministically from the registry — the model
sees exactly the registered tools, nothing else. No secrets belong in
prompts. Final product prompt wording is product-owned; the v1 scaffold
text below is a minimal factual instruction, not an architectural claim.
"""
from __future__ import annotations

from app.agent.tool_registry import ToolManifest

DEFAULT_PROMPT_V1 = (
    "You are the Hamsafar assistant. Answer the user, or request one of the "
    "available tools below. You cannot authorize tool execution; every tool "
    "request is checked independently.\n\nAvailable tools:\n{tool_list}"
)


class UnknownPromptVersionError(ValueError):
    pass


class PromptManager:
    def __init__(self, versions: dict[str, str] | None = None, default_version: str = "v1"):
        self._versions = dict(versions) if versions is not None else {"v1": DEFAULT_PROMPT_V1}
        if default_version not in self._versions:
            raise ValueError(f"Default prompt version {default_version!r} is not registered.")
        self._default = default_version

    @property
    def default_version(self) -> str:
        return self._default

    def register(self, version: str, template: str) -> None:
        self._versions[version] = template

    def get(self, version: str | None = None) -> str:
        key = version or self._default
        try:
            return self._versions[key]
        except KeyError:
            raise UnknownPromptVersionError(f"Unknown prompt version {key!r}.") from None

    def render(self, manifests: list[ToolManifest], version: str | None = None) -> str:
        template = self.get(version)
        tool_list = "\n".join(
            f"- {m.tool_name}@{m.tool_version} ({m.execution_target}, risk={m.risk_level}): {m.description}"
            for m in manifests
        ) or "- (none)"
        return template.replace("{tool_list}", tool_list)

