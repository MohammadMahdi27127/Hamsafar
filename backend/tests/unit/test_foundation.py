"""Foundation unit tests: config fail-safety, correlation IDs, error
envelope, DB-not-configured behaviour, session transaction boundary."""
import asyncio

import pytest

from app.core.config import ConfigurationError, Settings
from app.core.errors import DependencyUnavailableError
from app.core.middleware import RequestCorrelationMiddleware  # noqa: F401  (imported via app)
from app.core.security import reject_client_supplied_identity
from app.db.session import DatabaseNotConfiguredError, create_database_runtime, session_scope
from app.api.deps import get_db_session


def test_missing_database_url_fails_safely(settings):
    with pytest.raises(DatabaseNotConfiguredError, match="DATABASE_URL"):
        create_database_runtime(settings)


def test_production_requires_database_url():
    with pytest.raises(ConfigurationError, match="DATABASE_URL is required"):
        Settings(environment="production", database_url=None).validate_for_startup()


def test_invalid_log_level_rejected():
    with pytest.raises(ConfigurationError, match="LOG_LEVEL"):
        Settings(environment="test", log_level="VERBOSE").validate_for_startup()


def test_correlation_id_echoed_and_generated(client):
    r = client.get("/health/live", headers={"X-Request-ID": "req-test-123"})
    assert r.headers["x-request-id"] == "req-test-123"
    r2 = client.get("/health/live", headers={"X-Request-ID": "bad id with spaces"})
    assert r2.headers["x-request-id"] and " " not in r2.headers["x-request-id"]


def test_error_envelope_on_404(client):
    r = client.get("/api/v1/nope")
    assert r.status_code == 404
    err = r.json()["error"]
    assert err["code"] == "NOT_FOUND" and err["request_id"] == r.headers["x-request-id"]


def test_client_user_id_is_never_identity():
    from app.core.errors import UnauthenticatedError
    with pytest.raises(UnauthenticatedError):
        reject_client_supplied_identity(payload_user_id="some-user")


def test_ready_with_fake_db(client_with_db, fake_runtime):
    r = client_with_db.get("/health/ready")
    assert r.status_code == 200 and r.json()["status"] == "ready"
    assert fake_runtime.sessions and fake_runtime.sessions[-1].executed


def test_session_scope_commits_and_rolls_back(fake_runtime):
    async def ok():
        async with session_scope(fake_runtime) as s:
            pass
        assert fake_runtime.sessions[-1].committed and fake_runtime.sessions[-1].closed

    async def bad():
        with pytest.raises(RuntimeError):
            async with session_scope(fake_runtime):
                raise RuntimeError("boom")
        assert fake_runtime.sessions[-1].rolled_back

    asyncio.run(ok())
    asyncio.run(bad())


def test_get_db_session_without_database_is_503():
    class FakeState:
        db_runtime = None

    class FakeApp:
        state = FakeState()

    class FakeRequest:
        app = FakeApp()

    async def _call():
        gen = get_db_session(FakeRequest())  # type: ignore[arg-type]
        await gen.__anext__()

    with pytest.raises(DependencyUnavailableError):
        asyncio.run(_call())
