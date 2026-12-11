"""Reusable FastAPI dependencies (shared infrastructure only)."""
from collections.abc import AsyncIterator

from fastapi import Request

from app.core.config import Settings
from app.core.errors import DependencyUnavailableError
from app.db.session import DatabaseRuntime, session_scope


def get_settings(request: Request) -> Settings:
    return request.app.state.settings


async def get_db_session(request: Request) -> AsyncIterator:
    """Yield a transactional session, or a safe 503 if DB is not configured."""
    runtime: DatabaseRuntime | None = getattr(request.app.state, "db_runtime", None)
    if runtime is None:
        raise DependencyUnavailableError("Database is not configured (set DATABASE_URL).")
    async with session_scope(runtime) as session:
        yield session
