"""Application entry point and factory.

Scaffold only (Phase: initial scaffold). Creates the FastAPI app, mounts the
versioned API router under /api/v1, and exposes separate liveness/readiness
probes (Architecture §27). No Agent/Planner/Scanner/Memory/auth business
logic and no external-service connections are implemented here.
"""
from fastapi import FastAPI
from fastapi.responses import JSONResponse

from app.api.v1.router import api_v1_router
from app.core.config import Settings
from app.core.errors import register_error_handlers
from app.core.logging import configure_logging

# Readiness in scaffold intentionally reports "not_configured" instead of
# claiming a dependency is ready: no DB/Redis/provider is connected yet and
# their real plans are BLOCKED in F.12 (B-01..B-03). Liveness only proves
# the process is up.
def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or Settings()
    configure_logging(settings.log_level)
    app = FastAPI(title="Hamsafar API", version="0.0.0-scaffold")
    register_error_handlers(app)
    app.include_router(api_v1_router, prefix="/api/v1")

    @app.get("/health/live", tags=["health"])
    def live() -> dict[str, str]:
        return {"status": "alive"}

    @app.get("/health/ready", tags=["health"])
    def ready() -> JSONResponse:
        return JSONResponse(status_code=503, content={"status": "not_ready", "reason": "dependencies_not_configured_in_scaffold"})

    app.state.settings = settings
    return app

app = create_app()

if __name__ == "__main__":
    import uvicorn
    uvicorn.run("app.main:app", host="127.0.0.1", port=8000, reload=False)
