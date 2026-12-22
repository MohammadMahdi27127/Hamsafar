"""Safe worker error classification and idempotency conflicts."""
from __future__ import annotations

_MAX_SAFE_MESSAGE = 500


def safe_message(value: str | None, default: str = "Job execution failed.") -> str:
    text = (value or default).strip() or default
    return text[:_MAX_SAFE_MESSAGE]


class WorkerError(Exception):
    code = "WORKER_ERROR"
    retryable = True

    def __init__(self, *args, safe_text: str | None = None, code: str | None = None) -> None:
        super().__init__(*args)
        self.code = code or self.code
        self.safe_text = safe_message(safe_text or self.default_safe_text(), "Job execution failed.")

    def default_safe_text(self) -> str:
        return "Job execution failed."


class RetryableJobError(WorkerError):
    retryable = True
    code = "JOB_RETRYABLE_ERROR"

    def default_safe_text(self) -> str:
        return "The job failed transiently and will be retried."


class TerminalJobError(WorkerError):
    retryable = False
    code = "JOB_TERMINAL_ERROR"

    def default_safe_text(self) -> str:
        return "The job failed permanently."


class IdempotencyConflictError(Exception):
    """Same idempotency key was reused with a different payload."""


class DeadLetterStateError(Exception):
    """Dead-letter record cannot be reprocessed in its current state."""


__all__ = [
    "DeadLetterStateError",
    "IdempotencyConflictError",
    "RetryableJobError",
    "TerminalJobError",
    "WorkerError",
    "safe_message",
]
