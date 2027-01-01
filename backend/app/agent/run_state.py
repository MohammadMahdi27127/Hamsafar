"""Agent Run state machine (Phase 4, §58.1 / STATE_MACHINES.md).

Canonical pipeline states (rank-4 appendix §58.1 prevails over the shorter
§50 set — see CROSS_CONTRACT_MATRIX ARCH-CONFLICT-13):
queued → loading_context → calling_model → parsing_model_output →
validating_tool_call → policy_evaluation → [awaiting_confirmation |
awaiting_device | executing_backend_tool] → processing_tool_result → …
Terminal: completed, failed, cancelled, timed_out, rejected, blocked,
needs_user_input.

ARCH-CONFLICT-12 hold: whether ``needs_user_input`` is truly terminal (new
correlated run for the answer) rests with the architect. This module only
defines the state; the clarification *handling* is isolated in the
orchestrator and does not implement continuation semantics.

Idempotent replay: when the model re-proposes a tool call whose invocation
already succeeded, the orchestrator reuses the stored result and goes
directly ``validating_tool_call → processing_tool_result`` (skipping
policy/execution). That transition is therefore allowed explicitly; it does
not re-evaluate policy or re-execute the tool.
"""
from __future__ import annotations

from enum import Enum

from app.core.errors import ConflictAppError


class RunStatus(str, Enum):
    QUEUED = "queued"
    LOADING_CONTEXT = "loading_context"
    CALLING_MODEL = "calling_model"
    PARSING_MODEL_OUTPUT = "parsing_model_output"
    VALIDATING_TOOL_CALL = "validating_tool_call"
    POLICY_EVALUATION = "policy_evaluation"
    AWAITING_CONFIRMATION = "awaiting_confirmation"
    AWAITING_DEVICE = "awaiting_device"
    EXECUTING_BACKEND_TOOL = "executing_backend_tool"
    PROCESSING_TOOL_RESULT = "processing_tool_result"
    COMPLETED = "completed"
    FAILED = "failed"
    CANCELLED = "cancelled"
    TIMED_OUT = "timed_out"
    REJECTED = "rejected"
    BLOCKED = "blocked"
    NEEDS_USER_INPUT = "needs_user_input"


TERMINAL_STATUSES = frozenset({
    RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED,
    RunStatus.TIMED_OUT, RunStatus.REJECTED, RunStatus.BLOCKED,
    RunStatus.NEEDS_USER_INPUT,
})

# Allowed forward transitions. Cancellation is allowed from every
# non-terminal state (handled explicitly in can_transition).
TRANSITIONS: dict[RunStatus, frozenset[RunStatus]] = {
    RunStatus.QUEUED: frozenset({RunStatus.LOADING_CONTEXT, RunStatus.CANCELLED, RunStatus.FAILED, RunStatus.TIMED_OUT}),
    RunStatus.LOADING_CONTEXT: frozenset({RunStatus.CALLING_MODEL, RunStatus.CANCELLED, RunStatus.FAILED, RunStatus.TIMED_OUT}),
    RunStatus.CALLING_MODEL: frozenset({RunStatus.PARSING_MODEL_OUTPUT, RunStatus.CANCELLED, RunStatus.FAILED, RunStatus.TIMED_OUT}),
    RunStatus.PARSING_MODEL_OUTPUT: frozenset({
        RunStatus.VALIDATING_TOOL_CALL, RunStatus.COMPLETED,
        RunStatus.NEEDS_USER_INPUT, RunStatus.CANCELLED, RunStatus.FAILED, RunStatus.TIMED_OUT,
    }),
    RunStatus.VALIDATING_TOOL_CALL: frozenset({
        RunStatus.POLICY_EVALUATION, RunStatus.PROCESSING_TOOL_RESULT,
        RunStatus.FAILED, RunStatus.CANCELLED, RunStatus.TIMED_OUT,
    }),
    RunStatus.POLICY_EVALUATION: frozenset({
        RunStatus.AWAITING_CONFIRMATION, RunStatus.AWAITING_DEVICE,
        RunStatus.EXECUTING_BACKEND_TOOL, RunStatus.BLOCKED,
        # A recoverable permission/capability denial ends as a terminal
        # invocation result that is fed back to the Central Agent (the denied
        # operation itself is never dispatched), exactly like a tool result.
        RunStatus.PROCESSING_TOOL_RESULT,
        RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED, RunStatus.TIMED_OUT,
    }),
    RunStatus.AWAITING_CONFIRMATION: frozenset({
        RunStatus.EXECUTING_BACKEND_TOOL, RunStatus.AWAITING_DEVICE,
        RunStatus.PROCESSING_TOOL_RESULT, RunStatus.BLOCKED,
        RunStatus.CANCELLED, RunStatus.TIMED_OUT, RunStatus.FAILED, RunStatus.REJECTED,
    }),
    RunStatus.AWAITING_DEVICE: frozenset({
        RunStatus.PROCESSING_TOOL_RESULT, RunStatus.CANCELLED,
        RunStatus.TIMED_OUT, RunStatus.FAILED, RunStatus.BLOCKED,
    }),
    RunStatus.EXECUTING_BACKEND_TOOL: frozenset({
        RunStatus.PROCESSING_TOOL_RESULT, RunStatus.FAILED,
        RunStatus.CANCELLED, RunStatus.TIMED_OUT, RunStatus.BLOCKED,
    }),
    RunStatus.PROCESSING_TOOL_RESULT: frozenset({
        RunStatus.CALLING_MODEL, RunStatus.COMPLETED, RunStatus.FAILED,
        RunStatus.CANCELLED, RunStatus.BLOCKED, RunStatus.TIMED_OUT,
    }),
}


class InvalidRunTransitionError(ConflictAppError):
    def __init__(self, current: str, target: str):
        super().__init__(
            f"Invalid run transition {current!r} -> {target!r}.",
            details=[{"field": "status", "from": current, "to": target}],
        )
        self.code = "INVALID_RUN_TRANSITION"
        self.current = current
        self.target = target


def is_terminal(status: str) -> bool:
    try:
        return RunStatus(status) in TERMINAL_STATUSES
    except ValueError:
        return True  # unknown persisted state: fail closed, never resumable


def can_transition(current: str, target: str) -> bool:
    try:
        cur, tgt = RunStatus(current), RunStatus(target)
    except ValueError:
        return False
    if cur in TERMINAL_STATUSES:
        return False
    if tgt is RunStatus.CANCELLED:
        return True
    return tgt in TRANSITIONS.get(cur, frozenset())


def assert_transition(current: str, target: str) -> None:
    if not can_transition(current, target):
        raise InvalidRunTransitionError(current, target)

