"""Central Agent orchestrator (Phase 4) — the single Central Agent.

Planner/Scanner are capabilities (tools), never separate agents. This
orchestrator owns the canonical §58.1 Run lifecycle and is the only
component allowed to: call the provider (via gateway), validate proposed
tool calls (registry), evaluate policy, create invocations/confirmations,
and dispatch tools. Durable run state lives only in PostgreSQL (via the
repository); every transition is CAS-guarded and every step appends a
durable ``agent_run_events`` record that SSE later replays — no
in-memory source of truth (the in-process cancel-event registry is a
cooperative hint only; the DB status always wins).

Checkpoint/recovery boundary (Phase 4): runs in queued/loading_context
restart cleanly; runs in processing_tool_result resume via the recorded
tool result; runs in awaiting_confirmation resume via an approved
confirmation; runs in awaiting_device resume via the device result.
Runs interrupted mid-call/mid-execution (calling_model … executing_*)
are marked EXECUTION_INTERRUPTED and terminated — tool execution is
never blindly retried, so duplicate execution is impossible.

ARCH-CONFLICT-12 HOLD (clarification): the architect has not yet decided
how a clarification request relates to the canonical state machine.
Handling is therefore isolated in ``_handle_clarification_hold``: it
records the event and stops the run in ``needs_user_input`` WITHOUT
implementing any continuation/resume semantics. Nothing downstream
depends on this interpretation.

ARCH-CONFLICT-14 HOLD: no conversation versioning anywhere here.

One tool call is processed per model round in Phase 4 (deterministic,
bounded by ``max_model_rounds``); additional proposals in the same
response are ignored rather than guessing batching semantics.
"""
from __future__ import annotations

import asyncio
import logging
import uuid
from collections.abc import Mapping
from datetime import datetime, timedelta, timezone

from app.agent.confirmation_service import ConfirmationError, ConfirmationManager
from app.agent.context_builder import ContextBuilder
from app.agent.conversation_manager import ConversationManager
from app.agent.policy_engine import ALLOW, CONFIRMATION_REQUIRED, DENY, PolicyContext, PolicyEngine
from app.agent.run_state import RunStatus, assert_transition, is_terminal
from app.agent.tool_dispatcher import ToolDispatcher
from app.agent.tool_registry import (
    ToolRegistry,
    ToolRegistryError,
    ToolResultEnvelope,
    hash_tool_input,
)
from app.core.errors import ConflictAppError, NotFoundAppError
from app.db.models.agent import _now
from app.providers.base import ProviderError
from app.providers.gateway import ProviderGateway

logger = logging.getLogger(__name__)

NON_TERMINAL = {s.value for s in RunStatus if s not in (
    RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED,
    RunStatus.TIMED_OUT, RunStatus.REJECTED, RunStatus.BLOCKED, RunStatus.NEEDS_USER_INPUT,
)}

# Phase 5.6: narrowly-scoped, safe categories of policy denial that may be
# returned to the Central Agent as a terminal tool result so the model can
# explain the situation to the user in natural language. Security denials
# (unknown tools, expired invocations, missing device, version mismatch,
# confirmation bypass attempts, ...) keep the existing hard-deny behavior;
# nothing here changes whether a tool may execute.
#
# reason prefix -> (error_code, safe user-facing explanation)
_PERMISSION_DENIAL_RECOVERY: dict[str, tuple[str, str]] = {
    "capability_denied": (
        "PERMISSION_DENIED",
        "The required Android permission was denied, so the operation was not executed.",
    ),
    "capability_unsupported": (
        "UNSUPPORTED_CAPABILITY",
        "This device does not support the capability required by the requested operation.",
    ),
    "missing_permission": (
        "PERMISSION_REQUIRED",
        "The required Android permission has not been granted yet, so the operation was not executed.",
    ),
    "permissions_unknown": (
        "PERMISSION_REQUIRED",
        "The device permission state could not be verified, so the operation was not executed.",
    ),
}
_RECOVERABLE_DENIAL_CODES = frozenset(code for code, _ in _PERMISSION_DENIAL_RECOVERY.values())


def _permission_denial_recovery(reasons) -> tuple[str, str] | None:
    """Map an all-permission denial to ``(error_code, safe_message)``.

    Returns ``None`` (hard deny) when any reason is not a known permission /
    capability category: a mixed or security denial must stay terminal.
    """
    if not reasons:
        return None
    mapped: tuple[str, str] | None = None
    for reason in reasons:
        entry = _PERMISSION_DENIAL_RECOVERY.get(str(reason).split(":", 1)[0])
        if entry is None:
            return None
        if mapped is None:
            mapped = entry
    return mapped


_REDACTED = "«محرمانه»"
_MAX_SUMMARY_CHARS = 400
_MAX_VALUE_CHARS = 80
_MAX_ITEMS = 5
_MAX_DEPTH = 2

# Key-name signals that a value must never be displayed verbatim: credentials,
# tokens, secrets and similar authorization material.
_SENSITIVE_KEY_TOKENS = frozenset({
    "token", "secret", "password", "passwd", "credential", "credentials",
    "authorization", "auth", "apikey", "api_key", "otp", "pin", "cookie",
    "signature", "session", "privatekey", "private",
})
# Exact keys that carry raw extracted content (message bodies / text payloads).
# These are never needed verbatim to understand the operation. Filter-style
# keys such as ``body_contains`` or ``sender_contains`` are user-supplied
# search phrases and stay visible.
_CONTENT_KEYS = frozenset({
    "body", "content", "raw", "raw_body", "raw_text", "message_body",
    "sms_body", "text_content", "message_content",
})
# Persian operation labels for the user-facing confirmation card. Unknown tools
# keep their canonical id so the user still sees exactly what will run.
_OPERATION_LABELS = {
    "scanner.open_app": "اجرای برنامه",
    "scanner.open_app_settings": "باز کردن تنظیمات برنامه",
    "sms.read_messages": "خواندن پیامک‌ها",
    "scanner.get_usage_stats": "بررسی آمار استفاده از برنامه‌ها",
    "scanner.find_large_files": "جستجوی فایل‌های بزرگ",
    "scanner.find_old_files": "جستجوی فایل‌های قدیمی",
    "scanner.get_device_info": "دریافت اطلاعات دستگاه",
    "scanner.list_installed_apps": "فهرست برنامه‌های نصب‌شده",
    "planner.create_task_proposal": "ساخت پیش‌نویس کار",
}


def _key_is_sensitive(key: str) -> bool:
    normalized = key.strip().lower().replace("-", "_")
    if normalized in _CONTENT_KEYS or normalized in _SENSITIVE_KEY_TOKENS:
        return True
    return any(part in _SENSITIVE_KEY_TOKENS for part in normalized.split("_"))


def _render_scalar(value) -> str:
    if isinstance(value, bool):
        return "true" if value else "false"
    if value is None:
        return "null"
    if isinstance(value, (int, float)):
        return str(value)
    text = str(value).replace("\r", " ").replace("\n", " ").strip()
    if len(text) > _MAX_VALUE_CHARS:
        return f"{text[:_MAX_VALUE_CHARS]}… (+{len(text) - _MAX_VALUE_CHARS} نویسه)"
    return text


def _render_argument(key: str, value, depth: int) -> str:
    if _key_is_sensitive(key):
        return _REDACTED
    if isinstance(value, Mapping):
        if depth >= _MAX_DEPTH:
            return "{…}"
        return _render_mapping(value, depth + 1)
    if isinstance(value, (list, tuple)):
        if depth >= _MAX_DEPTH:
            return "[…]"
        items = [str(_render_argument(str(index), item, depth + 1)) for index, item in enumerate(list(value)[:_MAX_ITEMS])]
        rendered = "، ".join(items)
        remaining = len(value) - _MAX_ITEMS
        if remaining > 0:
            rendered = f"{rendered} … (+{remaining} مورد نمایش داده نشده)"
        return f"[{rendered}]"
    return _render_scalar(value)


def _render_mapping(arguments: Mapping, depth: int = 0) -> str:
    parts: list[str] = []
    for key in sorted(arguments, key=lambda item: str(item)):
        rendered = _render_argument(str(key), arguments[key], depth)
        parts.append(f"{key}={rendered}")
    return "; ".join(parts)


def _confirmation_display_summary(manifest, arguments) -> str:
    """User-facing confirmation summary: operation + redacted parameters.

    The confirmation card is the authoritative review point for the sensitive
    operation, so it shows the (Persian) operation label, the canonical tool
    identity/target and the operation parameters. Safety comes from explicit
    redaction of credentials/secrets/raw content and from marking every
    shortened or omitted value — never from truncating the rendered string.
    The summary is display-only: the dispatched input payload and its hash are
    the untouched original arguments.
    """
    label = _OPERATION_LABELS.get(manifest.tool_name, manifest.tool_name)
    header = f"{label} ({manifest.tool_name}@{manifest.tool_version}, {manifest.execution_target})"
    try:
        rendered = _render_mapping(arguments if isinstance(arguments, Mapping) else {})
    except Exception:
        rendered = ""
    if not rendered:
        rendered = "بدون پارامتر اضافه"
    summary = f"{header}: {rendered}"
    if len(summary) > _MAX_SUMMARY_CHARS:
        summary = summary[:_MAX_SUMMARY_CHARS] + "…"
    return summary


class CentralAgent:
    def __init__(self, *, repository, gateway: ProviderRegistry,
                 registry: ToolRegistry,
                 policy_engine: PolicyEngine, dispatcher: ToolDispatcher,
                 confirmation_manager: ConfirmationManager,
                 conversation_manager: ConversationManager,
                 context_builder: ContextBuilder,
                 max_model_rounds: int = 8, run_timeout_seconds: float = 300.0,
                 memory_repo=None, memory_service=None):
        self._repo = repository
        self._gateway = gateway
        self._registry = registry
        self._policy = policy_engine
        self._dispatcher = dispatcher
        self._confirmations = confirmation_manager
        self._conversations = conversation_manager
        self._context_builder = context_builder
        self._max_rounds = max_model_rounds
        self._run_timeout = run_timeout_seconds
        # Legacy argument accepted for compatibility only; retrieval always
        # goes through MemoryService when configured.
        self._memory_repo = memory_repo
        self._memory_service = memory_service
        self._cancel_events: dict[str, asyncio.Event] = {}

    # -- creation ------------------------------------------------------------
    async def accept_run(self, *, user_id: str, user_text: str, device_id: str | None = None,
                         conversation_id: str | None = None, client_message_id: str | None = None,
                         idempotency_key: str | None = None,
                         prompt_version: str | None = None) -> tuple[dict, bool]:
        """Durably accept a run or replay the original accepted response."""
        await self._repo.ensure_user(user_id)
        key = idempotency_key or client_message_id or str(uuid.uuid4())
        return await self._repo.accept_run(
            user_id=user_id, user_text=user_text, idempotency_key=key,
            conversation_id=conversation_id, device_id=device_id,
            prompt_version=prompt_version, provider_name=self._gateway.provider_name)

    async def start_run(self, *, user_id: str, user_text: str, device_id: str | None = None,
                        conversation_id: str | None = None, client_message_id: str | None = None,
                        idempotency_key: str | None = None,
                        prompt_version: str | None = None) -> dict:
        run, _ = await self.accept_run(
            user_id=user_id, user_text=user_text, device_id=device_id,
            conversation_id=conversation_id, client_message_id=client_message_id,
            idempotency_key=idempotency_key, prompt_version=prompt_version)
        return run

    # -- main drive loop -------------------------------------------------------
    async def execute(self, run_id: str, *, user_id: str,
                      granted_permissions: frozenset[str] | None = None,
                      capability_states: Mapping[str, str] | None = None) -> dict:
        run = await self._must_get_run(run_id, user_id)
        if is_terminal(run["status"]):
            return run
        if run["status"] in ("awaiting_confirmation", "awaiting_device"):
            return run  # waiting on an external decision/result; use resume_*
        return await self._drive(run, granted_permissions=granted_permissions,
                                 capability_states=capability_states)

    async def _get_memory_items(self, user_id: str, query: str | None = None) -> list[dict]:
        """Return bounded, relevant memory items via the domain service.

        The orchestrator never queries the memory repository directly. Only
        sanitized metadata/content is returned; the Context Builder wraps it
        as untrusted data. Memory failures degrade to no memory injection.
        """
        if self._memory_service is None:
            return []
        try:
            if hasattr(self._memory_service, "retrieve_relevant_items"):
                items = await self._memory_service.retrieve_relevant_items(
                    user_id, query=query, limit=10,
                )
                return list(items or [])[:10]
            # Compatibility for injected service doubles exposing list_items.
            raw_items = await self._memory_service.list_items(user_id)
            if isinstance(raw_items, dict):
                raw_items = raw_items.get("items", [])
            memory_items: list[dict] = []
            for item in list(raw_items or [])[:10]:
                if isinstance(item, dict):
                    content = item.get("content")
                    if content:
                        memory_items.append({
                            "id": str(item.get("id", "")),
                            "content": str(content)[:500],
                            "memory_type": item.get("memory_type", ""),
                            "activation_mode": item.get("activation_mode", "explicit"),
                            "confirmation_status": item.get("confirmation_status", "confirmed"),
                            "source_type": item.get("source_type", ""),
                        })
                else:
                    content = getattr(item, "content", None)
                    if content:
                        memory_items.append({
                            "id": str(getattr(item, "id", "")),
                            "content": str(content)[:500],
                            "memory_type": getattr(item, "memory_type", ""),
                            "activation_mode": getattr(item, "activation_mode", "explicit"),
                            "confirmation_status": getattr(
                                item, "confirmation_status", "confirmed"
                            ),
                            "source_type": getattr(item, "source_type", ""),
                        })
            return memory_items
        except Exception:
            logger.exception("memory_context_fetch_failed user=%s", user_id)
            return []

    async def _drive(self, run: dict, *, granted_permissions: frozenset[str] | None,
                      capability_states: Mapping[str, str] | None = None,
                      tool_results: list[dict] | None = None) -> dict:
        user_id = run["user_id"]
        cancel_event = self._cancel_events.setdefault(run["id"], asyncio.Event())
        deadline = _now() + timedelta(seconds=self._run_timeout)
        results: list[dict] = list(tool_results or [])
        model_calls = 0
        while True:
            run = await self._must_get_run(run["id"], user_id)
            if is_terminal(run["status"]):
                return run
            if cancel_event.is_set() or run["status"] == "cancelled":
                return run
            if _now() > deadline and run["status"] not in ("queued",):
                await self._fail_run(run, "timed_out", "RUN_TIMEOUT", "run.failed")
                return await self._must_get_run(run["id"], user_id)
            # --- context ---
            if run["status"] == "queued":
                await self._transition(run, "loading_context", "run.started",
                                       {"status": "loading_context"}, fields={"started_at": _now()})
                continue
            if run["status"] == "loading_context":
                await self._transition(run, "calling_model", "run.progress", {"status": "calling_model"})
                continue
            if run["status"] == "processing_tool_result":
                await self._transition(run, "calling_model", "run.progress", {"status": "calling_model"})
                continue
            if run["status"] != "calling_model":
                # Mid-pipeline states are only reached via recover(); execute()
                # from a fresh run never lands here. Fail closed if it does.
                await self._fail_run(run, "failed", "EXECUTION_INTERRUPTED", "run.failed")
                return await self._must_get_run(run["id"], user_id)
            # --- model round ---
            # Count only actual provider calls. Lifecycle transitions and tool
            # result processing must not consume the model-call budget.
            if model_calls >= self._max_rounds:
                await self._fail_run(run, "failed", "MAX_MODEL_ROUNDS_EXCEEDED", "run.failed")
                return await self._must_get_run(run["id"], user_id)
            history = await self._history_for(run)
            trigger_text = await self._trigger_text(run)
            request = self._context_builder.build(
                manifests=self._registry.list_tools(), history=history,
                user_message=trigger_text, tool_results=results,
                prompt_version=run.get("prompt_version"), run_id=run["id"], user_id=user_id,
                memory_items=await self._get_memory_items(user_id, query=trigger_text),
            )
            results = []
            try:
                model_calls += 1
                response = await self._gateway.complete(request)
            except ProviderError as exc:
                await self._fail_run(run, "failed", exc.code, "run.failed", message=exc.message)
                return await self._must_get_run(run["id"], user_id)
            run = await self._must_get_run(run["id"], user_id)
            if is_terminal(run["status"]):
                return run
            response_fields = {"model_name": response.model_ref} if response.model_ref else None
            await self._transition(
                run, "parsing_model_output", "run.progress", {"status": "parsing_model_output"},
                fields=response_fields)
            outcome = response.primary_outcome()
            if outcome == "clarification":
                return await self._handle_clarification_hold(run, response.clarification or "")
            if outcome == "text":
                await self._conversations.append_message(
                    user_id=user_id, conversation_id=run["conversation_id"],
                    role="assistant", content=response.text)
                await self._emit(run, "assistant.message.completed", {"status": "completed"})
                await self._transition(run, "completed", "run.completed", {"status": "completed"},
                                       fields={"finished_at": _now()})
                return await self._must_get_run(run["id"], user_id)
            # tool_calls outcome (gateway guarantees exactly one proposal kind)
            proposal = response.tool_calls[0]
            run = await self._must_get_run(run["id"], user_id)
            await self._transition(run, "validating_tool_call", "run.progress", {"status": "validating_tool_call"})
            try:
                manifest = self._registry.lookup(proposal.tool_name, proposal.tool_version)
                self._registry.validate_input(manifest, proposal.arguments)
            except ToolRegistryError as exc:
                await self._fail_run(run, "failed", exc.code, "run.failed", message=exc.message)
                return await self._must_get_run(run["id"], user_id)
            input_hash = hash_tool_input(proposal.arguments)
            idempotency_key = f"run:{run['id']}:{input_hash[:24]}:{manifest.tool_name}@{manifest.tool_version}"
            invocation = await self._repo.get_invocation_by_idempotency(
                user_id=user_id, idempotency_key=idempotency_key)
            if invocation is None:
                invocation = await self._repo.create_invocation(
                    user_id=user_id, run_id=run["id"], tool_name=manifest.tool_name,
                    tool_version=manifest.tool_version, execution_target=manifest.execution_target,
                    risk_level=manifest.risk_level, input_schema_version=manifest.tool_version,
                    input_hash=input_hash, input_payload=dict(proposal.arguments),
                    idempotency_key=idempotency_key)
                await self._emit(run, "tool.proposed", {
                    "invocation_id": invocation["id"], "tool_name": manifest.tool_name,
                    "tool_version": manifest.tool_version,
                    "execution_target": manifest.execution_target, "risk_level": manifest.risk_level})
            elif invocation["status"] == "succeeded":
                # Already executed (retry after crash or a repeated model
                # tool call): feed the recorded output back to the model
                # instead of executing again. Never re-run the tool, never
                # create a duplicate invocation, and reuse the persisted
                # result through the normal processing_tool_result path.
                logger.info(
                    "tool_result_replayed run=%s invocation=%s tool=%s@%s status=%s",
                    run["id"], invocation["id"], manifest.tool_name,
                    manifest.tool_version, invocation["status"])
                result_entry = self._envelope_dict(invocation)
                if proposal.call_id:
                    result_entry["_tool_call_id"] = proposal.call_id
                    result_entry["_assistant_tool_call"] = {
                        "id": proposal.call_id,
                        "type": "function",
                        "function": {
                            "name": manifest.tool_name,
                            "version": manifest.tool_version,
                            "arguments": dict(proposal.arguments),
                        },
                    }
                results = [result_entry]
                await self._transition(run, "processing_tool_result", "run.progress",
                                       {"status": "processing_tool_result"})
                continue
            run = await self._must_get_run(run["id"], user_id)
            # The same (tool, input) proposal maps to one durable invocation;
            # a stored denial means this exact call was already answered.
            invocation_was_already_denied = invocation["status"] == "denied"
            await self._transition(run, "policy_evaluation", "run.progress", {"status": "policy_evaluation"})
            decision = await self._policy.evaluate(
                manifest, requested_version=proposal.tool_version,
                context=PolicyContext(user_id=user_id, device_id=run.get("device_id"),
                                      granted_permissions=granted_permissions,
                                      capability_states=capability_states))
            # Safe diagnostics only: no raw arguments, prompts, or secrets.
            logger.info(
                "policy_decision run=%s tool=%s@%s target=%s outcome=%s reasons=%s",
                run["id"], manifest.tool_name, manifest.tool_version,
                manifest.execution_target, decision.outcome, list(decision.reasons))
            if decision.outcome == DENY:
                reasons = list(decision.reasons)
                recovery = _permission_denial_recovery(reasons)
                if recovery is not None and (
                    invocation_was_already_denied
                    or await self._permission_denial_already_answered(
                        user_id=user_id, run_id=run["id"], tool_name=manifest.tool_name,
                        invocation_id=invocation["id"],
                    )
                ):
                    # The denied invocation is terminal and the model already
                    # received a conversational denial for this tool in this
                    # run: a repeated call is a retry loop, not a new question.
                    recovery = None
                denied_code = recovery[0] if recovery is not None else "POLICY_DENIED"
                await self._repo.cas_invocation_status(
                    invocation["id"], expected={"queued"}, new_status="denied",
                    fields={"finished_at": _now(), "error_code": denied_code})
                await self._emit(run, "tool.failed", {
                    "invocation_id": invocation["id"], "status": "denied",
                    "error_code": denied_code, "reasons": reasons})
                if recovery is None:
                    await self._transition(run, "blocked", None, {},
                                           fields={"finished_at": _now(), "error_code": "POLICY_DENIED",
                                                   "safe_error_message": "Tool invocation denied by policy."})
                    return await self._must_get_run(run["id"], user_id)
                # Safe permission/capability denial: the invocation is already
                # terminal, nothing was dispatched, and no device action can be
                # created for it. Hand the denial back as a tool result so the
                # Central Agent can explain it in natural language; the model
                # gains no execution capability from this result.
                result_entry = {
                    "invocation_id": invocation["id"], "status": "failed",
                    "output": None, "error_code": recovery[0],
                    "error_message": recovery[1],
                }
                if proposal.call_id:
                    result_entry["_tool_call_id"] = proposal.call_id
                    result_entry["_assistant_tool_call"] = {
                        "id": proposal.call_id,
                        "type": "function",
                        "function": {
                            "name": manifest.tool_name,
                            "version": manifest.tool_version,
                            "arguments": dict(proposal.arguments),
                        },
                    }
                results = [result_entry]
                await self._transition(run, "processing_tool_result", "run.progress",
                                       {"status": "processing_tool_result"})
                continue
            if decision.outcome == CONFIRMATION_REQUIRED:
                await self._repo.cas_invocation_status(
                    invocation["id"], expected={"queued"}, new_status="awaiting_confirmation")
                summary = _confirmation_display_summary(manifest, proposal.arguments)
                issued = await self._confirmations.create(
                    user_id=user_id, invocation_id=invocation["id"], input_hash=input_hash,
                    display_summary=summary)
                await self._transition(run, "awaiting_confirmation", "tool.awaiting_confirmation", {
                    "invocation_id": invocation["id"], "confirmation_id": issued.confirmation_id,
                    "display_summary": summary, "expires_at": issued.expires_at.isoformat()}, )
                return await self._must_get_run(run["id"], user_id)
            # ALLOW
            if manifest.execution_target == "android":
                await self._transition(run, "awaiting_device", "tool.awaiting_device", {
                    "invocation_id": invocation["id"], "tool_name": manifest.tool_name,
                    "device_id": run.get("device_id")})
                delivered = await self._dispatcher.dispatch_to_device(
                    invocation, manifest, device_id=str(run["device_id"]))
                if not delivered:
                    await self._emit(run, "tool.failed", {
                        "invocation_id": invocation["id"], "status": "failed",
                        "error_code": "DEVICE_UNREACHABLE"})
                    await self._fail_run(await self._must_get_run(run["id"], user_id),
                                         "failed", "DEVICE_UNREACHABLE", "run.failed")
                return await self._must_get_run(run["id"], user_id)
            await self._transition(run, "executing_backend_tool", "tool.dispatched", {
                "invocation_id": invocation["id"], "tool_name": manifest.tool_name,
                "execution_target": "backend", "risk_level": manifest.risk_level})
            envelope = await self._dispatcher.dispatch(
                invocation, manifest, cancel_event=cancel_event)
            run = await self._must_get_run(run["id"], user_id)
            if is_terminal(run["status"]):
                return run  # cancelled/timed out concurrently — DB state wins
            if envelope.status == "succeeded":
                await self._emit(run, "tool.completed", {
                    "invocation_id": invocation["id"], "status": "succeeded"})
            else:
                await self._emit(run, "tool.failed", {
                    "invocation_id": invocation["id"], "status": "failed",
                    "error_code": envelope.error_code})
            await self._conversations.append_message(
                user_id=user_id, conversation_id=run["conversation_id"], role="tool",
                content=None, structured_content=self._envelope_dict(envelope))
            await self._transition(run, "processing_tool_result", "run.progress",
                                   {"status": "processing_tool_result"})
            result_entry = self._envelope_dict(envelope)
            if proposal.call_id:
                result_entry["_tool_call_id"] = proposal.call_id
                result_entry["_assistant_tool_call"] = {
                    "id": proposal.call_id,
                    "type": "function",
                    "function": {
                        "name": manifest.tool_name,
                        "version": manifest.tool_version,
                        "arguments": dict(proposal.arguments),
                    },
                }
            results = [result_entry]
        # Every path in the loop returns a terminal or waiting result; this is
        # unreachable, but keep a defensive return for type-checkers.
        return await self._must_get_run(run["id"], user_id)

    # -- confirmation / device resumes ------------------------------------------
    async def expire_confirmation_if_due(self, *, user_id: str, invocation_id: str) -> dict:
        """Finalize an expired pending confirmation without dispatching it.

        Confirmation expiry is lazy, but it must never leave the invocation and
        run in an indefinitely actionable ``awaiting_confirmation`` state.
        This method is safe to call from recovery/read paths: all mutations are
        CAS guarded and a terminal run is returned unchanged.
        """
        invocation = await self._repo.get_invocation(invocation_id, user_id=user_id)
        if invocation is None:
            raise NotFoundAppError("Invocation not found.")
        run = await self._must_get_run(invocation["run_id"], user_id)
        if is_terminal(run["status"]) or invocation["status"] != "awaiting_confirmation":
            return run
        confirmation = await self._repo.get_confirmation_by_invocation(
            invocation_id, user_id=user_id)
        if confirmation is None:
            return run
        await self._repo.expire_confirmation_if_due(confirmation["id"], now=_now())
        current = await self._repo.get_confirmation(confirmation["id"], user_id=user_id)
        if current is not None and current["status"] == "expired":
            await self._expire_confirmation_before_dispatch(run, invocation, current)
        return await self._must_get_run(run["id"], user_id)

    async def resume_after_confirmation(self, *, user_id: str, invocation_id: str,
                                        granted_permissions: frozenset[str] | None = None,
                                        capability_states: Mapping[str, str] | None = None,
                                        decision_verified_at: datetime | None = None) -> dict:
        invocation = await self._repo.get_invocation(invocation_id, user_id=user_id)
        if invocation is None:
            raise NotFoundAppError("Invocation not found.")
        run = await self._must_get_run(invocation["run_id"], user_id)
        if is_terminal(run["status"]):
            return run
        if run["status"] != "awaiting_confirmation":
            return run  # already resumed (idempotent)
        if invocation["status"] != "awaiting_confirmation":
            return run  # invocation already transitioned (idempotent / fail-closed)
        confirmation = await self._repo.get_confirmation_by_invocation(
            invocation_id, user_id=user_id)
        if confirmation is None:
            raise NotFoundAppError("Confirmation not found.")
        try:
            await self._confirmations.verify_approved_for_execution(
                user_id=user_id,
                confirmation_id=confirmation["id"],
                invocation_id=invocation_id,
                input_hash=invocation["input_hash"],
                approved_at=decision_verified_at,
            )
        except ConfirmationError as exc:
            if exc.code == "CONFIRMATION_EXPIRED":
                await self._expire_approved_before_dispatch(run, invocation, confirmation)
            raise
        manifest = self._registry.lookup(invocation["tool_name"], invocation["tool_version"])
        cancel_event = self._cancel_events.setdefault(run["id"], asyncio.Event())
        if manifest.execution_target == "android":
            await self._transition(run, "awaiting_device", "tool.awaiting_device", {
                "invocation_id": invocation["id"], "tool_name": manifest.tool_name,
                "device_id": run.get("device_id")})
            delivered = await self._dispatcher.dispatch_to_device(
                invocation, manifest, device_id=str(run["device_id"]),
                confirmation_verified_at=decision_verified_at)
            if not delivered:
                await self._emit(run, "tool.failed", {
                    "invocation_id": invocation["id"], "status": "failed",
                    "error_code": "DEVICE_UNREACHABLE"})
                await self._fail_run(await self._must_get_run(run["id"], user_id),
                                     "failed", "DEVICE_UNREACHABLE", "run.failed")
            return await self._must_get_run(run["id"], user_id)
        await self._transition(run, "executing_backend_tool", "tool.dispatched", {
            "invocation_id": invocation["id"], "tool_name": manifest.tool_name,
            "execution_target": "backend", "risk_level": manifest.risk_level})
        envelope = await self._dispatcher.dispatch(
            invocation, manifest, cancel_event=cancel_event,
            confirmation_verified_at=decision_verified_at)
        run = await self._must_get_run(run["id"], user_id)
        if is_terminal(run["status"]):
            return run
        if envelope.status == "succeeded":
            await self._emit(run, "tool.completed", {"invocation_id": invocation["id"], "status": "succeeded"})
        else:
            await self._emit(run, "tool.failed", {"invocation_id": invocation["id"], "status": "failed",
                                                  "error_code": envelope.error_code})
        await self._conversations.append_message(
            user_id=user_id, conversation_id=run["conversation_id"], role="tool",
            content=None, structured_content=self._envelope_dict(envelope))
        await self._transition(run, "processing_tool_result", "run.progress",
                               {"status": "processing_tool_result"})
        return await self._drive(run, granted_permissions=granted_permissions,
                                 capability_states=capability_states,
                                 tool_results=[self._envelope_dict(envelope)])

    async def reject_invocation(self, *, user_id: str, invocation_id: str) -> dict:
        invocation = await self._repo.get_invocation(invocation_id, user_id=user_id)
        if invocation is None:
            raise NotFoundAppError("Invocation not found.")
        run = await self._must_get_run(invocation["run_id"], user_id)
        if is_terminal(run["status"]) or run["status"] != "awaiting_confirmation":
            return run
        moved = await self._repo.cas_invocation_status(
            invocation_id, expected={"awaiting_confirmation"}, new_status="denied",
            fields={"finished_at": _now(), "error_code": "CONFIRMATION_REJECTED"})
        if not moved:
            return await self._must_get_run(run["id"], user_id)
        await self._emit(run, "tool.failed", {"invocation_id": invocation_id, "status": "denied",
                                              "error_code": "CONFIRMATION_REJECTED"})
        await self._transition(run, "rejected", None, {},
                               fields={"finished_at": _now(), "error_code": "CONFIRMATION_REJECTED"})
        return await self._must_get_run(run["id"], user_id)

    async def resume_after_device_result(self, *, user_id: str, invocation_id: str,
                                         granted_permissions: frozenset[str] | None = None,
                                         capability_states: Mapping[str, str] | None = None) -> dict:
        invocation = await self._repo.get_invocation(invocation_id, user_id=user_id)
        if invocation is None:
            raise NotFoundAppError("Invocation not found.")
        run = await self._must_get_run(invocation["run_id"], user_id)
        if is_terminal(run["status"]) or run["status"] != "awaiting_device":
            return run
        if invocation["status"] == "succeeded":
            await self._emit(run, "tool.completed", {"invocation_id": invocation_id, "status": "succeeded"})
        else:
            await self._emit(run, "tool.failed", {"invocation_id": invocation_id, "status": "failed",
                                                  "error_code": invocation.get("error_code")})
        envelope = ToolResultEnvelope(
            invocation_id=invocation_id,
            status="succeeded" if invocation["status"] == "succeeded" else "failed",
            output=invocation.get("output_payload"), error_code=invocation.get("error_code"))
        await self._conversations.append_message(
            user_id=user_id, conversation_id=run["conversation_id"], role="tool",
            content=None, structured_content=self._envelope_dict(envelope))
        await self._transition(run, "processing_tool_result", "run.progress",
                               {"status": "processing_tool_result"})
        return await self._drive(run, granted_permissions=granted_permissions,
                                 capability_states=capability_states,
                                 tool_results=[self._envelope_dict(envelope)])

    # -- cancel / recovery ---------------------------------------------------------
    async def cancel(self, run_id: str, *, user_id: str) -> dict:
        run = await self._must_get_run(run_id, user_id)
        if is_terminal(run["status"]):
            return run
        event = self._cancel_events.get(run_id)
        if event is not None:
            event.set()
        moved = await self._repo.cas_run_status(
            run_id, expected=set(NON_TERMINAL), new_status="cancelled",
            fields={"finished_at": _now(), "error_code": "CANCELLED"})
        if moved:
            for invocation in await self._repo.list_invocations_for_run(user_id=user_id, run_id=run_id):
                if invocation["status"] == "awaiting_confirmation":
                    await self._repo.cas_invocation_status(
                        invocation["id"], expected={"awaiting_confirmation"}, new_status="cancelled",
                        fields={"finished_at": _now(), "error_code": "CANCELLED"})
                    await self._confirmations.invalidate_for_invocation(invocation["id"])
                elif invocation["status"] == "dispatched":
                    # A cancelled run must not leave a claimable Android action.
                    await self._repo.cas_invocation_status(
                        invocation["id"], expected={"dispatched"}, new_status="cancelled",
                        fields={"finished_at": _now(), "error_code": "CANCELLED",
                                "delivery_claim_expires_at": _now()})
                    for attempt in await self._repo.list_attempts(
                        user_id=user_id, invocation_id=invocation["id"]):
                        if attempt["outcome"] == "started":
                            await self._repo.finish_attempt(
                                attempt["id"], outcome="cancelled", error_code="CANCELLED")
            await self._emit(run, "run.cancelled", {"status": "cancelled"})
        return await self._must_get_run(run_id, user_id)

    async def fail_safely(self, run_id: str, *, user_id: str,
                          error_code: str = "ORCHESTRATION_FAILED") -> dict:
        """Persist a safe terminal failure for a run left non-terminal by an
        unexpected orchestration error.

        Reuses the canonical lifecycle (``_fail_run`` + the state machine) —
        it never introduces a second lifecycle mechanism, never overwrites an
        already-terminal run, and stores only a safe, non-sensitive error
        code/message (no exception text, arguments, or secrets).
        """
        run = await self._must_get_run(run_id, user_id)
        if is_terminal(run["status"]):
            return run
        logger.warning(
            "run_fail_safely run=%s from=%s error_code=%s",
            run["id"], run["status"], error_code)
        return await self._fail_run(
            run, "failed", error_code, "run.failed",
            message="Run failed unexpectedly; see server logs.")

    async def recover(self, run_id: str, *, user_id: str,
                      granted_permissions: frozenset[str] | None = None,
                      capability_states: Mapping[str, str] | None = None) -> dict:
        """Crash/interruption recovery for a persisted run (Phase 4 boundary).

        Resumable checkpoints: queued/loading_context (restart drive),
        processing_tool_result (continue), awaiting_* (left untouched).
        Everything else was interrupted mid-flight: open attempts and
        in-flight invocations are marked failed EXECUTION_INTERRUPTED and
        the run terminates failed — never blindly re-executed."""
        run = await self._must_get_run(run_id, user_id)
        if is_terminal(run["status"]):
            return run
        if run["status"] == "awaiting_confirmation":
            for invocation in await self._repo.list_invocations_for_run(user_id=user_id, run_id=run_id):
                if invocation["status"] == "dispatched":
                    # Claimed execution was interrupted before run status moved;
                    # fail closed without re-executing.
                    for attempt in await self._repo.list_attempts(user_id=user_id, invocation_id=invocation["id"]):
                        if attempt["outcome"] == "started":
                            await self._repo.finish_attempt(
                                attempt["id"], outcome="failed", error_code="EXECUTION_INTERRUPTED",
                                safe_error="Execution was interrupted; outcome unknown, not retried.")
                    await self._repo.cas_invocation_status(
                        invocation["id"], expected={"dispatched"}, new_status="failed",
                        fields={"finished_at": _now(), "error_code": "EXECUTION_INTERRUPTED"})
                    await self._fail_run(
                        run, "failed", "EXECUTION_INTERRUPTED", "run.failed",
                        message="Run was interrupted and cannot be safely resumed.")
                    return await self._must_get_run(run_id, user_id)
                if invocation["status"] == "awaiting_confirmation":
                    conf = await self._repo.get_confirmation_by_invocation(
                        invocation["id"], user_id=user_id)
                    if conf is None:
                        continue
                    await self._repo.expire_confirmation_if_due(conf["id"], now=_now())
                    conf = await self._repo.get_confirmation(conf["id"], user_id=user_id)
                    if conf is None:
                        continue
                    if conf["status"] == "rejected":
                        return await self.reject_invocation(
                            user_id=user_id, invocation_id=invocation["id"])
                    if conf["status"] == "expired":
                        await self._expire_confirmation_before_dispatch(run, invocation, conf)
                        return await self._must_get_run(run_id, user_id)
                    if conf["status"] == "approved":
                        expires = conf.get("expires_at")
                        if isinstance(expires, str):
                            expires = datetime.fromisoformat(expires)
                        if expires is not None and expires.tzinfo is None:
                            expires = expires.replace(tzinfo=timezone.utc)
                        if expires is not None and expires <= _now():
                            await self._expire_approved_before_dispatch(run, invocation, conf)
                            return await self._must_get_run(run_id, user_id)
                        return await self.resume_after_confirmation(
                            user_id=user_id,
                            invocation_id=invocation["id"],
                            granted_permissions=granted_permissions,
                            capability_states=capability_states,
                        )
            return run
        if run["status"] == "awaiting_device":
            return run
        if run["status"] in ("queued", "loading_context", "processing_tool_result"):
            return await self._drive(run, granted_permissions=granted_permissions,
                                     capability_states=capability_states)
        for invocation in await self._repo.list_invocations_for_run(user_id=user_id, run_id=run_id):
            if invocation["status"] in ("queued", "dispatched", "awaiting_confirmation"):
                for attempt in await self._repo.list_attempts(user_id=user_id, invocation_id=invocation["id"]):
                    if attempt["outcome"] == "started":
                        await self._repo.finish_attempt(
                            attempt["id"], outcome="failed", error_code="EXECUTION_INTERRUPTED",
                            safe_error="Execution was interrupted; outcome unknown, not retried.")
                await self._confirmations.invalidate_for_invocation(invocation["id"])
                await self._repo.cas_invocation_status(
                    invocation["id"], expected={"queued", "dispatched", "awaiting_confirmation"},
                    new_status="failed",
                    fields={"finished_at": _now(), "error_code": "EXECUTION_INTERRUPTED"})
        await self._fail_run(run, "failed", "EXECUTION_INTERRUPTED", "run.failed",
                             message="Run was interrupted and cannot be safely resumed.")
        return await self._must_get_run(run_id, user_id)

    # -- ARCH-CONFLICT-12 isolated hold ---------------------------------------------
    async def _handle_clarification_hold(self, run: dict, question: str) -> dict:
        """ISOLATED HOLD — ARCH-CONFLICT-12 (clarification semantics undecided).

        Records the clarification event and stops the run. No continuation,
        no new state invented, no assumption that the answer resumes this
        run. Behavior stays unimplemented until the architect decides.
        """
        await self._emit(run, "agent.clarification.required", {"question": question})
        await self._emit(run, "run.waiting_for_user", {"status": "needs_user_input"})
        await self._transition(run, "needs_user_input", None, {},
                               fields={"finished_at": _now()})
        return await self._must_get_run(run["id"], run["user_id"])

    # -- helpers ---------------------------------------------------------------------
    async def _must_get_run(self, run_id: str, user_id: str | None) -> dict:
        run = await self._repo.get_run(run_id, user_id=user_id)
        if run is None:
            raise NotFoundAppError("Run not found.")
        return run

    async def _permission_denial_already_answered(self, *, user_id: str, run_id: str,
                                                  tool_name: str, invocation_id: str) -> bool:
        """True when this run already carried a conversational permission denial.

        A denied invocation is terminal; the same tool must not be answered
        conversationally a second time in the same run. History lookups fail
        closed (treated as already answered) so a repository error can never
        extend the recovery path.
        """
        try:
            invocations = await self._repo.list_invocations_for_run(
                user_id=user_id, run_id=run_id)
        except Exception:
            logger.exception("permission_denial_history_lookup_failed run=%s", run_id)
            return True
        for existing in invocations:
            if existing["id"] == invocation_id:
                continue
            if existing.get("tool_name") != tool_name:
                continue
            if existing.get("status") != "denied":
                continue
            if existing.get("error_code") in _RECOVERABLE_DENIAL_CODES:
                return True
        return False

    async def _emit(self, run: dict, event_type: str, payload: dict) -> dict:
        return await self._repo.append_event(
            user_id=run["user_id"], run_id=run["id"], event_type=event_type, payload=payload)

    async def _transition(self, run: dict, target: str, event_type: str | None,
                          payload: dict, fields: dict | None = None) -> dict:
        assert_transition(run["status"], target)
        moved = await self._repo.cas_run_status(
            run["id"], expected={run["status"]}, new_status=target, fields=fields)
        if not moved:
            fresh = await self._must_get_run(run["id"], run["user_id"])
            if is_terminal(fresh["status"]):
                run.clear(); run.update(fresh)
                return run
            raise AssertionError(f"Run {run['id']} status changed concurrently: {run['status']} -> {fresh['status']}")
        if event_type:
            await self._emit(run, event_type, payload)
        fresh = await self._must_get_run(run["id"], run["user_id"])
        run.clear(); run.update(fresh)  # callers reuse this dict; keep it current
        return run

    async def _expire_confirmation_before_dispatch(
        self, run: dict, invocation: dict, confirmation: dict
    ) -> None:
        """Fail closed when confirmation expires before device/tool dispatch."""
        await self._repo.cas_confirmation_status(
            confirmation["id"], expected={"pending", "approved"}, new_status="expired"
        )
        moved = await self._repo.cas_invocation_status(
            invocation["id"],
            expected={"awaiting_confirmation"},
            new_status="failed",
            fields={"finished_at": _now(), "error_code": "CONFIRMATION_EXPIRED"},
        )
        if moved:
            await self._emit(
                run,
                "tool.failed",
                {
                    "invocation_id": invocation["id"],
                    "status": "failed",
                    "error_code": "CONFIRMATION_EXPIRED",
                },
            )
            await self._fail_run(
                run,
                "failed",
                "CONFIRMATION_EXPIRED",
                "run.failed",
                message="Confirmation expired before execution started.",
            )

    async def _expire_approved_before_dispatch(
        self, run: dict, invocation: dict, confirmation: dict
    ) -> None:
        # Kept as a narrow compatibility name for the approval-resume path.
        await self._expire_confirmation_before_dispatch(run, invocation, confirmation)

    async def _fail_run(self, run: dict, target: str, error_code: str, event_type: str,
                        message: str | None = None) -> dict:
        fields: dict = {"finished_at": _now(), "error_code": error_code}
        if message:
            fields["safe_error_message"] = message[:500]
        try:
            return await self._transition(run, target, event_type, {"error_code": error_code, "status": target}, fields=fields)
        except Exception:
            logger.warning("run_fail_transition_failed run=%s from=%s to=%s", run["id"], run["status"], target)
            return await self._must_get_run(run["id"], run["user_id"])

    async def _history_for(self, run: dict) -> list[dict]:
        messages = await self._conversations.history(
            user_id=run["user_id"], conversation_id=run["conversation_id"], limit=200)
        return [m for m in messages if str(m["id"]) != str(run.get("trigger_message_id") or "")
                and m.get("role") in ("user", "assistant")]

    async def _trigger_text(self, run: dict) -> str:
        if not run.get("trigger_message_id"):
            return ""
        messages = await self._conversations.history(
            user_id=run["user_id"], conversation_id=run["conversation_id"], limit=200)
        for message in messages:
            if str(message["id"]) == str(run["trigger_message_id"]):
                return message.get("content") or ""
        return ""

    @staticmethod
    def _envelope_dict(envelope) -> dict:
        if isinstance(envelope, ToolResultEnvelope):
            return {"invocation_id": envelope.invocation_id, "status": envelope.status,
                    "output": envelope.output, "error_code": envelope.error_code,
                    "error_message": envelope.error_message}
        return {"invocation_id": envelope["id"], "status": envelope["status"],
                "output": envelope.get("output_payload"),
                "error_code": envelope.get("error_code"), "error_message": None}


def build_central_agent(*, repository, provider, registry: ToolRegistry,
                        backend_executors: dict | None = None, device_delivery=None,
                        grant_checker=None, confirmation_ttl_seconds: int = 300,
                        max_model_rounds: int = 8, run_timeout_seconds: float = 300.0,
                        provider_timeout_seconds: float = 60.0,
                        memory_service=None) -> dict:
    """Compose the Phase 4 runtime components around one repository.

    Returns the components bundle stored on ``app.state.agent_components``
    and consumed by ``app.api.v1.deps.get_agent_components``. The provider
    is injected by tests (MockProvider) or production composition
    (``provider_from_settings`` -> Arvan adapter). Grant checking defaults
    to the tool_grants-table boundary (empty by default; no grant policy
    invented, B-10).
    """
    from app.agent.context_builder import ContextBuilder
    from app.agent.conversation_manager import ConversationManager
    from app.agent.policy_engine import PolicyEngine
    from app.agent.prompt_manager import PromptManager
    from app.db.repositories.agent_repository import SqlAlchemyGrantChecker
    from app.providers.gateway import ProviderGateway

    gateway = ProviderGateway(provider, timeout_seconds=max(60.0, float(provider_timeout_seconds)))
    checker = grant_checker
    if checker is None and hasattr(repository, "has_standing_grant"):
        checker = SqlAlchemyGrantChecker(repository)
    policy = PolicyEngine(checker)
    confirmations = ConfirmationManager(repository, ttl_seconds=confirmation_ttl_seconds)
    dispatcher = ToolDispatcher(registry=registry, repository=repository,
                                backend_executors=backend_executors,
                                device_delivery=device_delivery)
    conversations = ConversationManager(repository)
    context_builder = ContextBuilder(PromptManager())
    orchestrator = CentralAgent(
        repository=repository, gateway=gateway, registry=registry,
        policy_engine=policy, dispatcher=dispatcher,
        confirmation_manager=confirmations, conversation_manager=conversations,
        context_builder=context_builder, max_model_rounds=max_model_rounds,
        run_timeout_seconds=run_timeout_seconds, memory_service=memory_service)
    return {
        "orchestrator": orchestrator,
        "repository": repository,
        "confirmations": confirmations,
        "dispatcher": dispatcher,
        "registry": registry,
        "policy": policy,
        "gateway": gateway,
    }
