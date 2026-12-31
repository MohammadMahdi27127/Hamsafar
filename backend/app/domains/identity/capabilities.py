"""Device capability contract (Phase 4, Slice B).

Capabilities are the stable permission/capability ids that Android local tool
manifests declare (``LocalToolManifest.permissionIds``). The device reports
its current observation of each one through the authenticated transport; the
backend stores it on the device row and resolves it into the authenticated
identity so the Central Agent policy can evaluate ``required_permissions``.

States (wire values, identical on Android and backend):

- ``granted``        OS permission/capability currently granted;
- ``denied``         the user was asked and the capability is not granted;
- ``not_determined`` never asked yet — user interaction is still possible;
- ``unsupported``    this device/platform cannot provide the capability.

Unknown capability ids are rejected: the backend never trusts an arbitrary
capability string supplied by a client. A missing capability (id absent from
the report) is treated as unknown and fails closed in policy.
"""
from __future__ import annotations

from collections.abc import Mapping

from app.core.errors import ValidationAppError

CAPABILITY_GRANTED = "granted"
CAPABILITY_DENIED = "denied"
CAPABILITY_NOT_DETERMINED = "not_determined"
CAPABILITY_UNSUPPORTED = "unsupported"

CAPABILITY_STATES = (
    CAPABILITY_GRANTED,
    CAPABILITY_DENIED,
    CAPABILITY_NOT_DETERMINED,
    CAPABILITY_UNSUPPORTED,
)

# The catalog mirrors the permission ids declared by Android local tool
# manifests (feature/scanner + feature/sms). Keep this list explicit: an
# unknown id must never be accepted, and a tool manifest must not require a
# capability that the device cannot report.
KNOWN_CAPABILITY_IDS = frozenset({
    "android.permission.PACKAGE_USAGE_STATS",
    "hamsafar.permission.MEDIA_READ",
    "android.permission.READ_SMS",
})

MAX_CAPABILITIES_PER_REPORT = 32


def validate_capability_report(raw: object) -> dict[str, str]:
    """Validate a reported capability map against the known catalog.

    Returns a normalised ``{capability_id: state}`` dict. Any unknown id,
    unknown state or malformed value raises ``ValidationAppError`` — the
    report is rejected as a whole, never partially applied.
    """
    if not isinstance(raw, Mapping) or isinstance(raw, (str, bytes)):
        raise ValidationAppError("capabilities must be an object of id -> state.")
    if len(raw) > MAX_CAPABILITIES_PER_REPORT:
        raise ValidationAppError("capability report is too large.")
    normalised: dict[str, str] = {}
    for capability_id, state in raw.items():
        if not isinstance(capability_id, str) or capability_id not in KNOWN_CAPABILITY_IDS:
            raise ValidationAppError(
                "Unknown capability id.",
                details=[{"field": "capabilities", "type": "unknown_capability",
                          "value": str(capability_id)[:120]}],
            )
        if not isinstance(state, str) or state not in CAPABILITY_STATES:
            raise ValidationAppError(
                "Invalid capability state.",
                details=[{"field": f"capabilities.{capability_id}",
                          "type": "invalid_state", "value": str(state)[:40]}],
            )
        normalised[capability_id] = state
    return normalised


def granted_capability_ids(states: Mapping[str, str] | None) -> frozenset[str] | None:
    """Resolve the granted subset for a reported state map.

    ``None`` means "no report exists" (permissions unknown -> policy fails
    closed); an empty frozenset means "reported, nothing granted".
    """
    if states is None:
        return None
    return frozenset(
        capability_id for capability_id, state in states.items()
        if state == CAPABILITY_GRANTED
    )
