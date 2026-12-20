"""Phase 1 identity/session/device integration tests over a real async DB.

Uses a temporary SQLite file with the canonical ORM metadata only to
exercise the actual async session lifecycle (commit/rollback), token
rotation and endpoint behaviour without external services. PostgreSQL
remains the production system of record.
"""
from __future__ import annotations

import asyncio
import base64
import uuid

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

import app.db.models  # noqa: F401 - populate Base.metadata
from app.core.config import ConfigurationError, Settings
from app.db.base import Base
from app.db.session import DatabaseRuntime
from app.main import create_app

SIGNING_KEY = base64.b64encode(b"k" * 32).decode("ascii")


@pytest.fixture
def sqlite_runtime(tmp_path):
    engine = create_async_engine(
        f"sqlite+aiosqlite:///{tmp_path.as_posix()}/identity.db",
        future=True,
    )
    session_factory = async_sessionmaker(engine, expire_on_commit=False)

    async def _create() -> None:
        async with engine.begin() as connection:
            await connection.run_sync(Base.metadata.create_all)

    asyncio.run(_create())
    runtime = DatabaseRuntime(engine=engine, session_factory=session_factory)
    yield runtime
    asyncio.run(runtime.dispose())


def _settings(**overrides) -> Settings:
    values = dict(
        environment="test",
        database_url="sqlite+aiosqlite:///unused.db",
        auth_signing_key=SIGNING_KEY,
        dev_auth_enabled=True,
    )
    values.update(overrides)
    return Settings(**values)


@pytest.fixture
def identity_client(sqlite_runtime):
    settings = _settings()
    with TestClient(create_app(settings, db_runtime=sqlite_runtime)) as client:
        yield client


def _dev_session(client: TestClient, **body):
    payload = {"installation_id": str(uuid.uuid4()), "platform": "android"}
    payload.update(body)
    return client.post("/api/v1/auth/dev/session", json=payload)


def _auth(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


def test_dev_session_disabled_by_default(sqlite_runtime):
    settings = _settings(dev_auth_enabled=False)
    with TestClient(create_app(settings, db_runtime=sqlite_runtime)) as client:
        response = _dev_session(client)
    assert response.status_code == 404


def test_production_requires_signing_key_and_forbids_dev_auth():
    with pytest.raises(ConfigurationError, match="HAMSAFAR_AUTH_SIGNING_KEY"):
        Settings(
            environment="production",
            database_url="postgresql+asyncpg://u:p@localhost/db",
            auth_signing_key=None,
        ).validate_for_startup()
    with pytest.raises(ConfigurationError, match="HAMSAFAR_DEV_AUTH_ENABLED"):
        Settings(
            environment="production",
            database_url="postgresql+asyncpg://u:p@localhost/db",
            auth_signing_key=SIGNING_KEY,
            dev_auth_enabled=True,
        ).validate_for_startup()


def test_dev_session_refresh_rotation_and_reuse_detection(identity_client):
    phone = "+989121234567"
    installation_id = str(uuid.uuid4())
    created = _dev_session(
        identity_client,
        installation_id=installation_id,
        phone_e164=phone,
        display_name="Test User",
    )
    assert created.status_code == 200, created.text
    tokens = created.json()
    assert tokens["token_type"] == "Bearer" and tokens["expires_in"] > 0
    assert tokens["device_id"] and tokens["session_id"]
    user_id = tokens["user_id"]
    device_id = tokens["device_id"]

    # Protected endpoint rejects unauthenticated and query-string tokens.
    assert identity_client.get("/api/v1/planner/tasks").status_code == 401
    query = identity_client.get(
        f"/api/v1/auth/sessions?access_token={tokens['access_token']}"
    )
    assert query.status_code == 401

    # Tampered access token fails closed.
    tampered = tokens["access_token"][:-2] + "xx"
    assert identity_client.get(
        "/api/v1/auth/sessions", headers=_auth(tampered)
    ).status_code == 401

    sessions = identity_client.get(
        "/api/v1/auth/sessions", headers=_auth(tokens["access_token"])
    )
    assert sessions.status_code == 200
    items = sessions.json()["items"]
    assert len(items) == 1 and items[0]["current"] is True
    assert items[0]["device_id"] == device_id

    # Device registration under the authenticated user attaches to session.
    new_installation = str(uuid.uuid4())
    registered = identity_client.post(
        "/api/v1/devices/register",
        headers=_auth(tokens["access_token"]),
        json={
            "installation_id": new_installation,
            "platform": "android",
            "app_version": "0.1.0",
            "device_label": "Pixel",
        },
    )
    assert registered.status_code == 201, registered.text
    assert registered.json()["id"] != device_id
    assert registered.json()["installation_id"] == new_installation

    # Refresh rotates the opaque refresh token and issues a new access token.
    rotated = identity_client.post(
        "/api/v1/auth/token/refresh",
        json={"refresh_token": tokens["refresh_token"]},
    )
    assert rotated.status_code == 200, rotated.text
    rotated_tokens = rotated.json()
    assert rotated_tokens["refresh_token"] != tokens["refresh_token"]
    assert rotated_tokens["access_token"] != tokens["access_token"]

    # Replaying the consumed refresh token revokes the whole family.
    reused = identity_client.post(
        "/api/v1/auth/token/refresh",
        json={"refresh_token": tokens["refresh_token"]},
    )
    assert reused.status_code == 401
    assert reused.json()["error"]["code"] == "UNAUTHENTICATED"
    assert identity_client.get(
        "/api/v1/auth/sessions", headers=_auth(rotated_tokens["access_token"])
    ).status_code == 401
    assert identity_client.post(
        "/api/v1/auth/token/refresh",
        json={"refresh_token": rotated_tokens["refresh_token"]},
    ).status_code == 401

    # Same phone + installation maps to the same user/device on new login.
    again = _dev_session(
        identity_client,
        installation_id=installation_id,
        phone_e164=phone,
    )
    assert again.status_code == 200, again.text
    assert again.json()["user_id"] == user_id
    assert again.json()["device_id"] == device_id

    # Logout revokes only the current session.
    assert identity_client.post(
        "/api/v1/auth/logout", headers=_auth(again.json()["access_token"])
    ).status_code == 204
    assert identity_client.get(
        "/api/v1/auth/sessions", headers=_auth(again.json()["access_token"])
    ).status_code == 401


def test_session_ownership_and_logout_all(identity_client):
    user_a = _dev_session(identity_client).json()
    user_b = _dev_session(identity_client).json()
    assert user_a["user_id"] != user_b["user_id"]

    # User A cannot revoke user B's session (404, not leaked).
    forbidden = identity_client.delete(
        f"/api/v1/auth/sessions/{user_b['session_id']}",
        headers=_auth(user_a["access_token"]),
    )
    assert forbidden.status_code == 404

    # User A logout-all does not affect user B.
    assert identity_client.post(
        "/api/v1/auth/logout-all", headers=_auth(user_a["access_token"])
    ).status_code == 204
    assert identity_client.get(
        "/api/v1/auth/sessions", headers=_auth(user_a["access_token"])
    ).status_code == 401
    assert identity_client.get(
        "/api/v1/auth/sessions", headers=_auth(user_b["access_token"])
    ).status_code == 200
