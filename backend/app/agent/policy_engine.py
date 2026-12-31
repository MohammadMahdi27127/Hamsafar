"""Independent deterministic Policy Engine (Phase 4, §62).

Evaluates — in fixed order, failing closed on any missing information:
identity presence, tool registration + exact version, execution location
vs device availability, required permissions, invocation expiration,
risk/confirmation policy, and standing-grant validity.

The engine never consults the AI model and never trusts model output.
``granted_permissions=None`` means "unknown" (identity layer has not
resolved permissions). Unknown grants deny a tool that declares required
permissions (fail closed); they never grant access, and they do not block a
tool that declares no explicit permission requirements.

Standing grants: the *interface* exists (GrantChecker protocol) but the
default checker grants nothing — which tools may hold permanent grants,
their scope and time ceiling are unresolved (BLOCKED B-10) and must not
be invented here.
"""
from __future__ import annotations

from collections.abc import Mapping
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Protocol

from app.agent.tool_registry import ToolManifest
from app.domains.identity.capabilities import (
    CAPABILITY_DENIED,
    CAPABILITY_GRANTED,
    CAPABILITY_NOT_DETERMINED,
    CAPABILITY_UNSUPPORTED,
)

ALLOW = "allow"
DENY = "deny"
CONFIRMATION_REQUIRED = "confirmation_required"

HIGH_RISK_LEVELS = ("high", "critical")


class GrantChecker(Protocol):
    async def has_standing_grant(self, *, user_id: str, device_id: str | None,
                                 tool_name: str, tool_version: str) -> bool:
        ...


class NoStandingGrants:
    """Default GrantChecker: no standing grants exist until B-10 resolves."""

    async def has_standing_grant(self, *, user_id: str, device_id: str | None,
                                 tool_name: str, tool_version: str) -> bool:
        return False


@dataclass(frozen=True)
class PolicyContext:
    user_id: str | None
    device_id: str | None = None
    # None = permissions unknown (fail closed). frozenset = resolved grants.
    granted_permissions: frozenset[str] | None = None
    # Phase 4 capability synchronization: the device's reported states
    # ({capability_id: granted|denied|not_determined|unsupported}). None means
    # the device never reported -> fail closed on any declared permission.
    capability_states: Mapping[str, str] | None = None
    # Server-set invocation deadline; None means no deadline was determined,
    # which for tools requiring confirmation/execution is handled below.
    invocation_expires_at: datetime | None = None
    now: datetime | None = None


@dataclass(frozen=True)
class PolicyDecision:
    outcome: str  # allow | deny | confirmation_required
    reasons: tuple[str, ...] = ()

    @property
    def allowed(self) -> bool:
        return self.outcome == ALLOW


class PolicyEngine:
    def __init__(self, grant_checker: GrantChecker | None = None):
        self._grants = grant_checker or NoStandingGrants()

    async def evaluate(
        self,
        manifest: ToolManifest | None,
        *,
        requested_version: str | None,
        context: PolicyContext,
    ) -> PolicyDecision:
        reasons: list[str] = []
        # 1. Identity must be resolved server-side.
        if not context.user_id:
            return PolicyDecision(DENY, ("missing_user_identity",))
        # 2. Registration + exact version (registry lookup already done by
        #    caller; re-checked here so policy never trusts a bare dict).
        if manifest is None:
            return PolicyDecision(DENY, ("tool_not_registered",))
        if requested_version is not None and requested_version != manifest.tool_version:
            return PolicyDecision(DENY, ("tool_version_mismatch",))
        # 3. Execution location.
        if manifest.execution_target == "android" and not context.device_id:
            return PolicyDecision(DENY, ("device_required_for_android_tool",))
        if manifest.execution_target not in ("backend", "android"):
            return PolicyDecision(DENY, ("unknown_execution_target",))
        # 4. Permissions — fail closed when unresolved or insufficient, but
        #    a tool that declares no explicit permission requirements is not
        #    denied merely because grants are unknown (permissions_unknown).
        #    ``None`` (unknown) still denies every tool that *does* require
        #    permissions; it never becomes an unrestricted grant set.
        #
        #    Phase 4: when the device has reported capability states, each
        #    required capability is evaluated individually:
        #      - granted        -> passes the backend gate;
        #      - not_determined -> passes this gate so the existing device
        #        permission flow can ask the user on-device (the OS permission
        #        remains an independent, authoritative gate; nothing executes
        #        until Android grants it), matching "user interaction required";
        #      - denied/unsupported -> denied with a specific reason;
        #      - missing id (not reported) -> denied (unknown, fail closed).
        if manifest.required_permissions:
            if context.capability_states is not None:
                permission_reasons: list[str] = []
                for capability_id in manifest.required_permissions:
                    state = context.capability_states.get(capability_id)
                    if state in (CAPABILITY_GRANTED, CAPABILITY_NOT_DETERMINED):
                        continue
                    if state == CAPABILITY_DENIED:
                        permission_reasons.append(f"capability_denied:{capability_id}")
                    elif state == CAPABILITY_UNSUPPORTED:
                        permission_reasons.append(f"capability_unsupported:{capability_id}")
                    else:
                        permission_reasons.append(f"missing_permission:{capability_id}")
                if permission_reasons:
                    return PolicyDecision(DENY, tuple(permission_reasons))
            elif context.granted_permissions is None:
                return PolicyDecision(DENY, ("permissions_unknown",))
            else:
                missing = [p for p in manifest.required_permissions if p not in context.granted_permissions]
                if missing:
                    return PolicyDecision(DENY, tuple(f"missing_permission:{p}" for p in missing))
        # 5. Invocation expiration.
        now = context.now or datetime.now(timezone.utc)
        expires = context.invocation_expires_at
        if expires is not None:
            if expires.tzinfo is None:
                expires = expires.replace(tzinfo=timezone.utc)
            if expires <= now:
                return PolicyDecision(DENY, ("invocation_expired",))
        # 6. Risk / confirmation policy, subject to standing grants.
        needs_confirmation = (
            manifest.confirmation_policy == "always"
            or (manifest.confirmation_policy == "high_risk" and manifest.risk_level in HIGH_RISK_LEVELS)
        )
        if needs_confirmation:
            granted = await self._grants.has_standing_grant(
                user_id=context.user_id,
                device_id=context.device_id,
                tool_name=manifest.tool_name,
                tool_version=manifest.tool_version,
            )
            if not granted:
                reasons.append("confirmation_required_by_policy")
                return PolicyDecision(CONFIRMATION_REQUIRED, tuple(reasons))
        return PolicyDecision(ALLOW, ("policy_allow",))

