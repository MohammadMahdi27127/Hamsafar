"""Tool Registry (Phase 4, §61 / C-03).

Typed, versioned, allowlist-based registry. The model may *request* a
registered tool; registration alone never authorizes execution (Policy
Engine decides that). Unknown tools and unsupported versions are rejected
here, before policy. Nothing in this module executes anything.
Input/output schemas are validated against the manifest's JSON Schemas,
and outputs are validated against the canonical ToolResultEnvelope shape
plus the manifest output schema.
"""
from __future__ import annotations

import hashlib
import json
from dataclasses import dataclass, field

from pydantic import BaseModel, ConfigDict, Field

from app.agent.tool_validation import validate_against_schema

EXECUTION_TARGETS = ("backend", "android")
RISK_LEVELS = ("low", "medium", "high", "critical")
CONFIRMATION_POLICIES = ("never", "always", "high_risk")

RESULT_STATUSES = ("succeeded", "failed")


class ToolRegistryError(Exception):
    """Registry/validation failure with a stable machine-readable code."""

    def __init__(self, code: str, message: str, *, details: list[str] | None = None):
        super().__init__(message)
        self.code = code
        self.message = message
        self.details = details or []


class UnknownToolError(ToolRegistryError):
    def __init__(self, tool_name: str):
        super().__init__("UNKNOWN_TOOL", f"Tool '{tool_name}' is not registered.")


class UnsupportedToolVersionError(ToolRegistryError):
    def __init__(self, tool_name: str, tool_version: str, available: list[str]):
        super().__init__(
            "UNSUPPORTED_TOOL_VERSION",
            f"Tool '{tool_name}' version '{tool_version}' is not supported; "
            f"available versions: {available}.",
        )


class ToolValidationError(ToolRegistryError):
    """Malformed tool call / invalid input / invalid output envelope."""

    def __init__(self, message: str, *, details: list[str] | None = None, code: str = "TOOL_VALIDATION_FAILED"):
        super().__init__(code, message, details=details)


class ToolManifest(BaseModel):
    """Typed tool manifest — mirrors TOOL_JSON_SCHEMA.json ToolManifest."""

    model_config = ConfigDict(extra="forbid")

    tool_name: str = Field(min_length=1)
    tool_version: str = Field(min_length=1)
    description: str = ""
    input_schema: dict = Field(default_factory=dict)
    output_schema: dict = Field(default_factory=dict)
    execution_target: str = "backend"
    risk_level: str = "low"
    confirmation_policy: str = "never"
    required_permissions: list[str] = Field(default_factory=list)
    timeout_seconds: float | None = None
    idempotent: bool = False

    def validate_enums(self) -> None:
        if self.execution_target not in EXECUTION_TARGETS:
            raise ToolValidationError(f"Tool '{self.tool_name}' has invalid execution_target {self.execution_target!r}.")
        if self.risk_level not in RISK_LEVELS:
            raise ToolValidationError(f"Tool '{self.tool_name}' has invalid risk_level {self.risk_level!r}.")
        if self.confirmation_policy not in CONFIRMATION_POLICIES:
            raise ToolValidationError(f"Tool '{self.tool_name}' has invalid confirmation_policy {self.confirmation_policy!r}.")
        if self.timeout_seconds is not None and self.timeout_seconds <= 0:
            raise ToolValidationError(f"Tool '{self.tool_name}' timeout_seconds must be positive.")

    def to_provider_dict(self) -> dict:
        """Manifest as exposed to the model (schemas only — no server internals)."""
        return {
            "tool_name": self.tool_name,
            "tool_version": self.tool_version,
            "description": self.description,
            "input_schema": self.input_schema,
            "output_schema": self.output_schema,
            "execution_target": self.execution_target,
            "risk_level": self.risk_level,
            "confirmation_policy": self.confirmation_policy,
            "required_permissions": list(self.required_permissions),
            "idempotent": self.idempotent,
        }


@dataclass
class ToolResultEnvelope:
    """Canonical tool result envelope (TOOL_JSON_SCHEMA ToolResultEnvelope)."""

    invocation_id: str
    status: str  # succeeded | failed
    output: dict | None = None
    error_code: str | None = None
    error_message: str | None = None

    def validate(self, *, expected_invocation_id: str | None = None) -> None:
        if self.status not in RESULT_STATUSES:
            raise ToolValidationError(f"Result envelope status must be one of {RESULT_STATUSES}.", code="INVALID_RESULT_ENVELOPE")
        if expected_invocation_id is not None and self.invocation_id != expected_invocation_id:
            raise ToolValidationError("Result envelope invocation_id does not match the dispatched invocation.", code="RESULT_INVOCATION_MISMATCH")
        if self.status == "succeeded" and not isinstance(self.output, dict):
            raise ToolValidationError("Successful result envelope must carry an object output.", code="INVALID_RESULT_ENVELOPE")
        if self.status == "failed" and not self.error_code:
            raise ToolValidationError("Failed result envelope must carry an error_code.", code="INVALID_RESULT_ENVELOPE")


def hash_tool_input(arguments: dict) -> str:
    """Canonical SHA-256 of tool input — the confirmation binding hash (§63)."""
    canonical = json.dumps(arguments, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
    return hashlib.sha256(canonical.encode("utf-8")).hexdigest()


class ToolRegistry:
    """Allowlist registry keyed by (tool_name, tool_version)."""

    def __init__(self):
        self._tools: dict[tuple[str, str], ToolManifest] = {}

    def register(self, manifest: ToolManifest) -> ToolManifest:
        manifest.validate_enums()
        key = (manifest.tool_name, manifest.tool_version)
        if key in self._tools:
            raise ToolValidationError(
                f"Tool '{manifest.tool_name}' version '{manifest.tool_version}' is already registered.",
                code="TOOL_ALREADY_REGISTERED",
            )
        self._tools[key] = manifest
        return manifest

    def lookup(self, tool_name: str, tool_version: str | None = None) -> ToolManifest:
        """Exact (or latest-registered) lookup; unknown name/version rejected."""
        versions = sorted(v for (n, v) in self._tools if n == tool_name)
        if not versions:
            raise UnknownToolError(tool_name)
        if tool_version is None:
            tool_version = versions[-1]
        manifest = self._tools.get((tool_name, tool_version))
        if manifest is None:
            raise UnsupportedToolVersionError(tool_name, tool_version, versions)
        return manifest

    def is_registered(self, tool_name: str, tool_version: str) -> bool:
        return (tool_name, tool_version) in self._tools

    def list_tools(self) -> list[ToolManifest]:
        return [self._tools[k] for k in sorted(self._tools)]

    def validate_input(self, manifest: ToolManifest, arguments: object) -> None:
        if not isinstance(arguments, dict):
            raise ToolValidationError("Tool arguments must be a JSON object.")
        errors = validate_against_schema(arguments, manifest.input_schema or {})
        if errors:
            raise ToolValidationError(
                f"Invalid input for tool '{manifest.tool_name}' {manifest.tool_version}.",
                details=errors,
            )

    def validate_output(self, manifest: ToolManifest, output: object) -> None:
        if not isinstance(output, dict):
            raise ToolValidationError("Tool output must be a JSON object.", code="INVALID_TOOL_OUTPUT")
        errors = validate_against_schema(output, manifest.output_schema or {})
        if errors:
            raise ToolValidationError(
                f"Invalid output from tool '{manifest.tool_name}' {manifest.tool_version}.",
                details=errors,
                code="INVALID_TOOL_OUTPUT",
            )

    def validate_result_envelope(self, manifest: ToolManifest, envelope: ToolResultEnvelope, *, expected_invocation_id: str) -> None:
        envelope.validate(expected_invocation_id=expected_invocation_id)
        if envelope.status == "succeeded":
            assert envelope.output is not None
            self.validate_output(manifest, envelope.output)

