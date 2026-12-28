"""FastAPI application factory + lifespan.

Lifespan validates configuration, creates the async DB runtime when
DATABASE_URL is configured (bounded, no connection at engine creation),
wires the identity service against that runtime, and composes the Central
Agent when both DB runtime and AI configuration are present. The agent
remains runtime-optional: missing DB or AI configuration leaves its
endpoints behind the authenticated dependency and answers a safe 503.
Health endpoints stay outside /api/v1: liveness proves the process is up;
readiness proves the DB answers SELECT 1 (Architecture §27).
"""
import asyncio
import logging
import secrets
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from app.api.v1.endpoints.calendar import public_router as calendar_public_callback_router
from app.api.v1.endpoints.gmail import public_router as gmail_public_callback_router
from app.api.v1.router import api_v1_router
from app.core.config import Settings
from app.core.errors import NotFoundAppError, UnauthenticatedError, register_error_handlers
from app.core.logging import configure_logging
from app.core.middleware import RequestCorrelationMiddleware
from app.db.session import DatabaseNotConfiguredError, DatabaseRuntime, create_database_runtime, ping_database
from app.workers.redis_health import ping_redis

logger = logging.getLogger(__name__)


def create_app(settings: Settings | None = None, db_runtime: DatabaseRuntime | None = None,
               agent_components: dict | None = None) -> FastAPI:
    settings = settings or Settings()
    settings.validate_for_startup()
    configure_logging(settings.log_level)

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        app.state.settings = settings
        runtime = db_runtime
        identity_service = None
        active_agent_components = agent_components
        otp_rate_limiter = None
        otp_service = None
        research_service = None
        rate_limit_redis_client = None
        try:
            if runtime is None and settings.database_configured:
                try:
                    runtime = create_database_runtime(settings)
                except DatabaseNotConfiguredError:
                    runtime = None
            app.state.db_runtime = runtime
            if runtime is None:
                logger.warning("database_not_configured readiness_will_report_503")
            else:
                from app.domains.identity.service import IdentityService

                identity_service = IdentityService(runtime.session_factory, settings)
                if settings.auth_key_ephemeral:
                    logger.warning("auth_signing_key_ephemeral process_local_tokens")
                if active_agent_components is None and settings.ai_configured:
                    from app.agent.composition import build_agent_components

                    active_agent_components = build_agent_components(settings, runtime)
                    logger.info("agent_runtime_configured provider=arvan")
                elif active_agent_components is None:
                    logger.warning("ai_not_configured agent_endpoints_will_report_503")
            app.state.identity_service = identity_service
            app.state.agent_components = active_agent_components

            # -------------------------------------------------------------- #
            # OTP rate-limiter (from main / migration 0013_otp_challenges).   #
            # Production startup validation already requires REDIS_URL, so    #
            # production always uses the Redis backend; non-production        #
            # without Redis uses the per-process in-memory backend (test-only #
            # semantics).                                                     #
            # -------------------------------------------------------------- #
            from app.domains.identity.rate_limit import (
                InMemoryRateLimitBackend,
                OtpRateLimiter,
                OtpRateLimits,
                RedisRateLimitBackend,
            )
            limits = OtpRateLimits(
                phone_max=settings.otp_rate_limit_phone_max,
                phone_window_seconds=settings.otp_rate_limit_phone_window_seconds,
                ip_max=settings.otp_rate_limit_ip_max,
                ip_window_seconds=settings.otp_rate_limit_ip_window_seconds,
                install_max=settings.otp_rate_limit_install_max,
                install_window_seconds=settings.otp_rate_limit_install_window_seconds,
                verify_ip_max=settings.otp_rate_limit_verify_ip_max,
                verify_ip_window_seconds=settings.otp_rate_limit_verify_ip_window_seconds,
            )
            if settings.redis_configured:
                import redis.asyncio as redis_asyncio
                rate_limit_redis_client = redis_asyncio.from_url(
                    settings.redis_url, decode_responses=True
                )
                otp_rate_limiter = OtpRateLimiter(
                    RedisRateLimitBackend(rate_limit_redis_client), limits
                )
                logger.info("otp_rate_limiter=redis")
            else:
                otp_rate_limiter = OtpRateLimiter(InMemoryRateLimitBackend(), limits)
                logger.warning(
                    "otp_rate_limiter=in_memory (non-production; per-process counters only)"
                )
            app.state.otp_rate_limiter = otp_rate_limiter

            # Build and wire the OTP service (uses ephemeral secret in non-production).
            if runtime is not None:
                from app.domains.identity.otp_service import OtpService
                # Select SMS provider from configuration.
                if settings.sms_provider == "faraz" and settings.faraz_configured:
                    from app.providers.sms.faraz import FarazSmsProvider
                    sms_provider = FarazSmsProvider(
                        api_key=settings.faraz_api_key,
                        originator=settings.faraz_originator,
                        pattern_code=settings.faraz_pattern_code,
                        base_url=settings.faraz_base_url,
                        timeout_seconds=settings.faraz_timeout_seconds,
                    )
                    logger.info("sms_provider=faraz configured")
                else:
                    from app.providers.sms.fake import FakeSmsProvider
                    sms_provider = FakeSmsProvider()
                    if settings.environment == "production":
                        logger.error("sms_provider=fake in production — MISCONFIGURATION")
                    else:
                        logger.info("sms_provider=fake (development/test mode)")
                otp_service = OtpService(
                    sms_provider=sms_provider,
                    hmac_secret=settings.otp_hmac_secret_bytes,
                    ttl_seconds=settings.otp_ttl_seconds,
                    max_attempts=settings.otp_max_attempts,
                    resend_cooldown_seconds=settings.otp_resend_cooldown_seconds,
                )
                if settings.otp_hmac_secret_ephemeral:
                    logger.warning("otp_hmac_secret_ephemeral process_local_otp_only")
            app.state.otp_service = otp_service

            # -------------------------------------------------------------- #
            # Research service (from feature/search-research-engine).         #
            # Reuses the shared DB runtime and optional LLM gateway; never    #
            # creates a parallel job engine or a second Redis client.         #
            # -------------------------------------------------------------- #
            component_getter = getattr(
                active_agent_components, "get", lambda _key: None
            )
            research_service = component_getter("research_service")
            if research_service is None and runtime is not None and settings.research_enabled:
                from app.feature.research.research_service import ResearchService

                research_service = ResearchService(
                    runtime.session_factory, settings,
                    llm_gateway=component_getter("gateway"),
                )
            app.state.research_service = research_service

            yield
        finally:
            app.state.research_service = None
            app.state.otp_service = None
            app.state.otp_rate_limiter = None
            if rate_limit_redis_client is not None:
                try:
                    await rate_limit_redis_client.aclose()
                except Exception:  # noqa: BLE001 - shutdown best effort
                    pass
            app.state.agent_components = agent_components
            app.state.identity_service = None
            if runtime is not None and db_runtime is None:
                await runtime.dispose()
            app.state.db_runtime = None

    app = FastAPI(title="Hamsafar API", version="0.0.0-foundation", lifespan=lifespan)
    app.add_middleware(RequestCorrelationMiddleware)
    register_error_handlers(app)
    app.include_router(api_v1_router, prefix="/api/v1")
    # Backward-compatible unprefixed Google OAuth callback aliases so the
    # configured public redirect URIs (/calendar/oauth/callback and
    # /gmail/oauth/callback) invoke the exact same callback handlers as
    # /api/v1/... without changing env vars or Google Cloud Console settings.
    app.include_router(calendar_public_callback_router)
    app.include_router(gmail_public_callback_router)
    app.state.settings = settings
    app.state.db_runtime = db_runtime
    app.state.identity_service = None
    # Central Agent bundle injected by tests/deployment or built in lifespan;
    # None -> agent endpoints answer a safe 503 after identity resolution.
    app.state.agent_components = agent_components

    def require_operations_access(request: Request) -> None:
        if not settings.operations_token:
            raise NotFoundAppError("Resource not found.")
        provided = request.headers.get("X-Operations-Token")
        if not provided:
            authorization = request.headers.get("Authorization", "")
            scheme, _, token = authorization.partition(" ")
            if scheme.lower() == "bearer":
                provided = token.strip()
        if not provided or not secrets.compare_digest(str(provided), str(settings.operations_token)):
            raise UnauthenticatedError("Authentication required.")

    @app.get("/health/live", tags=["health"])
    def live() -> dict:
        return {"status": "alive", "service": settings.service_name}

    @app.get("/health/ready", tags=["health"])
    async def ready() -> JSONResponse:
        runtime = getattr(app.state, "db_runtime", None)
        if runtime is None:
            return JSONResponse(status_code=503, content={"status": "not_ready", "reason": "database_not_configured"})
        try:
            ok = await asyncio.wait_for(ping_database(runtime), timeout=settings.db_health_timeout_seconds)
        except Exception:
            ok = False
        if not ok:
            return JSONResponse(status_code=503, content={"status": "not_ready", "reason": "database_unreachable"})
        if settings.redis_configured:
            try:
                redis_ok = await asyncio.wait_for(
                    ping_redis(settings), timeout=settings.redis_health_timeout_seconds,
                )
            except Exception:
                redis_ok = False
            if not redis_ok:
                return JSONResponse(status_code=503, content={"status": "not_ready", "reason": "redis_unreachable"})
        elif settings.environment == "production":
            return JSONResponse(status_code=503, content={"status": "not_ready", "reason": "redis_not_configured"})
        return JSONResponse(status_code=200, content={"status": "ready", "service": settings.service_name})

    @app.get("/health/dependencies", tags=["health"])
    async def dependencies(request: Request) -> JSONResponse:
        require_operations_access(request)
        runtime = getattr(app.state, "db_runtime", None)
        db_ok = False
        if runtime is not None:
            try:
                db_ok = await asyncio.wait_for(
                    ping_database(runtime), timeout=settings.db_health_timeout_seconds,
                )
            except Exception:
                db_ok = False
        redis_status = "not_configured"
        redis_ok = True
        redis_required = settings.redis_configured or settings.environment == "production"
        if settings.redis_configured:
            try:
                redis_ok = await asyncio.wait_for(
                    ping_redis(settings), timeout=settings.redis_health_timeout_seconds,
                )
            except Exception:
                redis_ok = False
            redis_status = "ok" if redis_ok else "unavailable"
        required_redis_ok = redis_ok if redis_required else True
        healthy = bool(db_ok and required_redis_ok)
        payload = {
            "status": "ok" if healthy else "degraded",
            "dependencies": {
                "postgres": {"status": "ok" if db_ok else "unavailable", "required": True},
                "redis": {
                    "status": redis_status,
                    "required": redis_required,
                },
            },
        }
        return JSONResponse(status_code=200 if healthy else 503, content=payload)

    @app.get("/health/operational", tags=["health"])
    async def operational(request: Request) -> JSONResponse:
        require_operations_access(request)
        from app.workers.health import collect_operational_health
        from app.workers.jobs import utcnow

        runtime = getattr(app.state, "db_runtime", None)
        if runtime is None:
            return JSONResponse(
                status_code=503,
                content={"status": "unavailable", "reason": "database_not_configured"},
            )
        try:
            async with runtime.session_factory() as session:
                payload = await collect_operational_health(session, now=utcnow())
        except Exception as exc:  # noqa: BLE001 - readiness boundary
            logger.error("operational_health_failed type=%s", type(exc).__name__)
            return JSONResponse(
                status_code=503,
                content={"status": "unavailable", "reason": "operational_state_unavailable"},
            )
        return JSONResponse(status_code=200, content={"status": "ok", **payload})

    return app


app = create_app()

if __name__ == "__main__":
    import uvicorn

    uvicorn.run("app.main:app", host="127.0.0.1", port=8000, reload=False)
