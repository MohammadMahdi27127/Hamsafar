"""Tool input/output JSON-Schema validation (Phase 4).

Uses ``jsonschema`` when available; otherwise falls back to a deterministic
subset validator supporting the constructs used by registered tool schemas
(type, required, properties, additionalProperties, items, enum/const,
numeric bounds, string length/pattern, allOf/anyOf/oneOf, local $ref).
Either path returns a list of human-readable error strings (never values
echoed from secrets-bearing payloads beyond field names).
"""
from __future__ import annotations

import re

try:  # optional acceleration; correctness does not depend on it
    import jsonschema as _jsonschema
except ImportError:  # pragma: no cover - exercised by hermes env only
    _jsonschema = None


def _type_check(instance, expected: str) -> bool:
    if expected == "object":
        return isinstance(instance, dict)
    if expected == "array":
        return isinstance(instance, list)
    if expected == "string":
        return isinstance(instance, str)
    if expected == "integer":
        return isinstance(instance, int) and not isinstance(instance, bool)
    if expected == "number":
        return isinstance(instance, (int, float)) and not isinstance(instance, bool)
    if expected == "boolean":
        return isinstance(instance, bool)
    if expected == "null":
        return instance is None
    return True  # unknown type keyword: do not invent a failure


def _resolve_ref(ref: str, root: dict) -> dict | None:
    if not ref.startswith("#/"):
        return None
    node: object = root
    for part in ref[2:].split("/"):
        part = part.replace("~1", "/").replace("~0", "~")
        if not isinstance(node, dict) or part not in node:
            return None
        node = node[part]
    return node if isinstance(node, dict) else None


def _validate_subset(instance, schema, root: dict, path: str, errors: list[str]) -> None:
    if not isinstance(schema, dict):
        return
    if "$ref" in schema:
        resolved = _resolve_ref(str(schema["$ref"]), root)
        if resolved is None:
            errors.append(f"{path}: unresolvable $ref {schema['$ref']!r}")
            return
        _validate_subset(instance, resolved, root, path, errors)
        # sibling keywords still apply
        schema = {k: v for k, v in schema.items() if k != "$ref"}
        if not schema:
            return
    if "const" in schema and instance != schema["const"]:
        errors.append(f"{path}: does not equal the required constant")
    if "enum" in schema and instance not in schema["enum"]:
        errors.append(f"{path}: value is not one of the allowed enum values")
    expected = schema.get("type")
    if expected is not None:
        expected_types = expected if isinstance(expected, list) else [expected]
        if not any(_type_check(instance, t) for t in expected_types):
            errors.append(f"{path}: expected type {expected_types}")
            return  # deeper checks would be noise
    if isinstance(instance, dict):
        for key in schema.get("required", []) or []:
            if key not in instance:
                errors.append(f"{path}.{key}: required property is missing")
        properties = schema.get("properties", {}) or {}
        additional = schema.get("additionalProperties", True)
        for key, value in instance.items():
            if key in properties:
                _validate_subset(value, properties[key], root, f"{path}.{key}", errors)
            elif additional is False:
                errors.append(f"{path}.{key}: additional property is not allowed")
            elif isinstance(additional, dict):
                _validate_subset(value, additional, root, f"{path}.{key}", errors)
        if isinstance(schema.get("minProperties"), int) and len(instance) < schema["minProperties"]:
            errors.append(f"{path}: fewer than {schema['minProperties']} properties")
        if isinstance(schema.get("maxProperties"), int) and len(instance) > schema["maxProperties"]:
            errors.append(f"{path}: more than {schema['maxProperties']} properties")
    if isinstance(instance, list):
        items_schema = schema.get("items")
        if isinstance(items_schema, dict):
            for i, item in enumerate(instance):
                _validate_subset(item, items_schema, root, f"{path}[{i}]", errors)
        if isinstance(schema.get("minItems"), int) and len(instance) < schema["minItems"]:
            errors.append(f"{path}: fewer than {schema['minItems']} items")
        if isinstance(schema.get("maxItems"), int) and len(instance) > schema["maxItems"]:
            errors.append(f"{path}: more than {schema['maxItems']} items")
    if isinstance(instance, str):
        if isinstance(schema.get("minLength"), int) and len(instance) < schema["minLength"]:
            errors.append(f"{path}: shorter than minLength {schema['minLength']}")
        if isinstance(schema.get("maxLength"), int) and len(instance) > schema["maxLength"]:
            errors.append(f"{path}: longer than maxLength {schema['maxLength']}")
        pattern = schema.get("pattern")
        if isinstance(pattern, str) and not re.search(pattern, instance):
            errors.append(f"{path}: does not match required pattern")
    if isinstance(instance, (int, float)) and not isinstance(instance, bool):
        if isinstance(schema.get("minimum"), (int, float)) and instance < schema["minimum"]:
            errors.append(f"{path}: below minimum {schema['minimum']}")
        if isinstance(schema.get("maximum"), (int, float)) and instance > schema["maximum"]:
            errors.append(f"{path}: above maximum {schema['maximum']}")
        if isinstance(schema.get("exclusiveMinimum"), (int, float)) and instance <= schema["exclusiveMinimum"]:
            errors.append(f"{path}: at or below exclusiveMinimum {schema['exclusiveMinimum']}")
        if isinstance(schema.get("exclusiveMaximum"), (int, float)) and instance >= schema["exclusiveMaximum"]:
            errors.append(f"{path}: at or above exclusiveMaximum {schema['exclusiveMaximum']}")
    for key in ("allOf",):
        subs = schema.get(key)
        if isinstance(subs, list):
            for sub in subs:
                _validate_subset(instance, sub, root, path, errors)
    for key, want_any in (("anyOf", True), ("oneOf", False)):
        subs = schema.get(key)
        if isinstance(subs, list) and subs:
            matches = 0
            for sub in subs:
                probe: list[str] = []
                _validate_subset(instance, sub, root, path, probe)
                if not probe:
                    matches += 1
            if want_any and matches == 0:
                errors.append(f"{path}: matches none of anyOf")
            if not want_any and matches != 1:
                errors.append(f"{path}: must match exactly one of oneOf (matched {matches})")


def validate_against_schema(instance, schema: dict) -> list[str]:
    """Return validation errors ([] == valid). Never raises on bad input."""
    if not isinstance(schema, dict):
        return ["schema: tool schema is not an object"]
    if _jsonschema is not None:
        try:
            validators_mod = getattr(_jsonschema, "validators")
            validator_cls = validators_mod.validator_for(schema)
            validator = validator_cls(schema)
            return [f"{'.'.join(str(p) for p in err.absolute_path) or '$'}: {err.message}" for err in validator.iter_errors(instance)]
        except Exception:
            pass  # fall through to subset validator
    errors: list[str] = []
    _validate_subset(instance, schema, schema, "$", errors)
    return errors
