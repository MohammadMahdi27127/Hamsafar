"""Confirmation display-summary security tests (Stage A).

The confirmation card is the user's authoritative review point. These tests
pin the redaction rules (credentials, secrets, raw content), the bounded
rendering of long/nested/array arguments, the explicit "hidden/omitted"
markers, and the guarantee that the summary is display-only: the dispatched
arguments and their hash are never altered by summary generation.
"""
from __future__ import annotations

from types import SimpleNamespace

from app.agent.orchestrator import _confirmation_display_summary
from app.agent.tool_registry import hash_tool_input


def _manifest(tool_name: str = "guarded", version: str = "1",
              target: str = "backend") -> SimpleNamespace:
    return SimpleNamespace(tool_name=tool_name, tool_version=version,
                           execution_target=target)


def test_credentials_and_secrets_are_redacted():
    summary = _confirmation_display_summary(_manifest(), {
        "token": "tok_live_123",
        "access_token": "eyJhbGciOi.payload.sig",
        "password": "hunter2",
        "api_key": "sk-very-secret",
        "authorization": "Bearer abc.def",
        "user": "ali",
    })
    for secret in ("tok_live_123", "eyJhbGciOi.payload.sig", "hunter2",
                   "sk-very-secret", "Bearer abc.def"):
        assert secret not in summary
    assert summary.count("«محرمانه»") >= 5
    # Non-sensitive context stays visible.
    assert "user=ali" in summary


def test_raw_content_keys_are_redacted_but_filters_stay_visible():
    summary = _confirmation_display_summary(
        _manifest("sms.read_messages", target="android"),
        {"body": "سلام، رمز ورود شما ۱۲۳۴ است", "content": "raw", "sender_contains": "912345"},
    )
    assert "رمز ورود" not in summary
    assert "body=«محرمانه»" in summary
    assert "content=«محرمانه»" in summary
    # Filter phrases are needed to understand the operation and stay visible.
    assert "sender_contains=912345" in summary


def test_long_values_are_bounded_with_explicit_marker():
    long_value = "x" * 500
    summary = _confirmation_display_summary(_manifest(), {"note": long_value})
    assert long_value not in summary
    assert "… (+" in summary
    assert "نویسه" in summary
    assert len(summary) <= 400


def test_nested_objects_are_depth_limited_and_marked():
    summary = _confirmation_display_summary(_manifest(), {
        "outer": {"inner": {"deeper": {"deepest": "hidden-by-depth"}}},
        "level": {"a": 1},
    })
    assert "hidden-by-depth" not in summary
    assert "{…}" in summary
    assert "a=1" in summary


def test_arrays_are_bounded_and_marked():
    summary = _confirmation_display_summary(_manifest(), {
        "packages": [f"com.example.app{i}" for i in range(9)],
        "empty": [],
    })
    assert "com.example.app0" in summary
    assert "com.example.app8" not in summary
    assert "(+4 مورد نمایش داده نشده)" in summary
    assert "empty=[]" in summary


def test_missing_or_malformed_arguments_are_safe():
    for arguments in (None, {}, "not-a-mapping", 42, ["list"]):
        summary = _confirmation_display_summary(_manifest(), arguments)
        assert "guarded@1" in summary
        assert "«محرمانه»" not in summary or isinstance(arguments, str)
        assert summary  # never empty


def test_operation_label_and_identity_are_shown():
    known = _confirmation_display_summary(
        _manifest("scanner.open_app", target="android"), {"package_name": "com.example.app"})
    assert "اجرای برنامه" in known
    assert "scanner.open_app@1" in known
    assert "android" in known
    assert "package_name=com.example.app" in known

    unknown = _confirmation_display_summary(_manifest("unmapped.tool"), {"x": 1})
    assert "unmapped.tool@1" in unknown  # canonical id never disappears


def test_summary_never_alters_execution_input_or_hash():
    arguments = {
        "token": "tok_live_123",
        "packages": ["com.example.app0", "com.example.app1"],
        "nested": {"a": 1},
    }
    before = dict(arguments)
    before_hash = hash_tool_input(arguments)
    _confirmation_display_summary(_manifest(), arguments)
    assert arguments == before
    assert hash_tool_input(arguments) == before_hash


def test_redaction_happens_before_display_truncation():
    # A short secret near the end of a long payload must still be redacted;
    # truncation cannot be relied on to hide it.
    arguments = {f"k{i}": "v" * 10 for i in range(30)}
    arguments["token"] = "SECRET_AT_THE_END"
    summary = _confirmation_display_summary(_manifest(), arguments)
    assert "SECRET_AT_THE_END" not in summary
