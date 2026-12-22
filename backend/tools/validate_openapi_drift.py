"""OpenAPI route-to-contract drift validation (Phase 4).

Compares the actual FastAPI route registry against the canonical contract at
docs/architecture/contracts/OPENAPI.yaml without external services.

Exit codes: 0 = no blocking drift, 1 = blocking drift detected.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent.parent
CONTRACT_PATH = ROOT / "docs" / "architecture" / "contracts" / "OPENAPI.yaml"

# Routes intentionally excluded from application contract drift validation.
# Each entry is documented with a reason.
INFRA_EXCLUSIONS = {
    "/health/live": "infrastructure health endpoint, not part of /api/v1 contract",
    "/health/ready": "infrastructure readiness endpoint, not part of /api/v1 contract",
    "/health/dependencies": "authenticated operations dependency health endpoint, not part of /api/v1 product contract",
    "/health/operational": "authenticated operations queue/outbox health endpoint, not part of /api/v1 product contract",
    "/auth/dev/session": "development-only debug endpoint; gated behind HAMSAFAR_DEV_AUTH_ENABLED, not part of the product contract",
}

# Contract operations not yet implemented but preserved per architecture.
DEFERRED_OPERATIONS = {
    "/auth/otp/request",
    "/auth/otp/verify",
    "/conversations/{conversation_id}",
    "/agent/runs/{run_id}/messages",
    "/agent/tools/capabilities",
}


def fail(message: str) -> None:
    print(f"FAIL: {message}", file=sys.stderr)
    sys.exit(1)


def load_yaml(path: Path) -> dict:
    try:
        with path.open(encoding="utf-8") as f:
            return yaml.safe_load(f)
    except FileNotFoundError:
        fail(f"contract file not found: {path}")


def _collect_refs(node, refs: set[str]) -> None:
    if isinstance(node, dict):
        ref = node.get("$ref")
        if isinstance(ref, str):
            refs.add(ref)
        for value in node.values():
            _collect_refs(value, refs)
    elif isinstance(node, list):
        for value in node:
            _collect_refs(value, refs)


def _resolve_local_ref(doc: dict, ref: str):
    if not ref.startswith("#/"):
        fail(f"external or non-local $ref is not allowed: {ref}")
    node = doc
    for raw_token in ref[2:].split("/"):
        token = raw_token.replace("~1", "/").replace("~0", "~")
        if isinstance(node, dict) and token in node:
            node = node[token]
        elif isinstance(node, list):
            try:
                node = node[int(token)]
            except (ValueError, IndexError):
                fail(f"dangling OpenAPI reference: {ref}")
        else:
            fail(f"dangling OpenAPI reference: {ref}")
    return node


def check_yaml_and_refs(doc: dict) -> None:
    """Validate OpenAPI 3.1 structure and resolve every local ``$ref``."""
    if not isinstance(doc, dict):
        fail("OpenAPI document root is not a mapping")
    if not str(doc.get("openapi", "")).startswith("3.1."):
        fail(f"unsupported OpenAPI version (expected 3.1.x): {doc.get('openapi')}")

    try:
        from openapi_spec_validator import validate

        validate(doc)
    except Exception as exc:  # noqa: BLE001 - validation boundary
        fail(f"invalid OpenAPI 3.1 structure: {exc}")

    refs: set[str] = set()
    _collect_refs(doc, refs)
    for ref in sorted(refs):
        _resolve_local_ref(doc, ref)

    print("OpenAPI 3.1 structural validation OK; all local $ref references resolve")


def compare_routes(contract: dict) -> None:
    """Compare actual FastAPI routes against contract paths/methods."""
    from app.core.config import Settings
    from app.main import create_app

    app = create_app(Settings(environment="test", database_url="sqlite+aiosqlite:///:memory:"))
    actual_paths = {}
    for path, ops in app.openapi()["paths"].items():
        if path.startswith("/api/v1"):
            actual_paths[path[len("/api/v1"):]] = ops
        else:
            actual_paths[path] = ops

    contract_paths = contract.get("paths", {})

    missing_contract = []
    undocumented_implemented = []

    # Every contract path should be implemented (or explicitly deferred/excluded).
    for path, ops in contract_paths.items():
        actual_ops = actual_paths.get(path, {})
        if not actual_ops:
            if path in DEFERRED_OPERATIONS:
                continue
            missing_contract.append(path)
        else:
            for method in ops.keys():
                if method in ("parameters", "summary"):
                    continue
                if method not in actual_ops:
                    missing_contract.append(f"{method.upper()} {path}")

    # Every implemented route and method should be documented (or explicitly excluded).
    for path, ops in actual_paths.items():
        if path in INFRA_EXCLUSIONS:
            continue
        if path not in contract_paths:
            undocumented_implemented.append(path)
            continue
        contract_ops = contract_paths[path]
        for method in ops:
            if method in ("parameters", "summary"):
                continue
            if method not in contract_ops:
                undocumented_implemented.append(f"{method.upper()} {path}")

    if missing_contract:
        fail("contract operations not implemented: " + ", ".join(missing_contract))
    if undocumented_implemented:
        fail("implemented routes not documented: " + ", ".join(undocumented_implemented))

    print("route drift check passed")


def main() -> None:
    contract = load_yaml(CONTRACT_PATH)
    check_yaml_and_refs(contract)
    compare_routes(contract)
    print("OpenAPI drift validation completed successfully")


if __name__ == "__main__":
    main()
