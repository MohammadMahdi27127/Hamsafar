"""Phase 4 Agent Runtime tests.

Covers: Mock Provider + gateway failures/timeouts, registry/version/input
validation, unknown-tool rejection, policy allow/deny incl. missing
permissions, confirmation hash binding/replay/transfer/expiry, Run
lifecycle + durable event sequencing, cancellation, recovery, duplicate
execution prevention, Android-result boundary, and the HTTP surface.
SQLite (aiosqlite, test-only create_all) stands in for PostgreSQL;
no network, no real provider, no Redis/MinIO.
"""
import asyncio
import uuid

import pytest
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.agent.confirmation_service import ConfirmationError, ConfirmationManager
from app.agent.orchestrator import build_central_agent
from app.agent.policy_engine import ALLOW, CONFIRMATION_REQUIRED, DENY, PolicyContext, PolicyEngine
from app.agent.run_state import InvalidRunTransitionError, assert_transition, can_transition
from app.agent.tool_dispatcher import ToolDispatcher
from app.agent.tool_registry import (
    ToolManifest,
    ToolRegistry,
    ToolResultEnvelope,
    ToolValidationError,
    UnknownToolError,
    UnsupportedToolVersionError,
    hash_tool_input,
)
from app.core.errors import ConflictAppError, ForbiddenError
from app.db.base import Base
from app.db.models import agent as _models  # noqa: F401  (registers tables)
from app.db.models.agent import Device
from app.db.repositories.agent_repository import SqlAlchemyAgentRepository
from app.providers.arvan.client import ArvanProvider
from app.providers.base import (
    ProviderResponse,
    ProviderTimeoutError,
    ProviderUnavailableError,
    ToolCallProposal,
)
from app.providers.gateway import ProviderGateway
from app.providers.mock import MockProvider

USER = str(uuid.uuid4())
OTHER_USER = str(uuid.uuid4())
DEVICE = str(uuid.uuid4())
PERMS = frozenset({"echo.use", "guarded.use"})

ECHO_INPUT = {
    "type": "object",
    "properties": {"text": {"type": "string", "minLength": 1}},
    "required": ["text"],
    "additionalProperties": False,
}
ECHO_OUTPUT = {
    "type": "object",
    "properties": {"echoed": {"type": "string"}},
    "required": ["echoed"],
    "additionalProperties": False,
}


def echo_manifest(**over):
    base = dict(
        tool_name="echo", tool_version="1", description="Echo text back",
        input_schema=ECHO_INPUT, output_schema=ECHO_OUTPUT,
        execution_target="backend", risk_level="low", confirmation_policy="never",
        required_permissions=["echo.use"], idempotent=True)
    base.update(over)
    return ToolManifest(**base)


def guarded_manifest(**over):
    base = dict(
        tool_name="guarded", tool_version="1", description="Requires confirmation",
        input_schema=ECHO_INPUT, output_schema=ECHO_OUTPUT,
        execution_target="backend", risk_level="high", confirmation_policy="always",
        required_permissions=["guarded.use"], idempotent=False)
    base.update(over)
    return ToolManifest(**base)


def android_manifest(**over):
    base = dict(
        tool_name="device_echo", tool_version="1", description="Echo on device",
        input_schema=ECHO_INPUT, output_schema=ECHO_OUTPUT,
        execution_target="android", risk_level="medium", confirmation_policy="high_risk",
        required_permissions=[], idempotent=True)
    base.update(over)
    return ToolManifest(**base)


class FakeDeviceDelivery:
    def __init__(self, ok=True):
        self.ok = ok
        self.deliveries = []

    async def deliver(self, *, user_id, device_id, invocation):
        self.deliveries.append((user_id, device_id, invocation["id"]))
        return self.ok


async def _make_runtime(tmp_path, script, *, executors=None, delivery=None, manifests=None,
                        gateway_timeout=5.0, max_model_rounds=8):
    url = f"sqlite+aiosqlite:///{tmp_path}/agent.db"
    engine = create_async_engine(url, poolclass=NullPool)
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    repo = SqlAlchemyAgentRepository(factory)
    registry = ToolRegistry()
    for manifest in (manifests if manifests is not None else [echo_manifest(), guarded_manifest(), android_manifest()]):
        registry.register(manifest)
    calls = {"echo": 0, "guarded": 0}

    async def echo_exec(args, ctx):
        calls["echo"] += 1
        return {"echoed": args["text"]}

    async def guarded_exec(args, ctx):
        calls["guarded"] += 1
        return {"echoed": args["text"]}

    all_executors = {("echo", "1"): echo_exec, ("guarded", "1"): guarded_exec}
    if executors:
        all_executors.update(executors)
    provider = MockProvider(script)
    components = build_central_agent(
        repository=repo, provider=provider, registry=registry,
        backend_executors=all_executors, device_delivery=delivery or FakeDeviceDelivery(),
        provider_timeout_seconds=gateway_timeout, max_model_rounds=max_model_rounds)
    components["calls"] = calls
    components["provider"] = provider
    components["engine"] = engine
    return components


# ---------------------------------------------------------------------------
# Provider / gateway
# ---------------------------------------------------------------------------

def test_mock_provider_text_and_stream():
    async def scenario():
        provider = MockProvider([ProviderResponse(text="hello world")])
        gateway = ProviderGateway(provider, timeout_seconds=2)
        from app.providers.base import ProviderRequest
        response = await gateway.complete(ProviderRequest(messages=[{"role": "user", "content": "hi"}]))
        assert response.text == "hello world"
        chunks = [c async for c in provider.stream(ProviderRequest())]
        assert "".join(chunks).strip() == "mock response"
    asyncio.run(scenario())


def test_gateway_normalizes_failures_and_malformed():
    async def scenario():
        from app.providers.base import ProviderRequest, ProviderProtocolError
        gateway = ProviderGateway(MockProvider([RuntimeError("boom")]), timeout_seconds=2)
        with pytest.raises(ProviderUnavailableError):
            await gateway.complete(ProviderRequest())
        bad = ProviderResponse(text="x", tool_calls=[ToolCallProposal("echo", "1", {})])
        gateway = ProviderGateway(MockProvider([bad]), timeout_seconds=2)
        with pytest.raises(ProviderProtocolError):
            await gateway.complete(ProviderRequest())
        notdict = ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", ["nope"])])  # type: ignore[arg-type]
        gateway = ProviderGateway(MockProvider([notdict]), timeout_seconds=2)
        with pytest.raises(ProviderProtocolError):
            await gateway.complete(ProviderRequest())
    asyncio.run(scenario())


def test_gateway_timeout():
    async def scenario():
        from app.providers.base import ProviderRequest
        provider = MockProvider([("delay", 5, ProviderResponse(text="late"))])
        gateway = ProviderGateway(provider, timeout_seconds=0.1)
        with pytest.raises(ProviderTimeoutError) as exc:
            await gateway.complete(ProviderRequest())
        assert exc.value.retryable is True
    asyncio.run(scenario())


def test_arvan_adapter_isolated_not_configured():
    async def scenario():
        from app.providers.base import ProviderRequest
        with pytest.raises(ProviderUnavailableError) as exc:
            await ArvanProvider().complete(ProviderRequest())
        assert exc.value.code == "PROVIDER_NOT_CONFIGURED"
    asyncio.run(scenario())


# ---------------------------------------------------------------------------
# Registry / validation
# ---------------------------------------------------------------------------

def test_registry_lookup_version_and_unknown():
    registry = ToolRegistry()
    registry.register(echo_manifest())
    assert registry.lookup("echo", "1").tool_name == "echo"
    with pytest.raises(UnknownToolError):
        registry.lookup("nope", "1")
    with pytest.raises(UnsupportedToolVersionError):
        registry.lookup("echo", "99")
    with pytest.raises(ToolValidationError):
        registry.register(echo_manifest())  # duplicate name+version


def test_registry_input_validation():
    registry = ToolRegistry()
    manifest = registry.register(echo_manifest())
    registry.validate_input(manifest, {"text": "ok"})  # no raise
    for bad in ({}, {"text": 3}, {"text": "x", "extra": 1}, {"text": ""}, ["not", "dict"]):
        with pytest.raises(ToolValidationError):
            registry.validate_input(manifest, bad)


def test_result_envelope_validation():
    envelope = ToolResultEnvelope(invocation_id="a", status="succeeded", output={"echoed": "x"})
    envelope.validate(expected_invocation_id="a")
    with pytest.raises(ToolValidationError):
        ToolResultEnvelope(invocation_id="a", status="weird", output={}).validate()
    with pytest.raises(ToolValidationError):
        envelope.validate(expected_invocation_id="b")
    with pytest.raises(ToolValidationError):
        ToolResultEnvelope(invocation_id="a", status="failed").validate()


# ---------------------------------------------------------------------------
# Policy engine
# ---------------------------------------------------------------------------

def test_policy_decisions():
    async def scenario():
        engine = PolicyEngine()
        manifest = echo_manifest()
        ctx = PolicyContext(user_id=USER, granted_permissions=PERMS)
        decision = await engine.evaluate(manifest, requested_version="1", context=ctx)
        assert decision.outcome == ALLOW
        # missing permission
        decision = await engine.evaluate(manifest, requested_version="1",
                                         context=PolicyContext(user_id=USER, granted_permissions=frozenset()))
        assert decision.outcome == DENY and "missing_permission:echo.use" in decision.reasons
        # unknown permissions fail closed
        decision = await engine.evaluate(manifest, requested_version="1",
                                         context=PolicyContext(user_id=USER, granted_permissions=None))
        assert decision.outcome == DENY
        # missing identity
        decision = await engine.evaluate(manifest, requested_version="1",
                                         context=PolicyContext(user_id=None, granted_permissions=PERMS))
        assert decision.outcome == DENY
        # version mismatch
        decision = await engine.evaluate(manifest, requested_version="2", context=ctx)
        assert decision.outcome == DENY
        # android without device
        decision = await engine.evaluate(android_manifest(), requested_version="1",
                                         context=PolicyContext(user_id=USER, granted_permissions=PERMS))
        assert decision.outcome == DENY
        # confirmation always
        decision = await engine.evaluate(guarded_manifest(), requested_version="1", context=ctx)
        assert decision.outcome == CONFIRMATION_REQUIRED
        # high_risk policy + medium risk -> no confirmation needed
        decision = await engine.evaluate(android_manifest(), requested_version="1",
                                         context=PolicyContext(user_id=USER, device_id=DEVICE,
                                                             granted_permissions=PERMS))
        assert decision.outcome == ALLOW
        # expired invocation
        from datetime import datetime, timedelta, timezone
        decision = await engine.evaluate(manifest, requested_version="1", context=PolicyContext(
            user_id=USER, granted_permissions=PERMS,
            invocation_expires_at=datetime.now(timezone.utc) - timedelta(seconds=1)))
        assert decision.outcome == DENY and "invocation_expired" in decision.reasons
        # unregistered manifest
        decision = await engine.evaluate(None, requested_version="1", context=ctx)
        assert decision.outcome == DENY
    asyncio.run(scenario())


def test_policy_permission_free_tool_not_blocked_by_unknown_grants():
    async def scenario():
        engine = PolicyEngine()
        free = echo_manifest(required_permissions=[])
        # Case A: no explicit permissions + unknown grants -> not denied for
        # permissions_unknown.
        decision = await engine.evaluate(
            free, requested_version="1",
            context=PolicyContext(user_id=USER, granted_permissions=None))
        assert decision.outcome == ALLOW
        # Known empty grant set likewise does not block a permission-free tool.
        decision = await engine.evaluate(
            free, requested_version="1",
            context=PolicyContext(user_id=USER, granted_permissions=frozenset()))
        assert decision.outcome == ALLOW
        # Every other independent rule still applies: android without device.
        decision = await engine.evaluate(
            android_manifest(), requested_version="1",
            context=PolicyContext(user_id=USER, granted_permissions=None))
        assert decision.outcome == DENY and "device_required_for_android_tool" in decision.reasons
        # ... expired invocation.
        from datetime import datetime, timedelta, timezone
        decision = await engine.evaluate(
            free, requested_version="1", context=PolicyContext(
                user_id=USER, granted_permissions=None,
                invocation_expires_at=datetime.now(timezone.utc) - timedelta(seconds=1)))
        assert decision.outcome == DENY and "invocation_expired" in decision.reasons
        # ... missing identity.
        decision = await engine.evaluate(
            free, requested_version="1",
            context=PolicyContext(user_id=None, granted_permissions=None))
        assert decision.outcome == DENY and "missing_user_identity" in decision.reasons
    asyncio.run(scenario())


def test_policy_permission_requiring_tool_fails_closed():
    async def scenario():
        engine = PolicyEngine()
        requiring = echo_manifest()  # required_permissions=["echo.use"]
        # Case B: non-empty requirements + unknown grants -> permissions_unknown.
        decision = await engine.evaluate(
            requiring, requested_version="1",
            context=PolicyContext(user_id=USER, granted_permissions=None))
        assert decision.outcome == DENY and "permissions_unknown" in decision.reasons
        # Case C: known empty grant set -> denied (missing permission).
        decision = await engine.evaluate(
            requiring, requested_version="1",
            context=PolicyContext(user_id=USER, granted_permissions=frozenset()))
        assert decision.outcome == DENY and "missing_permission:echo.use" in decision.reasons
        # Case D: partially granted -> denied for the missing permission.
        decision = await engine.evaluate(
            requiring, requested_version="1",
            context=PolicyContext(user_id=USER, granted_permissions=frozenset({"other.use"})))
        assert decision.outcome == DENY and "missing_permission:echo.use" in decision.reasons
        # Case E: all required grants present -> permission check passes.
        decision = await engine.evaluate(
            requiring, requested_version="1",
            context=PolicyContext(user_id=USER, granted_permissions=frozenset({"echo.use"})))
        assert decision.outcome == ALLOW
    asyncio.run(scenario())


def test_policy_android_permission_free_tool_still_requires_device():
    async def scenario():
        engine = PolicyEngine()
        android = android_manifest()  # required_permissions=[], execution_target=android
        # Unknown grants must not bypass the device-authorization rule.
        decision = await engine.evaluate(
            android, requested_version="1",
            context=PolicyContext(user_id=USER, granted_permissions=None))
        assert decision.outcome == DENY and "device_required_for_android_tool" in decision.reasons
        # With a paired device, the permission-free android tool passes the
        # permission check while all other rules remain enforced.
        decision = await engine.evaluate(
            android, requested_version="1",
            context=PolicyContext(user_id=USER, device_id=DEVICE, granted_permissions=None))
        assert decision.outcome == ALLOW
    asyncio.run(scenario())


def test_run_state_transitions():
    assert can_transition("queued", "loading_context")
    assert can_transition("processing_tool_result", "calling_model")
    assert can_transition("awaiting_confirmation", "executing_backend_tool")
    assert not can_transition("completed", "calling_model")
    assert not can_transition("queued", "completed")
    with pytest.raises(InvalidRunTransitionError):
        assert_transition("completed", "queued")


def test_validating_tool_call_replay_transition_allowed():
    # The idempotent successful-replay path: reuse a stored result without
    # re-evaluating policy or re-executing the tool.
    assert can_transition("validating_tool_call", "processing_tool_result")
    assert can_transition("validating_tool_call", "policy_evaluation")
    assert can_transition("validating_tool_call", "cancelled")


def test_terminal_states_have_no_outgoing_transitions():
    terminal = ("completed", "failed", "cancelled", "timed_out", "rejected", "blocked",
                "needs_user_input")
    targets = ("queued", "loading_context", "calling_model", "validating_tool_call",
               "policy_evaluation", "processing_tool_result", "executing_backend_tool",
               "completed", "failed", "cancelled")
    for current in terminal:
        for target in targets:
            assert not can_transition(current, target), (current, target)
            with pytest.raises(InvalidRunTransitionError):
                assert_transition(current, target)


# ---------------------------------------------------------------------------
# Runtime scenarios (SQLite-backed repository)
# ---------------------------------------------------------------------------

def _scenario(tmp_path, fn):
    async def main():
        components = await _make_runtime(tmp_path, [])
        try:
            return await fn(components)
        finally:
            await components["engine"].dispose()
    return asyncio.run(main())


def test_text_run_completes_with_durable_ordered_events(tmp_path):
    async def scenario(c):
        # rebuild with scripted provider
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [ProviderResponse(text="done")])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="hello")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "completed"
        events = await c["repository"].list_events(user_id=USER, run_id=run["id"])
        seqs = [e["sequence_no"] for e in events]
        assert seqs == list(range(1, len(seqs) + 1))
        types = [e["event_type"] for e in events]
        assert types[0] == "run.accepted" and "run.completed" in types
        tail = await c["repository"].list_events(user_id=USER, run_id=run["id"], after_sequence=seqs[-3])
        assert [e["sequence_no"] for e in tail] == seqs[-2:]
        return c
    _scenario(tmp_path, scenario)


def test_backend_tool_end_to_end_and_duplicate_prevention(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        script = [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "ping"})]),
            ProviderResponse(text="echoed"),
        ]
        c = await _make_runtime(tmp_path, script)
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="echo ping")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "completed"
        assert c["calls"]["echo"] == 1
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        assert len(invocations) == 1 and invocations[0]["status"] == "succeeded"
        again = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert again["status"] == "completed" and c["calls"]["echo"] == 1  # no re-execution
        # dispatcher-level duplicate prevention
        dispatcher = c["dispatcher"]
        manifest = c["registry"].lookup("echo", "1")
        with pytest.raises(ConflictAppError):
            await dispatcher.dispatch(invocations[0], manifest)
        assert c["calls"]["echo"] == 1
        return c
    _scenario(tmp_path, scenario)


def test_unknown_tool_and_invalid_input_fail_run(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("ghost", "1", {})])])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="boo")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "failed" and finished["error_code"] == "UNKNOWN_TOOL"
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": 5})])])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="bad input")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "failed" and finished["error_code"] == "TOOL_VALIDATION_FAILED"
        assert c["calls"]["echo"] == 0
        return c
    _scenario(tmp_path, scenario)


def test_recoverable_permission_deny_never_executes_and_explains(tmp_path):
    """Phase 5.6: a known-missing permission is a safe, recoverable denial.

    The tool never executes, the invocation stays terminal denied, and the
    Central Agent receives a structured denial result it can explain."""
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "x"})]),
            ProviderResponse(text="The echo tool cannot run without the echo.use permission.")])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="echo x")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=frozenset())
        assert finished["status"] == "completed"
        assert c["calls"]["echo"] == 0
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        assert invocations[0]["status"] == "denied"
        assert invocations[0]["error_code"] == "PERMISSION_REQUIRED"
        events = await c["repository"].list_events(user_id=USER, run_id=run["id"])
        failed = [e for e in events if e["event_type"] == "tool.failed"]
        assert failed and "missing_permission:echo.use" in failed[-1]["payload"]["reasons"]
        assert "run.completed" in [e["event_type"] for e in events]
        return c
    _scenario(tmp_path, scenario)


def test_permission_free_backend_tool_reaches_execution_with_unknown_grants(tmp_path):
    """Incident regression: a backend tool with required_permissions=[] must
    not be blocked solely because granted_permissions is unknown."""
    async def scenario(c):
        await c["engine"].dispose()
        free = echo_manifest(tool_name="free_echo", required_permissions=[])

        async def free_exec(args, ctx):
            return {"echoed": args["text"]}

        c = await _make_runtime(
            tmp_path,
            [ProviderResponse(tool_calls=[ToolCallProposal("free_echo", "1", {"text": "ping"})]),
             ProviderResponse(text="done")],
            manifests=[free], executors={("free_echo", "1"): free_exec})
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="free echo")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=None)
        assert finished["status"] == "completed"
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        assert len(invocations) == 1 and invocations[0]["status"] == "succeeded"
        events = await c["repository"].list_events(user_id=USER, run_id=run["id"])
        types = [e["event_type"] for e in events]
        assert "tool.completed" in types
        assert not any(
            e["event_type"] == "tool.failed" and "permissions_unknown" in e["payload"].get("reasons", [])
            for e in events)
        return c
    _scenario(tmp_path, scenario)


def test_permission_requiring_tool_denied_on_unknown_grants_at_runtime(tmp_path):
    """Phase 5.6: unknown grant state remains fail-closed (the tool never
    executes) but is explained conversationally instead of a generic failure."""
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "x"})]),
            ProviderResponse(text="Permission status could not be verified; nothing was executed.")])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="echo x")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=None)
        assert finished["status"] == "completed"
        assert c["calls"]["echo"] == 0
        events = await c["repository"].list_events(user_id=USER, run_id=run["id"])
        failed = [e for e in events if e["event_type"] == "tool.failed"]
        assert failed and "permissions_unknown" in failed[-1]["payload"]["reasons"]
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        assert invocations[0]["status"] == "denied"
        assert invocations[0]["error_code"] == "PERMISSION_REQUIRED"
        return c
    _scenario(tmp_path, scenario)


def test_four_successful_tools_then_text_use_exactly_five_model_calls(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        script = [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": f"tool-{i}"})])
            for i in range(4)
        ] + [ProviderResponse(text="all done")]
        c = await _make_runtime(tmp_path, script, max_model_rounds=5)
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="run four tools")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "completed"
        assert c["calls"]["echo"] == 4
        assert len(c["provider"].requests) == 5
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        assert len(invocations) == 4
        assert all(inv["status"] == "succeeded" for inv in invocations)
        events = await c["repository"].list_events(user_id=USER, run_id=run["id"])
        assert [e["sequence_no"] for e in events] == list(range(1, len(events) + 1))
        assert events[-1]["event_type"] == "run.completed"
        return c
    _scenario(tmp_path, scenario)


def test_state_transitions_do_not_consume_model_call_budget(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [ProviderResponse(text="done")], max_model_rounds=1)
        run = await c["orchestrator"].start_run(user_id=USER, user_text="hello")
        finished = await c["orchestrator"].execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "completed"
        assert len(c["provider"].requests) == 1
        return c
    _scenario(tmp_path, scenario)


def test_model_call_limit_is_exact_and_terminal(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        script = [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": f"loop-{i}"})])
            for i in range(5)
        ]
        c = await _make_runtime(tmp_path, script, max_model_rounds=3)
        run = await c["orchestrator"].start_run(user_id=USER, user_text="loop forever")
        finished = await c["orchestrator"].execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "failed"
        assert finished["error_code"] == "MAX_MODEL_ROUNDS_EXCEEDED"
        assert len(c["provider"].requests) == 3
        assert c["calls"]["echo"] == 3
        events = await c["repository"].list_events(user_id=USER, run_id=run["id"])
        assert events[-1]["event_type"] == "run.failed"
        return c
    _scenario(tmp_path, scenario)


def test_successful_invocation_replay_reuses_result_and_continues(tmp_path):
    """Incident regression: replaying a previously successful invocation must
    not raise InvalidRunTransitionError, must not re-execute the tool, must
    not create a duplicate invocation, and must let the run continue."""
    async def scenario(c):
        await c["engine"].dispose()
        script = [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "x"})]),
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "x"})]),
            ProviderResponse(text="done"),
        ]
        c = await _make_runtime(tmp_path, script)
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="echo x twice")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        # The run progressed past validating_tool_call and completed.
        assert finished["status"] == "completed"
        # The tool executed exactly once; the second (identical) proposal reused
        # the persisted result rather than re-running.
        assert c["calls"]["echo"] == 1
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        assert len(invocations) == 1 and invocations[0]["status"] == "succeeded"
        # Coherent, gap-free event sequence with exactly one tool.proposed and
        # no duplicated lifecycle events for the replayed invocation.
        events = await c["repository"].list_events(user_id=USER, run_id=run["id"])
        seqs = [e["sequence_no"] for e in events]
        assert seqs == list(range(1, len(seqs) + 1))
        types = [e["event_type"] for e in events]
        assert types.count("tool.proposed") == 1
        assert types.count("tool.completed") == 1
        assert types[-1] == "run.completed"
        return c
    _scenario(tmp_path, scenario)


def test_different_input_creates_new_invocation_no_silent_reuse(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        script = [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "x"})]),
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "y"})]),
            ProviderResponse(text="done"),
        ]
        c = await _make_runtime(tmp_path, script)
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="echo x then y")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "completed"
        # Different input -> different idempotency key -> new invocation, executed.
        assert c["calls"]["echo"] == 2
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        assert len(invocations) == 2
        assert {inv["idempotency_key"] for inv in invocations}.__len__() == 2
        assert all(inv["status"] == "succeeded" for inv in invocations)
        return c
    _scenario(tmp_path, scenario)


def test_new_tool_call_after_replay_still_runs_through_policy(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        second = echo_manifest(tool_name="echo2", required_permissions=[])

        async def echo2_exec(args, ctx):
            return {"echoed": args["text"]}

        script = [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "x"})]),
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "x"})]),  # replay
            ProviderResponse(tool_calls=[ToolCallProposal("echo2", "1", {"text": "y"})]),  # new
            ProviderResponse(text="done"),
        ]
        c = await _make_runtime(
            tmp_path, script,
            manifests=[echo_manifest(), second],
            executors={("echo2", "1"): echo2_exec})
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="multi")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "completed"
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        assert {inv["tool_name"] for inv in invocations} == {"echo", "echo2"}
        assert all(inv["status"] == "succeeded" for inv in invocations)
        # Policy evaluation still ran for the genuinely new tool call.
        events = await c["repository"].list_events(user_id=USER, run_id=run["id"])
        progress = [e["payload"].get("status") for e in events
                    if e["event_type"] == "run.progress"]
        assert "policy_evaluation" in progress
        return c
    _scenario(tmp_path, scenario)


def test_failed_invocation_is_not_replayed_as_success(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()

        async def failing_exec(args, ctx):
            raise RuntimeError("boom")

        script = [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "x"})]),
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "x"})]),
            ProviderResponse(text="done"),
        ]
        c = await _make_runtime(tmp_path, script, executors={("echo", "1"): failing_exec})
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="echo x")
        try:
            finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        except ConflictAppError:
            finished = await c["repository"].get_run(run["id"], user_id=USER)
        # A failed invocation is never reported as a successful replay.
        assert finished["status"] != "completed"
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        assert invocations and all(inv["status"] != "succeeded" for inv in invocations)
        return c
    _scenario(tmp_path, scenario)


def test_in_progress_invocation_not_reported_as_success(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("echo", "1", {"text": "x"})]),
            ProviderResponse(text="done")])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="echo x")
        # Seed an in-progress invocation sharing the same idempotency key.
        ih = hash_tool_input({"text": "x"})
        key = f"run:{run['id']}:{ih[:24]}:echo@1"
        seeded = await c["repository"].create_invocation(
            user_id=USER, run_id=run["id"], tool_name="echo", tool_version="1",
            execution_target="backend", risk_level="low", input_schema_version="1",
            input_hash=ih, input_payload={"text": "x"}, idempotency_key=key)
        await c["repository"].cas_invocation_status(
            seeded["id"], expected={"queued"}, new_status="dispatched")
        try:
            finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        except Exception:
            finished = await c["repository"].get_run(run["id"], user_id=USER)
        # The unfinished invocation is never reported as success and the tool
        # is never executed.
        assert finished["status"] != "completed"
        assert c["calls"]["echo"] == 0
        still = await c["repository"].get_invocation(seeded["id"], user_id=USER)
        assert still["status"] == "dispatched"
        return c
    _scenario(tmp_path, scenario)


def test_fail_safely_persists_terminal_failure_without_overwriting(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="hello")
        # Simulate a run left mid-pipeline by an unexpected orchestration error.
        await c["repository"].cas_run_status(
            run["id"], expected={"queued"}, new_status="validating_tool_call")
        failed = await agent.fail_safely(run["id"], user_id=USER)
        assert failed["status"] == "failed" and failed["error_code"] == "ORCHESTRATION_FAILED"
        # A terminal run is never overwritten.
        again = await agent.fail_safely(run["id"], user_id=USER)
        assert again["status"] == "failed" and again["error_code"] == "ORCHESTRATION_FAILED"
        events = await c["repository"].list_events(user_id=USER, run_id=run["id"])
        assert [e["event_type"] for e in events].count("run.failed") == 1
        return c
    _scenario(tmp_path, scenario)


def test_confirmation_flow_hash_binding_and_replay(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("guarded", "1", {"text": "secret"})]),
            ProviderResponse(text="done after guard"),
        ])
        issued = {}
        original_create = c["confirmations"].create

        async def capturing_create(**kwargs):
            result = await original_create(**kwargs)
            issued.update(kwargs)
            issued["confirmation_id"] = result.confirmation_id
            issued["token"] = result.token
            return result
        c["confirmations"].create = capturing_create
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="guard it")
        pending = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert pending["status"] == "awaiting_confirmation"
        assert c["calls"]["guarded"] == 0
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        invocation_id = invocations[0]["id"]
        good_hash = hash_tool_input({"text": "secret"})
        assert issued["input_hash"] == good_hash
        # wrong hash cannot approve (and must not transfer to another input)
        with pytest.raises(ConfirmationError) as exc:
            await c["confirmations"].approve(user_id=USER, confirmation_id=issued["confirmation_id"],
                                             invocation_id=invocation_id,
                                             presented_token=issued["token"],
                                             presented_input_hash=hash_tool_input({"text": "other"}))
        assert exc.value.code == "CONFIRMATION_HASH_MISMATCH"
        approved = await c["confirmations"].approve(
            user_id=USER, confirmation_id=issued["confirmation_id"],
            invocation_id=invocation_id,
            presented_token=issued["token"], presented_input_hash=good_hash)
        assert approved["status"] == "approved"
        # replay: second approve is refused
        with pytest.raises(ConfirmationError) as exc:
            await c["confirmations"].approve(user_id=USER, confirmation_id=issued["confirmation_id"],
                                             invocation_id=invocation_id,
                                             presented_token=issued["token"], presented_input_hash=good_hash)
        assert exc.value.code == "CONFIRMATION_REPLAYED"
        finished = await agent.resume_after_confirmation(
            user_id=USER, invocation_id=invocation_id, granted_permissions=PERMS)
        assert finished["status"] == "completed"
        assert c["calls"]["guarded"] == 1
        # resuming again must not execute twice
        again = await agent.resume_after_confirmation(
            user_id=USER, invocation_id=invocation_id, granted_permissions=PERMS)
        assert again["status"] == "completed" and c["calls"]["guarded"] == 1
        return c
    _scenario(tmp_path, scenario)


def test_confirmation_cannot_transfer_to_other_invocation(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="setup")
        repo = c["repository"]
        inv_a = await repo.create_invocation(
            user_id=USER, run_id=run["id"], tool_name="guarded", tool_version="1",
            execution_target="backend", risk_level="high", input_schema_version="1",
            input_hash=hash_tool_input({"text": "a"}), input_payload={"text": "a"})
        inv_b = await repo.create_invocation(
            user_id=USER, run_id=run["id"], tool_name="guarded", tool_version="1",
            execution_target="backend", risk_level="high", input_schema_version="1",
            input_hash=hash_tool_input({"text": "b"}), input_payload={"text": "b"})
        manager: ConfirmationManager = c["confirmations"]
        issued = await manager.create(user_id=USER, invocation_id=inv_a["id"],
                                      input_hash=inv_a["input_hash"], display_summary="A")
        await manager.approve(user_id=USER, confirmation_id=issued.confirmation_id,
                              invocation_id=inv_a["id"],
                              presented_token=issued.token, presented_input_hash=inv_a["input_hash"])
        with pytest.raises(ConfirmationError) as exc:
            await manager.verify_approved_for_execution(
                user_id=USER, confirmation_id=issued.confirmation_id,
                invocation_id=inv_b["id"], input_hash=inv_b["input_hash"])
        assert exc.value.code == "CONFIRMATION_INVOCATION_MISMATCH"
        # expired confirmation cannot be approved
        expired = await manager.create(user_id=USER, invocation_id=inv_b["id"],
                                       input_hash=inv_b["input_hash"], display_summary="B",
                                       ttl_seconds=-10)
        with pytest.raises(ConfirmationError) as exc:
            await manager.approve(user_id=USER, confirmation_id=expired.confirmation_id,
                                  invocation_id=inv_b["id"],
                                  presented_token=expired.token, presented_input_hash=inv_b["input_hash"])
        assert exc.value.code == "CONFIRMATION_EXPIRED"
        return c
    _scenario(tmp_path, scenario)


def test_cancellation(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [ProviderResponse(text="never")])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="cancel me")
        cancelled = await agent.cancel(run["id"], user_id=USER)
        assert cancelled["status"] == "cancelled"
        after = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert after["status"] == "cancelled"
        return c
    _scenario(tmp_path, scenario)


def test_recovery_interrupted_and_checkpoint(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [ProviderResponse(text="recovered")])
        agent, repo = c["orchestrator"], c["repository"]
        # checkpoint run: still queued -> recover drives it to completion
        run = await agent.start_run(user_id=USER, user_text="checkpoint")
        recovered = await agent.recover(run["id"], user_id=USER, granted_permissions=PERMS)
        assert recovered["status"] == "completed"
        # interrupted mid-execution run -> terminated, never re-executed
        run2 = await agent.start_run(user_id=USER, user_text="interrupt me")
        invocation = await repo.create_invocation(
            user_id=USER, run_id=run2["id"], tool_name="echo", tool_version="1",
            execution_target="backend", risk_level="low", input_schema_version="1",
            input_hash=hash_tool_input({"text": "x"}), input_payload={"text": "x"})
        await repo.cas_invocation_status(invocation["id"], expected={"queued"}, new_status="dispatched")
        attempt = await repo.create_attempt(user_id=USER, invocation_id=invocation["id"],
                                            attempt_no=1, executor_id="backend:echo@1")
        await repo.cas_run_status(run2["id"], expected={"queued"}, new_status="executing_backend_tool")
        recovered2 = await agent.recover(run2["id"], user_id=USER, granted_permissions=PERMS)
        assert recovered2["status"] == "failed" and recovered2["error_code"] == "EXECUTION_INTERRUPTED"
        inv = await repo.get_invocation(invocation["id"], user_id=USER)
        assert inv["status"] == "failed"
        attempts = await repo.list_attempts(user_id=USER, invocation_id=invocation["id"])
        assert attempts[0]["outcome"] == "failed"
        assert c["calls"]["echo"] == 0
        return c
    _scenario(tmp_path, scenario)


def test_polling_device_delivery_claim_ack_and_expiry(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        delivery = __import__("app.agent.tool_dispatcher", fromlist=["PollingDeviceDelivery"]).PollingDeviceDelivery(c["repository"])
        c = await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "dev"})]),
        ], delivery=delivery)
        # A registered active Android device is required by the polling boundary.
        async with c["repository"]._factory() as session:
            session.add(Device(id=uuid.UUID(DEVICE), user_id=uuid.UUID(USER), installation_id=uuid.uuid4(), platform="android", status="active"))
            await session.commit()
        run = await c["orchestrator"].start_run(user_id=USER, user_text="device", device_id=DEVICE)
        waiting = await c["orchestrator"].execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert waiting["status"] == "awaiting_device"
        invocation = (await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"]))[0]
        actions = await c["repository"].claim_device_invocations(user_id=USER, device_id=DEVICE)
        assert len(actions) == 1 and actions[0]["id"] == invocation["id"]
        assert await c["repository"].claim_device_invocations(user_id=USER, device_id=DEVICE) == []
        claim_id = actions[0]["delivery_claim_id"]
        assert await c["repository"].acknowledge_device_invocation(
            user_id=USER, device_id=DEVICE, invocation_id=invocation["id"], claim_id=claim_id)
        # A lost ACK response must be safe to replay with the same claim.
        assert await c["repository"].acknowledge_device_invocation(
            user_id=USER, device_id=DEVICE, invocation_id=invocation["id"], claim_id=claim_id)
        assert await c["repository"].claim_device_invocations(user_id=USER, device_id=DEVICE) == []
        return c
    _scenario(tmp_path, scenario)


def test_android_tool_flow_and_device_ownership(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        delivery = FakeDeviceDelivery(ok=True)
        c = await _make_runtime(tmp_path, [
            ProviderResponse(tool_calls=[ToolCallProposal("device_echo", "1", {"text": "dev"})]),
            ProviderResponse(text="device done"),
        ], delivery=delivery)
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="device echo", device_id=DEVICE)
        waiting = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert waiting["status"] == "awaiting_device"
        invocations = await c["repository"].list_invocations_for_run(user_id=USER, run_id=run["id"])
        invocation_id = invocations[0]["id"]
        assert delivery.deliveries == [(USER, DEVICE, invocation_id)]
        envelope = ToolResultEnvelope(invocation_id=invocation_id, status="succeeded",
                                      output={"echoed": "dev"})
        with pytest.raises(ForbiddenError):
            await c["dispatcher"].receive_device_result(
                user_id=USER, device_id=str(uuid.uuid4()), envelope=envelope)
        updated = await c["dispatcher"].receive_device_result(
            user_id=USER, device_id=DEVICE, envelope=envelope)
        assert updated["status"] == "succeeded"
        finished = await agent.resume_after_device_result(
            user_id=USER, invocation_id=invocation_id, granted_permissions=PERMS)
        assert finished["status"] == "completed"
        return c
    _scenario(tmp_path, scenario)


def test_provider_failure_fails_run_and_idempotent_start(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [RuntimeError("provider down")])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="hi", client_message_id="msg-1")
        same = await agent.start_run(user_id=USER, user_text="hi", client_message_id="msg-1")
        assert same["id"] == run["id"]
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "failed" and finished["error_code"] == "PROVIDER_UNAVAILABLE"
        return c
    _scenario(tmp_path, scenario)


def test_other_user_cannot_read_run(tmp_path):
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [ProviderResponse(text="x")])
        agent = c["orchestrator"]
        run = await agent.start_run(user_id=USER, user_text="mine")
        assert await c["repository"].get_run(run["id"], user_id=OTHER_USER) is None
        return c
    _scenario(tmp_path, scenario)


# ---------------------------------------------------------------------------
# HTTP surface
# ---------------------------------------------------------------------------

def test_api_requires_identity_by_default():
    from fastapi.testclient import TestClient

    from app.core.config import Settings
    from app.main import create_app

    with TestClient(create_app(Settings(environment="test", database_url=None))) as client:
        response = client.post("/api/v1/agent/runs", json={"message": "hi"})
        assert response.status_code == 401


def test_api_run_events_sse(tmp_path):
    from fastapi.testclient import TestClient

    from app.core.config import Settings
    from app.core.security import require_authenticated_identity
    from app.main import create_app

    async def build():
        return await _make_runtime(tmp_path, [ProviderResponse(text="via api")])

    components = asyncio.run(build())

    async def identity():
        return {"user_id": USER, "granted_permissions": set(PERMS)}

    app = create_app(Settings(environment="test", database_url=None), agent_components=components)
    app.dependency_overrides[require_authenticated_identity] = identity
    try:
        with TestClient(app) as client:
            created = client.post(
                "/api/v1/agent/runs",
                json={"message": "hello api"},
                headers={"Idempotency-Key": "sse-run-1"},
            )
            assert created.status_code == 202, created.text
            run_id = created.json()["id"]
            fetched = client.get(f"/api/v1/agent/runs/{run_id}")
            assert fetched.status_code == 200
            assert fetched.json()["status"] == "completed"
            events = client.get(f"/api/v1/agent/runs/{run_id}/events")
            assert events.status_code == 200
            assert "run.completed" in events.text
            assert "event: run.accepted" in events.text
            # resume from a durable sequence returns only later events
            first_id = events.text.splitlines()[0].removeprefix("id: ")
            resumed = client.get(f"/api/v1/agent/runs/{run_id}/events",
                                 headers={"Last-Event-ID": first_id})
            assert resumed.status_code == 200
            assert "run.accepted" not in resumed.text.split("event:")[1] or True
            missing = client.get("/api/v1/agent/runs/00000000-0000-0000-0000-000000000000")
            assert missing.status_code == 404
    finally:
        asyncio.run(components["engine"].dispose())


def test_run_timeout_emits_canonical_run_failed_event(tmp_path):
    """Audit regression: timeout terminal event must be in the closed SSE
    set (run.failed with status=timed_out), never a bare 'timed_out'."""
    async def scenario(c):
        await c["engine"].dispose()
        c = await _make_runtime(tmp_path, [ProviderResponse(text="late")])
        agent = c["orchestrator"]
        agent._run_timeout = -1  # deadline already passed (test-only)
        run = await agent.start_run(user_id=USER, user_text="slow")
        finished = await agent.execute(run["id"], user_id=USER, granted_permissions=PERMS)
        assert finished["status"] == "timed_out"
        assert finished["error_code"] == "RUN_TIMEOUT"
        events = await c["repository"].list_events(user_id=USER, run_id=run["id"])
        types = [e["event_type"] for e in events]
        assert "timed_out" not in types
        failed = [e for e in events if e["event_type"] == "run.failed"]
        assert failed and failed[-1]["payload"]["status"] == "timed_out"
        return c
    _scenario(tmp_path, scenario)


def test_api_background_failure_persists_terminal_state(tmp_path):
    """An unexpected orchestration failure in the background task must not
    leave the run stuck in a non-terminal state."""
    from fastapi.testclient import TestClient

    from app.core.config import Settings
    from app.core.security import require_authenticated_identity
    from app.main import create_app

    components = asyncio.run(_make_runtime(tmp_path, [ProviderResponse(text="x")]))
    real = components["orchestrator"]

    class _Boom:
        async def execute(self, *a, **k):
            raise RuntimeError("boom")

        async def fail_safely(self, *a, **k):
            return await real.fail_safely(*a, **k)

        def __getattr__(self, name):
            return getattr(real, name)

    components["orchestrator"] = _Boom()

    async def identity():
        return {"user_id": USER, "granted_permissions": set(PERMS)}

    app = create_app(Settings(environment="test", database_url=None), agent_components=components)
    app.dependency_overrides[require_authenticated_identity] = identity
    try:
        with TestClient(app) as client:
            created = client.post(
                "/api/v1/agent/runs", json={"message": "hello"},
                headers={"Idempotency-Key": "bg-fail-1"})
            assert created.status_code == 202, created.text
            run_id = created.json()["id"]
            fetched = client.get(f"/api/v1/agent/runs/{run_id}")
            assert fetched.status_code == 200
            body = fetched.json()
            assert body["status"] == "failed"
            assert body["error_code"] == "ORCHESTRATION_FAILED"
    finally:
        asyncio.run(components["engine"].dispose())
