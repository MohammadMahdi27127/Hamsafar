"""Shared test fixtures: app factory + fake DB runtime (no real services).

The fake session factory mimics SQLAlchemy's async_sessionmaker call
shape: `runtime.session_factory()` returns an async context manager whose
session records commit/rollback/execute. Nothing here opens a socket.
"""
import pytest
from fastapi.testclient import TestClient

from app.core.config import Settings
from app.main import create_app


class FakeSession:
    def __init__(self, fail_execute: bool = False):
        self.committed = self.rolled_back = self.closed = False
        self.fail_execute = fail_execute
        self.executed: list = []

    async def __aenter__(self):
        return self

    async def __aexit__(self, *exc):
        self.closed = True
        return False

    async def commit(self):
        self.committed = True

    async def rollback(self):
        self.rolled_back = True

    async def execute(self, statement):
        if self.fail_execute:
            raise RuntimeError("fake db down")
        self.executed.append(statement)
        return None


class FakeRuntime:
    """Duck-typed DatabaseRuntime: session_factory() -> FakeSession."""

    def __init__(self, fail_execute: bool = False):
        self._fail = fail_execute
        self.sessions: list[FakeSession] = []
        self.engine = None

    def _make_session(self):
        session = FakeSession(fail_execute=self._fail)
        self.sessions.append(session)
        return session

    @property
    def session_factory(self):
        return self._make_session

    async def dispose(self):
        pass


@pytest.fixture
def settings() -> Settings:
    return Settings(environment="test", database_url=None)


@pytest.fixture
def client(settings):
    with TestClient(create_app(settings)) as c:
        yield c


@pytest.fixture
def fake_runtime():
    return FakeRuntime()


@pytest.fixture
def client_with_db(settings, fake_runtime):
    with TestClient(create_app(settings, db_runtime=fake_runtime)) as c:
        yield c
