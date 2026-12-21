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


def check_yaml_and_refs(doc: dict) -> None:
    """Validate YAML structure and resolve all local $ref references."""
    if not isinstance(doc, dict):
        fail("OpenAPI document root is not a mapping")
    if doc.get("openapi", "").split(".")[0] != "3":
        fail(f"unsupported OpenAPI version: {doc.get('openapi')}")

    components = doc.get("components", {})
    schemas = components.get("schemas", {})
    params = components.get("parameters", {})
    responses = components.get("responses", {})

    text = CONTRACT_PATH.read_text(encoding="utf-8")
    import re

    schema_refs = set(re.findall(r"\$ref: '#/components/schemas/([A-Za-z0-9_]+)'", text))
    param_refs = set(re.findall(r"\$ref: '#/components/parameters/([A-Za-z0-9_]+)'", text))
    response_refs = set(re.findall(r"\$ref: '#/components/responses/([A-Za-z0-9_]+)'", text))

    missing = []
    for ref in sorted(schema_refs):
        if ref not in schemas:
            missing.append(f"schema {ref}")
    for ref in sorted(param_refs):
        if ref not in params:
            missing.append(f"parameter {ref}")
    for ref in sorted(response_refs):
        if ref not in responses:
            missing.append(f"response {ref}")

    if missing:
        fail("dangling OpenAPI references: " + ", ".join(missing))
    print("YAML parse OK; all local $ref references resolve")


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

    # Every implemented route should be documented (or explicitly excluded).
    for path, ops in actual_paths.items():
        if path in INFRA_EXCLUSIONS:
            continue
        if path not in contract_paths:
            undocumented_implemented.append(path)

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
