"""Tool Dispatcher (Phase 4, §61).

Executes *already-authorized* invocations only — registry lookup, input
validation, policy evaluation and (when required) confirmation all happen
before dispatch, in the orchestrator. The dispatcher itself:

- backend tools: runs the registered executor callable with a timeout,
  under an execution attempt record, validates the output envelope +
  output schema, and records the outcome;
- android tools: hands the invocation to the injected device-delivery
  boundary (the backend never touches Android directly — §10) and later
  accepts the device result through ``receive_device_result`` with full
  envelope/output validation and device-ownership checks;
- duplicate execution prevention: dispatch is gated by an invocation
  CAS (queued/awaiting_confirmation → dispatched) so the same invocation
  can never execute twice, even under retries/concurrency;
- cancellation is cooperative: ``cancel_event`` is checked before and
  after execution; a cancelled backend call that already produced output
  is recorded as cancelled-attempt/completed-invocation race-safe via CAS.

Model-generated code/SQL/shell is never executed here: executors are
server-registered Python callables keyed by (tool_name, tool_version).
"""
from __future__ import annotations

import asyncio
import logging
from datetime import datetime, timedelta, timezone
from collections.abc import Awaitable, Callable
from typing import Protocol

from app.agent.tool_registry import (
    ToolManifest,
    ToolRegistry,
    ToolRegistryError,
    ToolResultEnvelope,
)
from app.core.errors import ConflictAppError, ForbiddenError, NotFoundAppError
from app.db.models.agent import _now

DEVICE_ACTION_TTL_SECONDS = 10 * 60

logger = logging.getLogger(__name__)

# Backend executor signature: (arguments, context) -> output dict
BackendExecutor = Callable[[dict, dict], Awaitable[dict]]

DISPATCHABLE_FROM = ("queued", "awaiting_confirmation")


class DeviceDelivery(Protocol):
    """Authenticated, durable boundary to an Android device.

    The current transport is database-backed polling. ``deliver`` therefore
    validates that the target device is still an active Android device and
    accepts the already-persisted invocation for retrieval by that device.
    It never executes Android code and it never reports success for an
    unknown or revoked device.
    """

    async def deliver(self, *, user_id: str, device_id: str, invocation: dict) -> bool:
        ...


class PollingDeviceDelivery:
    """Source-of-truth delivery boundary for authenticated Android polling.

    ToolInvocation is the durable queue item. The receiver later fetches only
    invocations owned by the authenticated device while their AgentRun is in
    ``awaiting_device``. No broker or second action table is needed.
    """

    def __init__(self, repository):
        self._repo = repository

    async def deliver(self, *, user_id: str, device_id: str, invocation: dict) -> bool:
        run = await self._repo.get_run(invocation["run_id"], user_id=user_id)
        if run is None or str(run.get("device_id") or "") != str(device_id):
            return False
        device = await self._repo.get_device(user_id=user_id, device_id=device_id)
        return bool(device and device.get("status") == "active" and device.get("platform") == "android")


class DeviceDeliveryUnavailable:
    """Compatibility fallback for isolated runtimes that did not configure delivery."""

    async def deliver(self, *, user_id: str, device_id: str, invocation: dict) -> bool:
        return False


class ToolDispatcher:
    def __init__(self, *, registry: ToolRegistry, repository,
                 backend_executors: dict[tuple[str, str], BackendExecutor] | None = None,
                 device_delivery: DeviceDelivery | None = None,
                 default_timeout_seconds: float = 30.0):
        self._registry = registry
        self._repo = repository
        self._executors = dict(backend_executors or {})
        self._device_delivery = device_delivery or DeviceDeliveryUnavailable()
        self._default_timeout = default_timeout_seconds

    def register_backend_executor(self, tool_name: str, tool_version: str, executor: BackendExecutor) -> None:
        self._executors[(tool_name, tool_version)] = executor

    async def _claim(self, invocation: dict) -> bool:
        """queued/awaiting_confirmation -> dispatched, exactly once."""
        return await self._repo.cas_invocation_status(
            invocation["id"], expected=set(DISPATCHABLE_FROM), new_status="dispatched",
            fields={"started_at": _now()})

    async def _confirmation_is_authorized(
        self, invocation: dict, *, approved_at: datetime | None = None,
    ) -> bool:
        """Require the authoritative confirmation before dispatching.

        The normal CentralAgent path verifies this through ConfirmationManager
        before calling the dispatcher. This second repository-level guard is
        intentional: it prevents an accidental direct dispatcher caller from
        turning an ``awaiting_confirmation`` invocation into an authorized
        backend or Android execution.
        """
        if invocation.get("status") != "awaiting_confirmation":
            return True
        confirmation = await self._repo.get_confirmation_by_invocation(
            invocation["id"], user_id=invocation["user_id"])
        if confirmation is None or confirmation.get("status") != "approved":
            return False
        if confirmation.get("bound_input_hash") != invocation.get("input_hash"):
            return False
        expires_at = confirmation.get("expires_at")
        if isinstance(expires_at, str):
            try:
                expires_at = datetime.fromisoformat(expires_at)
            except ValueError:
                return False
        if expires_at is not None:
            if expires_at.tzinfo is None:
                expires_at = expires_at.replace(tzinfo=timezone.utc)
            now = _now()
            if expires_at <= now:
                # The confirmation endpoint already performed the strict
                # check. Honor only that exact atomic decision timestamp for
                # the immediate continuation window; never treat an arbitrary
                # caller-supplied old timestamp as proof.
                if approved_at is None or approved_at.tzinfo is None:
                    return False
                responded_at = confirmation.get("responded_at")
                if isinstance(responded_at, str):
                    try:
                        responded_at = datetime.fromisoformat(responded_at)
                    except ValueError:
                        return False
                if responded_at is None:
                    return False
                if responded_at.tzinfo is None:
                    responded_at = responded_at.replace(tzinfo=timezone.utc)
                # Only the exact timestamp committed by the atomic backend
                # decision can bridge a millisecond expiry race. A caller
                # supplied timestamp that merely falls within the grace window
                # is not proof of approval.
                if approved_at != responded_at:
                    return False
                if approved_at >= expires_at or abs((now - approved_at).total_seconds()) > 5.0:
                    return False
        return True

    async def dispatch(self, invocation: dict, manifest: ToolManifest, *,
                       cancel_event: asyncio.Event | None = None,
                       confirmation_verified_at: datetime | None = None) -> ToolResultEnvelope:
        """Dispatch one authorized backend invocation. Returns the envelope;
        raises ConflictAppError if the invocation was already dispatched
        (duplicate-execution prevention)."""
        if not await self._confirmation_is_authorized(
            invocation, approved_at=confirmation_verified_at):
            raise ConflictAppError(
                "Invocation has not completed the authoritative confirmation lifecycle.")
        if not await self._claim(invocation):
            raise ConflictAppError(
                "Invocation has already been dispatched and will not execute again.",
                details=[{"field": "invocation_id", "value": str(invocation["id"])}],
            )
        executor = self._executors.get((manifest.tool_name, manifest.tool_version))
        attempt_no = await self._repo.next_attempt_no(invocation_id=invocation["id"])
        attempt = await self._repo.create_attempt(
            user_id=invocation["user_id"], invocation_id=invocation["id"],
            attempt_no=attempt_no, executor_id=f"backend:{manifest.tool_name}@{manifest.tool_version}",
            outcome="started")
        if executor is None:
            await self._repo.finish_attempt(attempt["id"], outcome="failed",
                                            error_code="NO_EXECUTOR_REGISTERED",
                                            safe_error="No backend executor is registered for this tool.")
            await self._repo.cas_invocation_status(
                invocation["id"], expected={"dispatched"}, new_status="failed",
                fields={"finished_at": _now(), "error_code": "NO_EXECUTOR_REGISTERED"})
            return ToolResultEnvelope(invocation_id=invocation["id"], status="failed",
                                      error_code="NO_EXECUTOR_REGISTERED",
                                      error_message="No backend executor is registered for this tool.")
        if cancel_event is not None and cancel_event.is_set():
            await self._repo.finish_attempt(attempt["id"], outcome="cancelled", error_code="CANCELLED")
            await self._repo.cas_invocation_status(
                invocation["id"], expected={"dispatched"}, new_status="cancelled",
                fields={"finished_at": _now(), "error_code": "CANCELLED"})
            return ToolResultEnvelope(invocation_id=invocation["id"], status="failed", error_code="CANCELLED")
        timeout = manifest.timeout_seconds or self._default_timeout
        arguments = invocation.get("input_payload") or {}
        context = {
            "user_id": invocation["user_id"],
            "run_id": invocation["run_id"],
            "invocation_id": invocation["id"],
            "attempt_no": attempt_no,
        }
        try:
            output = await asyncio.wait_for(executor(dict(arguments), context), timeout=timeout)
        except asyncio.TimeoutError:
            await self._repo.finish_attempt(attempt["id"], outcome="timeout", error_code="TOOL_TIMEOUT",
                                            safe_error="Tool execution timed out.")
            await self._repo.cas_invocation_status(
                invocation["id"], expected={"dispatched"}, new_status="failed",
                fields={"finished_at": _now(), "error_code": "TOOL_TIMEOUT"})
            return ToolResultEnvelope(invocation_id=invocation["id"], status="failed", error_code="TOOL_TIMEOUT")
        except Exception as exc:  # executor bug/failure -> normalized failed envelope
            logger.warning("tool_executor_failed tool=%s type=%s", manifest.tool_name, type(exc).__name__)
            await self._repo.finish_attempt(attempt["id"], outcome="failed", error_code="TOOL_EXECUTION_FAILED",
                                            safe_error=f"Tool executor failed ({type(exc).__name__}).")
            await self._repo.cas_invocation_status(
                invocation["id"], expected={"dispatched"}, new_status="failed",
                fields={"finished_at": _now(), "error_code": "TOOL_EXECUTION_FAILED"})
            return ToolResultEnvelope(invocation_id=invocation["id"], status="failed",
                                      error_code="TOOL_EXECUTION_FAILED")
        # Validate output against manifest schema before recording success.
        try:
            assert isinstance(output, dict), "executor output must be a dict"
            self._registry.validate_output(manifest, output)
        except (ToolRegistryError, AssertionError) as exc:
            await self._repo.finish_attempt(attempt["id"], outcome="failed", error_code="INVALID_TOOL_OUTPUT",
                                            safe_error="Tool output failed schema validation.")
            await self._repo.cas_invocation_status(
                invocation["id"], expected={"dispatched"}, new_status="failed",
                fields={"finished_at": _now(), "error_code": "INVALID_TOOL_OUTPUT"})
            return ToolResultEnvelope(invocation_id=invocation["id"], status="failed",
                                      error_code="INVALID_TOOL_OUTPUT",
                                      error_message=str(getattr(exc, "message", exc)))
        cancelled_midway = cancel_event is not None and cancel_event.is_set()
        await self._repo.finish_attempt(attempt["id"], outcome="cancelled" if cancelled_midway else "succeeded",
                                        error_code="CANCELLED" if cancelled_midway else None)
        moved = await self._repo.cas_invocation_status(
            invocation["id"], expected={"dispatched"}, new_status="succeeded" if not cancelled_midway else "cancelled",
            fields={"finished_at": _now(), "output_payload": output,
                    "output_schema_version": manifest.tool_version,
                    "error_code": "CANCELLED" if cancelled_midway else None})
        if not moved:  # lost a race (e.g. recovery marked it interrupted)
            return ToolResultEnvelope(invocation_id=invocation["id"], status="failed",
                                      error_code="EXECUTION_INTERRUPTED")
        return ToolResultEnvelope(invocation_id=invocation["id"], status="succeeded", output=output)

    async def dispatch_to_device(self, invocation: dict, manifest: ToolManifest, *,
                                 device_id: str,
                                 confirmation_verified_at: datetime | None = None) -> bool:
        """Claim the invocation and hand it to the device-delivery boundary.
        Returns True if delivery was accepted by the transport boundary."""
        if not await self._confirmation_is_authorized(
            invocation, approved_at=confirmation_verified_at):
            raise ConflictAppError(
                "Invocation has not completed the authoritative confirmation lifecycle.")
        if not await self._claim(invocation):
            raise ConflictAppError("Invocation has already been dispatched and will not execute again.")
        attempt_no = await self._repo.next_attempt_no(invocation_id=invocation["id"])
        await self._repo.create_attempt(
            user_id=invocation["user_id"], invocation_id=invocation["id"], attempt_no=attempt_no,
            executor_id=f"android:{device_id}", outcome="started",
            metadata={"tool_name": manifest.tool_name, "tool_version": manifest.tool_version})
        # The invocation row is the durable polling queue item. Set the expiry
        # before asking the transport to accept it so a process crash cannot
        # create an unbounded action.
        await self._repo.cas_invocation_status(
            invocation["id"], expected={"dispatched"}, new_status="dispatched",
            fields={"device_action_expires_at": _now() + timedelta(seconds=DEVICE_ACTION_TTL_SECONDS),
                    "delivery_claim_id": None, "delivery_claimed_at": None,
                    "delivery_claim_expires_at": None, "delivery_acknowledged_at": None})
        delivered = await self._device_delivery.deliver(
            user_id=invocation["user_id"], device_id=device_id, invocation=invocation)
        if not delivered:
            await self._repo.cas_invocation_status(
                invocation["id"], expected={"dispatched"}, new_status="failed",
                fields={"finished_at": _now(), "error_code": "DEVICE_UNREACHABLE"})
            return False
        # invocation remains 'dispatched' until the device result arrives;
        # the run sits in awaiting_device meanwhile.
        return True

    async def receive_device_result(self, *, user_id: str, device_id: str,
                                    envelope: ToolResultEnvelope,
                                    claim_id: str | None = None) -> dict:
        """Validate + record an Android tool result. Device must own the
        invocation's run; envelope/status/output are fully validated."""
        invocation = await self._repo.get_invocation(envelope.invocation_id, user_id=user_id)
        if invocation is None:
            raise NotFoundAppError("Invocation not found.")
        run = await self._repo.get_run(invocation["run_id"], user_id=user_id)
        if run is None or str(run.get("device_id") or "") != str(device_id):
            raise ForbiddenError("Device does not own this invocation.")
        expected_claim = invocation.get("delivery_claim_id")
        if expected_claim is not None and claim_id != expected_claim:
            raise ConflictAppError("Device result does not match the active delivery claim.")
        if invocation["status"] != "dispatched":
            terminal_matches = (
                invocation["status"] == "succeeded" and envelope.status == "succeeded"
                and invocation.get("output_payload") == envelope.output
            ) or (
                invocation["status"] == "failed" and envelope.status == "failed"
                and invocation.get("error_code") == envelope.error_code
            )
            if terminal_matches:
                return invocation
            raise ConflictAppError(
                f"Invocation is not awaiting a device result (status={invocation['status']!r}).")
        manifest = self._registry.lookup(invocation["tool_name"], invocation["tool_version"])
        self._registry.validate_result_envelope(
            manifest, envelope, expected_invocation_id=invocation["id"])
        attempts = await self._repo.list_attempts(user_id=user_id, invocation_id=invocation["id"])
        open_attempt = next((a for a in attempts if a["outcome"] == "started"), None)
        if envelope.status == "succeeded":
            if open_attempt:
                await self._repo.finish_attempt(open_attempt["id"], outcome="succeeded")
            await self._repo.cas_invocation_status(
                invocation["id"], expected={"dispatched"}, new_status="succeeded",
                fields={"finished_at": _now(), "output_payload": envelope.output,
                        "output_schema_version": manifest.tool_version,
                        "delivery_acknowledged_at": None})
        else:
            if open_attempt:
                await self._repo.finish_attempt(open_attempt["id"], outcome="failed",
                                                error_code=envelope.error_code or "DEVICE_TOOL_FAILED",
                                                safe_error=envelope.error_message)
            await self._repo.cas_invocation_status(
                invocation["id"], expected={"dispatched"}, new_status="failed",
                fields={"finished_at": _now(), "error_code": envelope.error_code or "DEVICE_TOOL_FAILED",
                        "delivery_acknowledged_at": None})
        updated = await self._repo.get_invocation(invocation["id"], user_id=user_id)
        assert updated is not None
        return updated

