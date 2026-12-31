"""Scanner as Central Agent tools (Phase 7, Appendix B.4) — NOT a
second agent and NOT a backend executor.

Every manifest is ``execution_target="android"``: the Dispatcher
hands the invocation to the device-delivery boundary, Android
re-validates (schema version, OS permission, expiry) and executes
locally, and the typed minimal result returns through
``receive_device_result``. The backend never inspects the device.

MVP scope (B.3/B.4): read-only inventory/health tools plus file
*discovery* inside the already-granted MediaStore scope. The two
destructive tools in the B.4 catalog (``scanner.request_app_uninstall``,
``scanner.request_file_delete``) are intentionally **not registered**
in Phase 7: per the Phase 7 brief they may only be enabled once their
policy + per-item confirmation flow is implemented and verified, and
Android must never accept a free-form ``path`` input for them anyway
(B.4: opaque finding/target ids + local re-validation).

``required_permissions`` keys are stable capability ids (identical to the
Android local tool manifest permission ids) that the Policy Engine resolves
against the device's synchronized capability report before dispatch
(fail-closed when unknown). Tool *outputs* carry their own B.9 ``status``
(succeeded/partial/permission_*/unsupported/...) plus explicit coverage/
limitations — the canonical result envelope status stays succeeded/failed
(TOOL_JSON_SCHEMA).
"""
from __future__ import annotations

from app.agent.tool_registry import ToolManifest, ToolRegistry

TOOL_VERSION = "1.0.0"

# Phase 4: required_permissions use the same stable capability ids the Android
# local tool manifests declare, so the device's synchronized capability report
# (identity/device_capabilities) can be evaluated directly by the Policy
# Engine — one catalog on both sides, no translation table.
USAGE_ACCESS_PERMISSION = "android.permission.PACKAGE_USAGE_STATS"
MEDIA_SCOPE_PERMISSION = "hamsafar.permission.MEDIA_READ"

_STATUS_ENUM = ["succeeded", "partial", "permission_required", "permission_revoked",
                "unsupported", "cancelled", "failed", "expired", "rejected_by_policy"]


def _out(extra: dict, required: tuple[str, ...] = ()) -> dict:
    props = {
        "status": {"type": "string", "enum": _STATUS_ENUM},
        "observed_at": {"type": ["string", "null"]},
        "coverage": {"type": "object"},
        "limitations": {"type": "array", "items": {"type": "string"}},
    }
    props.update(extra)
    return {
        "type": "object",
        "required": ["status", *required],
        "properties": props,
        "additionalProperties": False,
    }


def _empty_input() -> dict:
    return {"type": "object", "properties": {}, "additionalProperties": False}


def _package_input() -> dict:
    return {
        "type": "object",
        "required": ["package_name"],
        "properties": {"package_name": {"type": "string", "minLength": 1, "maxLength": 255}},
        "additionalProperties": False,
    }


def _manifests() -> list[ToolManifest]:
    def m(name, description, input_schema, output_schema, *,
          permissions=(), timeout=30, risk="low"):
        return ToolManifest(
            tool_name=name, tool_version=TOOL_VERSION, description=description,
            input_schema=input_schema, output_schema=output_schema,
            execution_target="android", risk_level=risk,
            confirmation_policy="never", required_permissions=list(permissions),
            timeout_seconds=timeout, idempotent=True)

    device_out = _out({"device": {"type": "object"}})
    return [
        m("scanner.get_device_info",
          "Basic device/OS inventory the platform exposes (model, Android "
          "version, API level). No special permission.",
          _empty_input(), device_out),
        m("scanner.get_memory_info",
          "RAM totals from ActivityManager.MemoryInfo. availMem is not "
          "'free RAM'; values are null when the platform withholds them.",
          _empty_input(),
          _out({"total_bytes": {"type": ["integer", "null"]},
                "available_bytes": {"type": ["integer", "null"]},
                "low_memory": {"type": ["boolean", "null"]},
                "threshold_bytes": {"type": ["integer", "null"]}})),
        m("scanner.get_storage_info",
          "Volume capacity/availability the platform reports for the "
          "app-visible storage locations.",
          _empty_input(),
          _out({"volumes": {"type": "array", "items": {"type": "object"}}})),
        m("scanner.list_installed_apps",
          "One bounded page of the packages visible to this app under "
          "Android package-visibility rules. Absence of a package is "
          "never reported as proof it is not installed.",
          {"type": "object",
           "properties": {
               "limit": {"type": "integer", "minimum": 1, "maximum": 200},
               "offset": {"type": "integer", "minimum": 0}},
           "additionalProperties": False},
          _out({"items": {"type": "array", "items": {"type": "object"}},
                "offset": {"type": "integer"},
                "returned": {"type": "integer"}})),
        m("scanner.get_app_details",
          "Metadata (label, version) for one visible package; unknown "
          "when the package is not visible/installed.",
          _package_input(),
          _out({"app": {"type": ["object", "null"]}})),
        m("scanner.get_app_permissions",
          "Requested permissions of one visible package and their "
          "currently observable grant state.",
          _package_input(),
          _out({"permissions": {"type": "array", "items": {"type": "object"}}})),
        m("scanner.get_app_storage",
          "App size from platform storage APIs where they reliably "
          "report it; otherwise status=unsupported (never a guessed 0).",
          _package_input(),
          _out({"size_bytes": {"type": ["integer", "null"]}}),
          timeout=60),
        m("scanner.get_usage_stats",
          "Aggregate usage over a bounded recent window. Requires the "
          "user-enabled Usage Access special permission; without it "
          "the tool returns permission_required, never zero usage.",
          {"type": "object",
           "properties": {"window_hours": {"type": "integer", "minimum": 1, "maximum": 720}},
           "additionalProperties": False},
          _out({"usage": {"type": "array", "items": {"type": "object"}}}),
          permissions=(USAGE_ACCESS_PERMISSION,), timeout=60),
        m("scanner.get_security_posture",
          "Observable security indicators only (OS/API level, patch "
          "level when exposed). Unreadable indicators are null/"
          "unknown — never reported as healthy.",
          _empty_input(),
          _out({"posture": {"type": "object"}})),
        m("scanner.find_large_files",
          "Files above a size threshold inside the granted MediaStore "
          "scope (media locations only; no All-Files-Access). Results "
          "are metadata summaries, capped and paged.",
          {"type": "object",
           "properties": {
               "min_size_bytes": {"type": "integer", "minimum": 0},
               "limit": {"type": "integer", "minimum": 1, "maximum": 200}},
           "additionalProperties": False},
          _out({"files": {"type": "array", "items": {"type": "object"}},
                "returned": {"type": "integer"}}),
          permissions=(MEDIA_SCOPE_PERMISSION,), timeout=120),
        m("scanner.find_old_files",
          "Files whose modified time is older than the given age inside "
          "the granted MediaStore scope. 'Old' means old, not "
          "unnecessary (B.3.3).",
          {"type": "object",
           "properties": {
               "older_than_days": {"type": "integer", "minimum": 0},
               "limit": {"type": "integer", "minimum": 1, "maximum": 200}},
           "additionalProperties": False},
          _out({"files": {"type": "array", "items": {"type": "object"}},
                "returned": {"type": "integer"}}),
          permissions=(MEDIA_SCOPE_PERMISSION,), timeout=120),
        m("scanner.open_app_settings",
          "Opens the system App Info page for one visible package "
          "(user-visible navigation; the system UI remains in "
          "control, nothing is changed silently).",
          _package_input(),
          _out({"opened": {"type": "boolean"}})),
        m("scanner.open_app",
          "Launches the main Activity of one visible, launchable "
          "package through PackageManager's launch intent. Only a "
          "validated package identifier is accepted — never an "
          "intent action, component or URI. Brings the app to the "
          "foreground; it changes nothing inside the target app.",
          _package_input(),
          _out({"opened": {"type": "boolean"},
                "package_name": {"type": "string"}})),
    ]


def scanner_manifests() -> list[ToolManifest]:
    return _manifests()


def register_scanner_tools(registry: ToolRegistry) -> list[ToolManifest]:
    """Register all Phase 7 Scanner manifests (no backend executors)."""
    return [registry.register(manifest) for manifest in _manifests()]
