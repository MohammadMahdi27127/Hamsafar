"""Async database engine/session foundation (SQLAlchemy 2.x asynchronous).

- Engine creation is lazy/config-driven: nothing connects at import time,
  no endpoint/credential is hard-coded; creating an async engine opens no
  connection until first use.
- `session_scope` is the transaction boundary: commit on success, rollback on error, always close.
- Uses the async PostgreSQL driver ``postgresql+asyncpg`` (selected in B-01);
  create_async_engine handles the async URL. Production wiring is one line once
  DATABASE_URL (including driver scheme) is finalised.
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

