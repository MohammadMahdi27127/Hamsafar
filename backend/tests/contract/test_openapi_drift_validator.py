"""Regression tests for the OpenAPI drift validator (Phase 4).

These tests prove that ``backend/tools/validate_openapi_drift.py`` detects
drift and respects allowed exclusions / deferred operations.
"""
from __future__ import annotations

import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent.parent / "backend"))

import tools.validate_openapi_drift as vod
from tools.validate_openapi_drift import compare_routes, load_yaml

CONTRACT_PATH = vod.CONTRACT_PATH


def _load_contract() -> dict:
    return load_yaml(CONTRACT_PATH)


def test_real_contract_passes_validation():
    """The unmodified canonical contract must pass drift validation."""
    contract = _load_contract()
    # compare_routes calls sys.exit(1) on failure; passing means no exception.
    compare_routes(contract)


def test_missing_route_is_detected():
    """Removing a contract path that the app implements triggers failure."""
    contract = _load_contract()
    del contract["paths"]["/storage"]
    with pytest.raises(SystemExit):
        compare_routes(contract)


def test_extra_route_is_detected():
    """A contract path absent from the app triggers failure."""
    contract = _load_contract()
    contract["paths"]["/fake/path"] = {"get": {}}
    with pytest.raises(SystemExit):
        compare_routes(contract)


def test_unexpected_method_is_detected():
    """A contract method the app does not implement triggers failure."""
    contract = _load_contract()
    # /storage only has 'get' in the app; add 'delete' to its contract entry.
    contract["paths"]["/storage"]["delete"] = {}
    with pytest.raises(SystemExit):
        compare_routes(contract)


def test_unresolved_nested_reference_is_detected():
    """A dangling $ref anywhere in the contract fails check_yaml_and_refs."""
    bad_yaml = """openapi: 3.1.0
info:
  title: Test
  version: "0.1.0"
paths:
  /x:
    get:
      responses:
        '200':
          description: OK
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/DoesNotExist'
components:
  schemas:
    RealSchema:
      type: object
"""
    bad_doc = vod.yaml.safe_load(bad_yaml)
    with pytest.raises(SystemExit):
        vod.check_yaml_and_refs(bad_doc)


def test_invalid_openapi_structure_is_detected():
    """A structurally invalid OpenAPI 3.1 document fails validation."""
    bad_doc = {
        "openapi": "3.1.0",
        "info": {"title": "Missing Version"},
        "paths": {},
    }
    with pytest.raises(SystemExit):
        vod.check_yaml_and_refs(bad_doc)


def test_openapi_31_requirement_is_enforced():
    """The contract must remain OpenAPI 3.1.x."""
    doc = _load_contract()
    doc["openapi"] = "3.0.3"
    with pytest.raises(SystemExit):
        vod.check_yaml_and_refs(doc)


def test_extra_implemented_method_is_detected():
    """An extra implemented method on a documented path is drift."""
    contract = _load_contract()
    del contract["paths"]["/memory/{user_id}/items/{item_id}/reject"]["put"]
    with pytest.raises(SystemExit):
        compare_routes(contract)


def test_deferred_operations_are_skipped():
    """Paths in DEFERRED_OPERATIONS do not trigger failure when absent."""
    contract = _load_contract()
    # These paths are in DEFERRED_OPERATIONS and absent from the app.
    for deferred_path in list(vod.DEFERRED_OPERATIONS):
        contract["paths"][deferred_path] = {"get": {}}
    # The rest of the contract matches the app, so validation should pass.
    compare_routes(contract)
