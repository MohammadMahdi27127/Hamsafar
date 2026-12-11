"""Async database engine/session foundation (SQLAlchemy 2.x).

- Engine creation is lazy/config-driven: nothing connects at import time,
  no endpoint/credential is hard-coded; creating an async engine opens no
  connection until first use.
- `session_scope` is the transaction boundary: commit on clean exit,
  rollback on exception, always close.
- The PostgreSQL async driver (asyncpg vs psycopg) is NOT selected here —
  it depends on the blocked real plan/endpoint decision (B-01/F.12).
  `create_database_runtime` accepts an injectable engine factory so tests
  use fakes; production wiring is one line once DATABASE_URL (incl. driver
  scheme) is finalised.
"""
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from dataclasses import dataclass
from typing import Callable

from sqlalchemy.ext.asyncio import AsyncEngine, AsyncSession, async_sessionmaker, create_async_engine

from app.core.config import Settings


class DatabaseNotConfiguredError(RuntimeError):
    """DATABASE_URL missing — fail safely with an actionable message."""


@dataclass
class DatabaseRuntime:
    engine: AsyncEngine
    session_factory: async_sessionmaker[AsyncSession]
    _owns_engine: bool = True

    async def dispose(self) -> None:
        if self._owns_engine:
            await self.engine.dispose()


EngineFactory = Callable[..., AsyncEngine]


def create_database_runtime(settings: Settings, engine_factory: EngineFactory = create_async_engine) -> DatabaseRuntime:
    if not settings.database_configured:
        raise DatabaseNotConfiguredError(
            "DATABASE_URL is not set. Set it in the environment "
            "(see backend/.env.example); no default endpoint is provided."
        )
    engine = engine_factory(settings.database_url, echo=settings.database_echo, pool_pre_ping=True, future=True)
    return DatabaseRuntime(engine=engine, session_factory=async_sessionmaker(engine, expire_on_commit=False))


@asynccontextmanager
async def session_scope(runtime: DatabaseRuntime) -> AsyncIterator[AsyncSession]:
    """Transactional session: commit on success, rollback on error, always close."""
    async with runtime.session_factory() as session:
        try:
            yield session
            await session.commit()
        except BaseException:
            await session.rollback()
            raise


async def ping_database(runtime: DatabaseRuntime) -> bool:
    """Readiness probe. Returns False (never raises) if the DB is unreachable."""
    from sqlalchemy import text

    try:
        async with runtime.session_factory() as session:
            await session.execute(text("SELECT 1"))
        return True
    except Exception:
        return False

