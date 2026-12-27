"""Durable Research job service and worker handler.

Creates research requests on the existing PostgreSQL-backed ``background_jobs``
+ ``outbox_events`` infrastructure (same transaction), reuses ``agent_runs``
and ``agent_run_events`` for authenticated SSE progress/replay, and stores
Research-specific metadata, sources and evidence in extension tables with
composite ownership keys. No parallel job engine or event transport.
"""
from __future__ import annotations

import asyncio
import json
import logging
import uuid
from datetime import datetime, timedelta, timezone
from typing import Any, Callable

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.agent import AgentRun
from app.db.models.research import ResearchEvidenceRecord, ResearchJobRecord, ResearchSourceRecord
from app.db.models.worker import BackgroundJob
from app.db.repositories.agent_repository import SqlAlchemyAgentRepository, _uid
from app.feature.research.orchestrator import ResearchOrchestrator
from app.feature.research.persian_normalizer import build_query_plan
from app.feature.research.research_models import (
    FetchError,
    ResearchCancelledError,
    ResearchConstraints,
    ResearchJobState,
    ResearchLimits,
    ResearchMode,
    ResearchRequestSpec,
    SearchProviderNotConfiguredError,
    UnsafeUrlError,
)
from app.feature.research.safe_fetcher import FetchPolicy, SafeWebFetcher
from app.feature.research.search_provider import SearchProviderError, SearchProviderGateway, build_search_provider
from app.workers.errors import RetryableJobError, TerminalJobError
from app.workers.jobs import JobService
from app.workers.registry import JobContext

logger = logging.getLogger(__name__)

RESEARCH_JOB_TYPE = "research.execute"
TERMINAL_JOB_STATUSES = frozenset({"succeeded", "dead_letter", "cancelled"})


def _json(value: Any) -> str:
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def _loads(value: str | None, default: Any) -> Any:
    if not value:
        return default
    try:
        return json.loads(value)
    except (ValueError, TypeError):
        return default


class ResearchService:
    def __init__(
        self,
        session_factory: Callable[[], AsyncSession],
        settings: Any,
        *,
        provider: Any = None,
        llm_gateway: Any = None,
        fetcher: SafeWebFetcher | None = None,
    ):
        self._factory = session_factory
        self._settings = settings
        self._provider = provider if provider is not None else build_search_provider(settings)
        self._llm_gateway = llm_gateway
        self._fetcher = fetcher or SafeWebFetcher()
        self._repository = SqlAlchemyAgentRepository(session_factory)
        self._cancel_events: dict[str, asyncio.Event] = {}

    @property
    def ceiling(self) -> ResearchLimits:
        s = self._settings
        return ResearchLimits(
            max_steps=s.research_max_steps,
            max_subqueries=s.research_max_subqueries,
            max_sources=s.research_max_sources,
            max_fetches=s.research_max_fetches,
            max_redirects=s.research_max_redirects,
            max_response_bytes=s.research_max_response_bytes,
            max_total_bytes=s.research_max_total_bytes,
            max_duration_seconds=s.research_max_duration_seconds,
            max_provider_calls=s.research_max_provider_calls,
        )

    def make_orchestrator(self) -> ResearchOrchestrator:
        return ResearchOrchestrator(
            gateway=SearchProviderGateway(self._provider),
            fetcher=self._fetcher,
            ceiling=self.ceiling,
            llm_gateway=self._llm_gateway,
            allow_deep_research=self._settings.research_deep_enabled,
        )

    def parse_spec(self, payload: dict[str, Any]) -> ResearchRequestSpec:
        try:
            raw_mode = payload.get("mode") or "search"
            mode = raw_mode if isinstance(raw_mode, ResearchMode) else ResearchMode(str(raw_mode))
        except ValueError:
            raise ValueError("Unsupported research mode") from None
        raw_constraints = payload.get("constraints") or {}
        raw_limits = payload.get("limits") or {}
        if not isinstance(raw_constraints, dict) or not isinstance(raw_limits, dict):
            raise ValueError("constraints and limits must be objects")
        spec = ResearchRequestSpec(
            query=str(payload.get("query") or ""),
            mode=mode,
            constraints=ResearchConstraints(
                allowed_domains=tuple(str(d) for d in (raw_constraints.get("allowed_domains") or [])),
                allowed_urls=tuple(str(u) for u in (raw_constraints.get("allowed_urls") or [])),
                exact_match=bool(raw_constraints.get("exact_match", False)),
                read_only=True,
                locale=str(raw_constraints.get("locale") or "fa-IR"),
            ),
            limits=ResearchLimits(**{
                k: int(v) for k, v in raw_limits.items()
                if k in ResearchLimits.__dataclass_fields__ and isinstance(v, (int, float))
            }),
        )
        # Validate and clamp up front; budget ceiling is never bypassable.
        build_query_plan(spec, ceiling=self.ceiling, allow_deep_research=self._settings.research_deep_enabled)
        return spec

    async def _emit(self, user_id: str, run_id: str | None, event_type: str, data: dict[str, Any]) -> None:
        if run_id is None:
            return
        await self._repository.append_event(
            user_id=user_id, run_id=run_id, event_type=event_type, payload=data
        )

    async def create_request(
        self,
        *,
        user_id: str,
        payload: dict[str, Any],
        idempotency_key: str,
    ) -> dict[str, Any]:
        if not self._settings.research_enabled:
            from app.core.errors import DependencyUnavailableError
            raise DependencyUnavailableError("Research capability is disabled.")
        spec = self.parse_spec(payload)
        uid = _uid(user_id)
        job_service = JobService(self._factory, self._settings)
        from app.core.errors import ConflictAppError
        from app.workers.errors import IdempotencyConflictError

        try:
            job, created = await job_service.create_job(
                job_type=RESEARCH_JOB_TYPE,
                payload={"spec": spec.to_dict()},
                user_id=user_id,
                idempotency_key=idempotency_key,
                queue="default",
            )
        except IdempotencyConflictError as exc:
            raise ConflictAppError(str(exc), code="IDEMPOTENCY_KEY_REUSED") from None
        job_uuid = _uid(job["id"])
        async with self._factory() as session:
            existing = (await session.execute(
                select(ResearchJobRecord).where(
                    ResearchJobRecord.user_id == uid,
                    ResearchJobRecord.job_id == job_uuid,
                )
            )).scalar_one_or_none()
            if existing is None and created:
                conversation = await self._repository.ensure_conversation(user_id, title="Research")
                run = await self._repository.create_run(
                    user_id=user_id, conversation_id=str(conversation["id"]),
                    prompt_version="research-v1",
                )
                existing = ResearchJobRecord(
                    user_id=uid,
                    job_id=job_uuid,
                    agent_run_id=_uid(run["id"]),
                    mode=spec.mode.value,
                    query=spec.query,
                    constraints_json=_json(spec.constraints.to_dict()),
                    limits_json=_json(spec.limits.to_dict()),
                    state=ResearchJobState.PENDING.value,
                )
                session.add(existing)
                await session.commit()
                await session.refresh(existing)
                await self._emit(
                    user_id, str(run["id"]), "run.accepted",
                    {"job_id": str(job_uuid), "mode": spec.mode.value},
                )
                await self._emit(
                    user_id, str(run["id"]), "run.progress",
                    {"stage": "request.accepted", "job_id": str(job_uuid)},
                )
            elif existing is None:
                raise RuntimeError("Research job record missing after job creation")

        return {
            "job_id": str(job_uuid),
            "research_id": str(existing.id),
            "run_id": str(existing.agent_run_id) if existing.agent_run_id else None,
            "status": job["status"],
            "created": created,
            "events_url": f"/api/v1/agent/runs/{existing.agent_run_id}/events" if existing.agent_run_id else None,
        }

    async def _get_record(self, session: AsyncSession, user_id: str, job_id: uuid.UUID) -> ResearchJobRecord | None:
        return (await session.execute(
            select(ResearchJobRecord).where(
                ResearchJobRecord.user_id == _uid(user_id),
                ResearchJobRecord.job_id == job_id,
            )
        )).scalar_one_or_none()

    async def get_status(self, *, user_id: str, job_id: str) -> dict[str, Any] | None:
        try:
            jid = _uid(job_id)
        except (ValueError, AttributeError):
            return None
        async with self._factory() as session:
            record = await self._get_record(session, user_id, jid)
            if record is None:
                return None
            job = await session.get(BackgroundJob, jid)
            return {
                "job_id": str(jid),
                "research_id": str(record.id),
                "run_id": str(record.agent_run_id) if record.agent_run_id else None,
                "mode": record.mode,
                "query": record.query,
                "state": record.state,
                "job_status": job.status if job else record.state,
                "partial": record.partial,
                "cancel_requested": record.cancel_requested,
                "warnings": _loads(record.warnings_json, []),
                "usage": _loads(record.usage_json, {}),
                "events_url": f"/api/v1/agent/runs/{record.agent_run_id}/events" if record.agent_run_id else None,
                "created_at": record.created_at.isoformat() if record.created_at else None,
                "finished_at": record.finished_at.isoformat() if record.finished_at else None,
            }

    async def get_result(self, *, user_id: str, job_id: str) -> dict[str, Any] | None:
        try:
            jid = _uid(job_id)
        except (ValueError, AttributeError):
            return None
        async with self._factory() as session:
            record = await self._get_record(session, user_id, jid)
            if record is None:
                return None
            sources = (await session.execute(
                select(ResearchSourceRecord).where(
                    ResearchSourceRecord.user_id == _uid(user_id),
                    ResearchSourceRecord.job_id == jid,
                ).order_by(ResearchSourceRecord.created_at)
            )).scalars().all()
            evidence = (await session.execute(
                select(ResearchEvidenceRecord).where(
                    ResearchEvidenceRecord.user_id == _uid(user_id),
                    ResearchEvidenceRecord.job_id == jid,
                ).order_by(ResearchEvidenceRecord.evidence_key)
            )).scalars().all()
            return {
                "job_id": str(jid),
                "state": record.state,
                "partial": record.partial,
                "result": _loads(record.result_json, None),
                "warnings": _loads(record.warnings_json, []),
                "usage": _loads(record.usage_json, {}),
                "sources": [
                    {
                        "url": s.url, "domain": s.domain, "title": s.title,
                        "content_type": s.content_type,
                        "retrieved_at": s.retrieved_at.isoformat() if s.retrieved_at else None,
                        "content_hash": s.content_hash, "status": s.status,
                    }
                    for s in sources
                ],
                "evidence": [
                    {
                        "evidence_id": e.evidence_key, "source_id": str(e.source_id),
                        "claim": e.claim, "passage": e.passage,
                        "verification_status": e.verification_status,
                        "locator": e.locator, "observed_at": e.observed_at,
                    }
                    for e in evidence
                ],
            }

    async def cancel(self, *, user_id: str, job_id: str) -> dict[str, Any] | None:
        try:
            jid = _uid(job_id)
        except (ValueError, AttributeError):
            return None
        uid = _uid(user_id)
        async with self._factory() as session:
            record = await self._get_record(session, user_id, jid)
            if record is None:
                return None
            job = await session.get(BackgroundJob, jid)
            now = datetime.now(timezone.utc)
            if job and job.status not in TERMINAL_JOB_STATUSES:
                job.status = "cancelled"
                job.finished_at = now
                job.updated_at = now
            if record.state not in (ResearchJobState.CANCELLED.value, ResearchJobState.SUCCEEDED.value):
                record.cancel_requested = True
                record.state = ResearchJobState.CANCELLED.value
                record.finished_at = now
                record.updated_at = now
            await session.commit()
        event = self._cancel_events.get(str(jid))
        if event is not None:
            event.set()
        await self._emit(
            user_id, str(record.agent_run_id) if record.agent_run_id else None,
            "run.cancelled", {"job_id": str(jid)},
        )
        if record.agent_run_id is not None:
            async with self._factory() as session:
                run = await session.get(AgentRun, _uid(record.agent_run_id))
                if run is not None and str(run.user_id) == str(uid):
                    run.status = "cancelled"
                    run.finished_at = datetime.now(timezone.utc)
                    await session.commit()
        return await self.get_status(user_id=user_id, job_id=str(jid))

    async def execute_inline(
        self,
        *,
        user_id: str,
        job_id: str,
        worker_id: str,
        correlation_id: str | None = None,
    ) -> dict[str, Any]:
        """Run a persisted research job inline for Central Agent tool dispatch.

        Claims a bounded lease in the durable job row first so fencing checks
        in :meth:`execute_job` are identical to Celery worker execution.
        """
        jid, uid = _uid(job_id), _uid(user_id)
        now = datetime.now(timezone.utc)
        async with self._factory() as session:
            job = await session.get(BackgroundJob, jid)
            if job is None or str(job.user_id) != str(uid):
                from app.core.errors import NotFoundAppError
                raise NotFoundAppError("Research job not found.")
            if job.status in TERMINAL_JOB_STATUSES:
                from app.core.errors import ConflictAppError
                raise ConflictAppError("Research job is already in a terminal state.")
            attempt_no = int(job.attempt_count or 0) + 1
            job.attempt_count = attempt_no
            job.status = "running"
            job.lease_owner = worker_id
            job.lease_expires_at = now + timedelta(seconds=max(60, self._settings.worker_lease_seconds))
            job.started_at = job.started_at or now
            job.updated_at = now
            await session.commit()
            payload = dict(job.payload or {})
            idem = job.idempotency_key
            job_type = job.job_type
        context = JobContext(
            job_id=jid,
            job_type=job_type,
            attempt_no=attempt_no,
            worker_id=worker_id,
            user_id=uid,
            idempotency_key=idem,
            correlation_id=correlation_id,
            schedule_name=None,
            payload=payload,
        )
        await self.execute_job(context)
        result = await self.get_result(user_id=user_id, job_id=job_id)
        output = dict(result or {})
        body = output.get("result") or {}
        return {
            "job_id": job_id,
            "status": output.get("state") or body.get("status"),
            "answer": body.get("answer", ""),
            "citations": body.get("citations", []),
            "sources": output.get("sources", []),
            "warnings": output.get("warnings", []),
            "partial": bool(output.get("partial")),
            "observed_at": body.get("observed_at"),
            "usage": output.get("usage", {}),
        }

    async def execute_job(self, context: JobContext) -> dict[str, Any]:
        """Worker handler for ``research.execute``; idempotent and fenced."""
        jid = _uid(context.job_id)
        uid = _uid(context.user_id) if context.user_id else None
        if uid is None:
            raise TerminalJobError("RESEARCH_MISSING_OWNER", "Research job has no owner.")
        user_id = str(uid)
        cancel_event = asyncio.Event()
        self._cancel_events[str(jid)] = cancel_event
        try:
            async with self._factory() as session:
                record = await self._get_record(session, user_id, jid)
                if record is None:
                    raise TerminalJobError("RESEARCH_JOB_NOT_FOUND", "Research job record not found.")
                job = await session.get(BackgroundJob, jid)
                if job is None or str(job.user_id) != str(uid):
                    raise TerminalJobError("RESEARCH_JOB_NOT_FOUND", "Research job not found.")
                if record.cancel_requested or job.status == "cancelled":
                    return {"status": "cancelled", "job_id": str(jid)}
                run_id = str(record.agent_run_id) if record.agent_run_id else None
                payload = dict(context.payload or {})
                spec = self.parse_spec(payload.get("spec") or {})
                record.state = ResearchJobState.RUNNING.value
                record.updated_at = datetime.now(timezone.utc)
                await session.commit()
            await self._emit(user_id, run_id, "run.progress", {"stage": "research.started", "job_id": str(jid)})

            async def progress(stage: str, data: dict[str, Any]) -> None:
                await self._emit(user_id, run_id, "run.progress", {"stage": stage, **data})

            try:
                result = await self.make_orchestrator().run(spec, progress=progress, cancel_event=cancel_event)
            except ResearchCancelledError:
                await self._finish_cancelled(user_id, run_id, jid)
                return {"status": "cancelled", "job_id": str(jid)}
            except SearchProviderNotConfiguredError as exc:
                await self._finish_failed(user_id, run_id, jid, exc.code, exc.message)
                raise TerminalJobError(exc.code, exc.message) from None

            # Fencing CAS: never let a stale worker overwrite a newer result/cancellation.
            async with self._factory() as session:
                job = await session.get(BackgroundJob, jid)
                record = await self._get_record(session, user_id, jid)
                if (
                    job is None or record is None
                    or str(job.lease_owner) != str(context.worker_id)
                    or int(job.attempt_count) != int(context.attempt_no)
                    or job.status == "cancelled" or record.cancel_requested
                ):
                    return {"status": "ignored_stale", "job_id": str(jid)}
                now = datetime.now(timezone.utc)
                for source in result.sources:
                    exists = (await session.execute(
                        select(ResearchSourceRecord).where(
                            ResearchSourceRecord.user_id == uid,
                            ResearchSourceRecord.job_id == jid,
                            ResearchSourceRecord.url == source["url"],
                        )
                    )).scalar_one_or_none()
                    if exists is None:
                        session.add(ResearchSourceRecord(
                            user_id=uid, job_id=jid, url=source["url"],
                            domain=source["domain"], title=source["title"],
                            content_type=source["content_type"],
                            retrieved_at=datetime.fromisoformat(source["retrieved_at"])
                            if source.get("retrieved_at") else None,
                            content_hash=source["fingerprint"],
                            extraction_json=_json({"status": "fetched"}),
                        ))
                await session.flush()
                source_ids = {
                    s.url: s.id for s in (await session.execute(
                        select(ResearchSourceRecord).where(
                            ResearchSourceRecord.user_id == uid,
                            ResearchSourceRecord.job_id == jid,
                        )
                    )).scalars().all()
                }
                for item in result.evidence:
                    sid = source_ids.get(item.url)
                    if sid is None:
                        continue
                    session.add(ResearchEvidenceRecord(
                        user_id=uid, job_id=jid, source_id=sid,
                        evidence_key=item.evidence_id, claim=item.claim,
                        passage=item.passage,
                        verification_status=item.verification_status.value,
                        locator=item.locator, observed_at=item.observed_at,
                    ))
                record.state = (
                    ResearchJobState.PARTIALLY_SUCCEEDED.value if result.partial
                    else ResearchJobState.SUCCEEDED.value
                )
                record.result_json = _json(result.to_dict())
                record.warnings_json = _json([w.to_dict() for w in result.warnings])
                record.usage_json = _json(result.usage)
                record.partial = result.partial
                record.finished_at = now
                record.updated_at = now
                job.status = "succeeded"
                job.result = {
                    "research_id": str(record.id),
                    "state": record.state,
                    "partial": result.partial,
                    "citations": len(result.citations),
                }
                job.finished_at = now
                job.updated_at = now
                if run_id:
                    run = await session.get(AgentRun, _uid(run_id))
                    if run is not None and str(run.user_id) == str(uid):
                        run.status = "completed"
                        run.finished_at = now
                await session.commit()
            await self._emit(user_id, run_id, "run.completed", {"job_id": str(jid), "partial": result.partial})
            return {"status": result.status.value, "partial": result.partial, "citations": len(result.citations)}
        except (TerminalJobError, RetryableJobError):
            raise
        except SearchProviderError as exc:
            if exc.retryable:
                raise RetryableJobError(exc.code, exc.message) from None
            raise TerminalJobError(exc.code, exc.message) from None
        except Exception as exc:  # noqa: BLE001 - mapped to bounded worker retry
            if isinstance(exc, UnsafeUrlError):
                raise TerminalJobError(exc.code, exc.message) from None
            if isinstance(exc, FetchError):
                raise RetryableJobError(exc.code, exc.message) from None
            raise
        finally:
            self._cancel_events.pop(str(jid), None)

    async def _finish_cancelled(self, user_id: str, run_id: str | None, jid: uuid.UUID) -> None:
        now = datetime.now(timezone.utc)
        async with self._factory() as session:
            record = await self._get_record(session, user_id, jid)
            if record is not None:
                record.state = ResearchJobState.CANCELLED.value
                record.finished_at = now
                record.updated_at = now
            if run_id:
                run = await session.get(AgentRun, _uid(run_id))
                if run is not None and str(run.user_id) == _uid(user_id):
                    run.status = "cancelled"
                    run.finished_at = now
            await session.commit()
        await self._emit(user_id, run_id, "run.cancelled", {"job_id": str(jid)})

    async def _finish_failed(self, user_id: str, run_id: str | None, jid: uuid.UUID,
                             code: str, message: str) -> None:
        now = datetime.now(timezone.utc)
        async with self._factory() as session:
            record = await self._get_record(session, user_id, jid)
            if record is not None:
                record.state = ResearchJobState.FAILED.value
                record.warnings_json = _json([{"code": code, "message": message}])
                record.finished_at = now
                record.updated_at = now
            if run_id:
                run = await session.get(AgentRun, _uid(run_id))
                if run is not None and str(run.user_id) == _uid(user_id):
                    run.status = "failed"
                    run.error_code = code[:80]
                    run.safe_error_message = message[:500]
                    run.finished_at = now
            await session.commit()
        await self._emit(user_id, run_id, "run.failed", {"job_id": str(jid), "code": code})


def make_research_job_handler(service: ResearchService):
    async def _handle(context: JobContext) -> dict[str, Any]:
        return await service.execute_job(context)
    return _handle
