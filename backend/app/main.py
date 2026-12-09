from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from .api.telemetry import router as telemetry_router
from .config import settings
from .database import Base, engine
from .models import telemetry as _telemetry_models  # noqa: F401

app = FastAPI(title="Hamsafar Diagnostics API", version="1.0.0")
app.include_router(telemetry_router)


@app.on_event("startup")
def create_tables():
    Base.metadata.create_all(bind=engine)


@app.middleware("http")
async def request_size_limit(request: Request, call_next):
    length = request.headers.get("content-length")
    if length:
        try:
            if int(length) > settings.max_request_bytes:
                return JSONResponse(status_code=413, content={"detail": "Request too large"})
        except ValueError:
            return JSONResponse(status_code=400, content={"detail": "Invalid Content-Length"})
    return await call_next(request)


@app.get("/health")
def health():
    return {"status": "ok", "service": "hamsafar-diagnostics"}
