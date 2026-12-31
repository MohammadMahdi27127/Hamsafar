"""Phase 4 device capability synchronization tests.

Two layers:
- pure contract/policy tests for the capability catalog and the Policy
  Engine permission gate (no DB);
- API tests over a real async SQLite database exercising the authenticated
  device endpoints (dev-session bootstrap -> device registration ->
  capability report -> identity resolution), including ownership, staleness
  and revocation behaviour.
"""
from __future__ import annotations

import asyncio
import base64
import uuid
from datetime import datetime, timedelta, timezone

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

import app.db.models  # noqa: F401 - populate Base.metadata
from app.agent.policy_engine import ALLOW, DENY, PolicyContext, PolicyEngine
from app.agent.tool_registry import ToolManifest
from app.core.config import Settings
from app.core.errors import ValidationAppError
from app.db.base import Base
from app.db.session import DatabaseRuntime
from app.domains.identity.capabilities import (
    granted_capability_ids,
    validate_capability_report,
)
from app.domains.identity.service import IdentityService
from app.main import create_app

SIGNING_KEY = base64.b64encode(b"k" * 32).decode("ascii")

READ_SMS = "android.permission.READ_SMS"
USAGE_ACCESS = "android.permission.PACKAGE_USAGE_STATS"
MEDIA_READ = "hamsafar.permission.MEDIA_READ"


def _manifest(required: list[str]) -> ToolManifest:
    return ToolManifest(
        tool_name="sms.read_messages",
        tool_version="1.0.0",
        execution_target="android",
        required_permissions=required,
    )


async def _evaluate(*, context: PolicyContext, required: list[str]):
    return await PolicyEngine().evaluate(
        _manifest(required), requested_version="1.0.0", context=context)


# -- contract -----------------------------------------------------------------

def test_capability_report_validation_catalog_and_states():
    validated = validate_capability_report({READ_SMS: "granted", USAGE_ACCESS: "not_determined"})
    assert validated == {READ_SMS: "granted", USAGE_ACCESS: "not_determined"}
    for bad in (
        {"android.permission.ARBITRARY": "granted"},
        {READ_SMS: "yes"},
        {READ_SMS: None},
        "not-a-map",
        {"x" * 200: "granted"},
    ):
        with pytest.raises(ValidationAppError):
            validate_capability_report(bad)


def test_granted_capability_ids_distinguishes_unknown_from_empty():
    assert granted_capability_ids(None) is None
    assert granted_capability_ids({}) == frozenset()
    assert granted_capability_ids({READ_SMS: "granted", MEDIA_READ: "denied"}) == frozenset({READ_SMS})


@pytest.mark.asyncio
async def test_policy_allows_granted_and_not_determined_capabilities():
    granted = PolicyContext(user_id="u", device_id="d",
                            capability_states={READ_SMS: "granted"})
    assert (await _evaluate(context=granted, required=[READ_SMS])).outcome == ALLOW
    # not_determined -> the device-side permission flow is the required user
    # interaction; the OS gate still blocks execution until it is granted.
    pending = PolicyContext(user_id="u", device_id="d",
                            capability_states={READ_SMS: "not_determined"})
    assert (await _evaluate(context=pending, required=[READ_SMS])).outcome == ALLOW


@pytest.mark.asyncio
async def test_policy_denies_each_unusable_capability_state():
    cases = {
        "denied": "capability_denied:" + READ_SMS,
        "unsupported": "capability_unsupported:" + READ_SMS,
    }
    for state, expected_reason in cases.items():
        context = PolicyContext(user_id="u", device_id="d",
                                capability_states={READ_SMS: state})
        decision = await _evaluate(context=context, required=[READ_SMS])
        assert decision.outcome == DENY
        assert expected_reason in decision.reasons
    missing = PolicyContext(user_id="u", device_id="d",
                            capability_states={MEDIA_READ: "granted"})
    assert (await _evaluate(context=missing, required=[READ_SMS])).reasons == (
        f"missing_permission:{READ_SMS}",)


@pytest.mark.asyncio
async def test_policy_fails_closed_without_any_capability_report():
    decision = await _evaluate(
        context=PolicyContext(user_id="u", device_id="d"), required=[READ_SMS])
    assert decision.outcome == DENY
    assert decision.reasons == ("permissions_unknown",)


# -- API + persistence ---------------------------------------------------------

@pytest.fixture
def sqlite_runtime(tmp_path):
    engine = create_async_engine(
        f"sqlite+aiosqlite:///{tmp_path.as_posix()}/capabilities.db", future=True)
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
def capability_client(sqlite_runtime):
    with TestClient(create_app(_settings(), db_runtime=sqlite_runtime)) as client:
        yield client


def _auth(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


def _register_device(client: TestClient) -> tuple[str, str]:
    """Dev-session + real device registration; returns (access_token, device_id)."""
    session = client.post("/api/v1/auth/dev/session", json={
        "installation_id": str(uuid.uuid4()), "platform": "android"})
    assert session.status_code == 200, session.text
    token = session.json()["access_token"]
    registered = client.post("/api/v1/devices/register", json={
        "installation_id": str(uuid.uuid4()), "platform": "android"},
        headers=_auth(token))
    assert registered.status_code == 201, registered.text
    return token, registered.json()["id"]


def _report(client: TestClient, token: str, device_id: str, capabilities: dict,
            observed_at: datetime | None = None):
    return client.post(
        f"/api/v1/devices/{device_id}/capabilities",
        json={
            "capabilities": capabilities,
            "observed_at": (observed_at or datetime.now(timezone.utc)).isoformat(),
        },
        headers=_auth(token),
    )


def _identity_states(sqlite_runtime, token: str) -> dict | None:
    async def _resolve():
        service = IdentityService(sqlite_runtime.session_factory, _settings())
        return await service.authenticate_access_token(token)

    identity = asyncio.run(_resolve())
    return None if identity.capability_states is None else dict(identity.capability_states)


def test_capability_report_is_stored_and_resolves_into_identity(capability_client, sqlite_runtime):
    token, device_id = _register_device(capability_client)
    # No report yet -> unknown, and granted_permissions is unresolved.
    assert _identity_states(sqlite_runtime, token) is None

    response = _report(capability_client, token, device_id, {
        READ_SMS: "granted",
        USAGE_ACCESS: "not_determined",
        MEDIA_READ: "unsupported",
    })
    assert response.status_code == 200, response.text
    assert response.json()["status"] == "recorded"

    states = _identity_states(sqlite_runtime, token)
    assert states == {
        READ_SMS: "granted",
        USAGE_ACCESS: "not_determined",
        MEDIA_READ: "unsupported",
    }

    # Revocation must be reflected by the next (newer) report.
    newer = datetime.now(timezone.utc) + timedelta(seconds=5)
    revoked = _report(capability_client, token, device_id, {READ_SMS: "denied"},
                      observed_at=newer)
    assert revoked.status_code == 200, revoked.text
    assert _identity_states(sqlite_runtime, token) == {READ_SMS: "denied"}


def test_capability_report_rejects_unknown_ids_and_states(capability_client, sqlite_runtime):
    token, device_id = _register_device(capability_client)
    unknown = _report(capability_client, token, device_id, {"x.y.z": "granted"})
    assert unknown.status_code == 422
    bad_state = _report(capability_client, token, device_id, {READ_SMS: "maybe"})
    assert bad_state.status_code == 422
    # A rejected report must not have stored anything.
    assert _identity_states(sqlite_runtime, token) is None


def test_stale_capability_report_is_rejected(capability_client, sqlite_runtime):
    token, device_id = _register_device(capability_client)
    first = datetime.now(timezone.utc)
    assert _report(capability_client, token, device_id, {READ_SMS: "granted"},
                   observed_at=first).status_code == 200
    stale = _report(capability_client, token, device_id, {READ_SMS: "denied"},
                    observed_at=first - timedelta(minutes=5))
    assert stale.status_code == 409
    # The newer stored state survived the stale overwrite attempt.
    assert _identity_states(sqlite_runtime, token) == {READ_SMS: "granted"}


def test_report_is_rejected_for_a_device_not_bound_to_the_session(capability_client):
    token, _ = _register_device(capability_client)
    other_installation = str(uuid.uuid4())
    other = capability_client.post("/api/v1/devices/register", json={
        "installation_id": other_installation, "platform": "android"},
        headers=_auth(token))
    # Registering another installation rebinds the session to that device.
    assert other.status_code == 201, other.text
    first_device_of_same_user = other.json()["id"]
    second = capability_client.post("/api/v1/devices/register", json={
        "installation_id": str(uuid.uuid4()), "platform": "android"},
        headers=_auth(token))
    assert second.status_code == 201, second.text
    assert second.json()["id"] != first_device_of_same_user
    # The session is now bound to the newest device; the older one of the SAME
    # user must be rejected as not session-bound.
    rejected = _report(capability_client, token, first_device_of_same_user,
                       {READ_SMS: "granted"})
    assert rejected.status_code == 403


def test_another_account_cannot_report_for_a_foreign_device(capability_client, sqlite_runtime):
    token_a, device_a = _register_device(capability_client)
    token_b, _ = _register_device(capability_client)
    foreign = _report(capability_client, token_b, device_a, {READ_SMS: "granted"})
    assert foreign.status_code == 403
    # Account A's device state is untouched by B's attempt.
    assert _identity_states(sqlite_runtime, token_a) is None


def test_capability_report_requires_authentication(capability_client):
    token, device_id = _register_device(capability_client)
    unauthenticated = capability_client.post(
        f"/api/v1/devices/{device_id}/capabilities",
        json={"capabilities": {READ_SMS: "granted"},
              "observed_at": datetime.now(timezone.utc).isoformat()},
    )
    assert unauthenticated.status_code == 401
