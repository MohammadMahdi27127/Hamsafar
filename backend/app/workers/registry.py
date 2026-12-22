"""Typed job handler registry. Handlers receive durable context and must be idempotent."""
from __future__ import annotations

import inspect
import uuid
from dataclasses import dataclass
from typing import Any, Awaitable, Callable


@dataclass(frozen=True)
class JobContext:
    job_id: uuid.UUID
    job_type: str
    attempt_no: int
    worker_id: str
    user_id: uuid.UUID | None
    idempotency_key: str | None
    correlation_id: str | None
    schedule_name: str | None
    payload: dict[str, Any]


Handler = Callable[[JobContext], Awaitable[dict[str, Any] | None] | dict[str, Any] | None]


class JobRegistry:
    def __init__(self) -> None:
        self._handlers: dict[str, Handler] = {}

    def register(self, job_type: str, handler: Handler) -> None:
        if not job_type or not job_type.strip():
            raise ValueError("job_type must not be empty")
        if job_type in self._handlers:
            raise ValueError(f"handler already registered for {job_type}")
        self._handlers[job_type] = handler

    def get(self, job_type: str) -> Handler | None:
        return self._handlers.get(job_type)

    def job_types(self) -> tuple[str, ...]:
        return tuple(sorted(self._handlers))

    async def invoke(self, job_type: str, context: JobContext) -> dict[str, Any] | None:
        handler = self.get(job_type)
        if handler is None:
            raise KeyError(job_type)
        result = handler(context)
        if inspect.isawaitable(result):
            result = await result
        return result


__all__ = ["Handler", "JobContext", "JobRegistry"]
