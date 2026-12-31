"""Phase 7 Scanner tests.

Backend records only summaries/minimal findings synced *by* the
device: evidence privacy rejections, per-finding accept/reject,
upsert idempotence, ownership (404 across users), session creation
idempotency, and the Central Agent tool manifests (android-only,
read-only, no destructive tools). SQLite test DB only; endpoint
smoke via the app with the identity dependency overridden (B-12
auth strategy is unresolved upstream).
"""
import asyncio
import uuid

import pytest
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.core.errors import ConflictAppError, NotFoundAppError, ValidationAppError
from app.db.base import Base
from app.db.models import agent as _agent_models  # noqa: F401
from app.db.models import planner as _planner_models  # noqa: F401  (metadata completeness)
from app.db.models import scanner as _scanner_models  # noqa: F401
from app.db.models.agent import Device, User
from app.domains.scanner.service import ScannerService

USER = str(uuid.uuid4())
OTHER = str(uuid.uuid4())
DEVICE = uuid.uuid4()


async def _setup(tmp_path):
    url = f"sqlite+aiosqlite:///{tmp_path}/scanner.db"
    engine = create_async_engine(url, poolclass=NullPool, connect_args={"timeout": 30})
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    async with factory() as session:
        session.add(User(id=uuid.UUID(USER), timezone="UTC", status="active"))
        session.add(User(id=uuid.UUID(OTHER), timezone="UTC", status="active"))
        session.add(Device(id=DEVICE, user_id=uuid.UUID(USER),
                           installation_id=uuid.uuid4(), platform="android"))
        await session.commit()
    return engine, factory


def _run(tmp_path, coro_fn):
    async def scenario():
        engine, factory = await _setup(tmp_path)
        try:
            await coro_fn(factory)
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def _good_finding(**overrides):
    finding = {
        "category": "storage_pressure",
        "severity": "medium",
        "title": "Storage space is low",
        "evidence": {"free_percent": 7},
        "confidence": 0.95,
        "recommendation": {"action": "review_large_files"},
    }
    finding.update(overrides)
    return finding


# -- sessions ---------------------------------------------------------------

def test_create_get_list_session(tmp_path):
    async def scenario(factory):
        svc = ScannerService(factory)
        created = await svc.create_session(USER, {
            "device_id": str(DEVICE), "report_type": "hygiene", "status": "running",
            "summary": {"internal_free_percent": 7},
        })
        assert created["status"] == "running"
        fetched = await svc.get_session(USER, created["id"])
        assert fetched["id"] == created["id"]
        page = await svc.list_sessions(USER, limit=10)
        assert [item["id"] for item in page["items"]] == [created["id"]]
        assert page["next_cursor"] is None

    _run(tmp_path, scenario)


def test_create_session_validation_and_device_ownership(tmp_path):
    async def scenario(factory):
        svc = ScannerService(factory)
        with pytest.raises(ValidationAppError):
            await svc.create_session(USER, {"report_type": "nonsense"})
        # device_id is required (registered device); null/missing never accepted.
        with pytest.raises(ValidationAppError):
            await svc.create_session(USER, {"report_type": "hygiene"})
        with pytest.raises(ValidationAppError):
            await svc.create_session(USER, {"report_type": "hygiene", "device_id": None})
        # partial is a valid session status (degraded scan, never completed).
        partial = await svc.create_session(
            USER, {"device_id": str(DEVICE), "report_type": "hygiene", "status": "partial"})
        assert partial["status"] == "partial"
        with pytest.raises(ValidationAppError):
            await svc.create_session(USER, {"report_type": "hygiene", "status": "bogus"})
        with pytest.raises(NotFoundAppError):
            await svc.create_session(USER, {"report_type": "hygiene", "device_id": str(uuid.uuid4())})
        with pytest.raises(NotFoundAppError):
            await svc.create_session(OTHER, {"report_type": "hygiene", "device_id": str(DEVICE)})
        with pytest.raises(ValidationAppError):
            await svc.create_session(USER, {"report_type": "hygiene",
                                            "summary": {"blob": "x" * 20000}})

    _run(tmp_path, scenario)


# -- findings sync ------------------------------------------------------------

def test_sync_accepts_valid_and_rejects_local_only_evidence(tmp_path):
    async def scenario(factory):
        svc = ScannerService(factory)
        session = await svc.create_session(USER, {"device_id": str(DEVICE), "report_type": "storage"})
        outcome = await svc.sync_session(USER, session["id"], {
            "status": "completed",
            "findings": [
                _good_finding(),
                _good_finding(title="Leaky", evidence={"path": "/sdcard/DCIM/secret.jpg"}),
                _good_finding(title="Named", evidence={"file_name": "photo.jpg"}),
                _good_finding(title="Bad severity", severity="catastrophic"),
                _good_finding(title="Oversized", evidence={"note": "y" * 5000}),
                _good_finding(title="Bad confidence", confidence=1.5),
                "not-a-dict",
            ],
        })
        assert outcome == {"accepted": 1, "rejected": 6}
        updated = await svc.get_session(USER, session["id"])
        assert updated["status"] == "completed"
        assert updated["completed_at"] is not None
        listed = await svc.list_findings(USER, report_id=session["id"])
        assert len(listed["items"]) == 1
        assert listed["items"][0]["evidence"] == {"free_percent": 7}
        assert listed["items"][0]["recommendation"] == {"action": "review_large_files"}

    _run(tmp_path, scenario)


def test_sync_upsert_by_client_id_and_cross_report_reuse(tmp_path):
    async def scenario(factory):
        svc = ScannerService(factory)
        first = await svc.create_session(USER, {"device_id": str(DEVICE), "report_type": "hygiene"})
        second = await svc.create_session(USER, {"device_id": str(DEVICE), "report_type": "hygiene"})
        finding_id = str(uuid.uuid4())
        outcome = await svc.sync_session(USER, first["id"],
                                         {"findings": [_good_finding(id=finding_id)]})
        assert outcome["accepted"] == 1
        outcome = await svc.sync_session(
            USER, first["id"],
            {"findings": [_good_finding(id=finding_id, title="Updated title")]})
        assert outcome["accepted"] == 1
        fetched = await svc.get_finding(USER, finding_id)
        assert fetched["title"] == "Updated title"
        # Same finding id under a different report must be rejected, not stolen.
        outcome = await svc.sync_session(USER, second["id"],
                                         {"findings": [_good_finding(id=finding_id)]})
        assert outcome == {"accepted": 0, "rejected": 1}

    _run(tmp_path, scenario)


def test_cross_user_access_is_not_found(tmp_path):
    async def scenario(factory):
        svc = ScannerService(factory)
        session = await svc.create_session(USER, {"device_id": str(DEVICE), "report_type": "hygiene"})
        await svc.sync_session(USER, session["id"], {"findings": [_good_finding()]})
        with pytest.raises(NotFoundAppError):
            await svc.get_session(OTHER, session["id"])
        with pytest.raises(NotFoundAppError):
            await svc.sync_session(OTHER, session["id"], {"findings": [_good_finding()]})
        page = await svc.list_findings(OTHER)
        assert page["items"] == []

    _run(tmp_path, scenario)


# -- idempotency ----------------------------------------------------------------

def test_create_session_idempotent_replay(tmp_path):
    async def scenario(factory):
        svc = ScannerService(factory)
        body = {"device_id": str(DEVICE), "report_type": "storage", "status": "queued"}

        async def producer(session):
            return 201, await svc.create_session(USER, body)

        status1, first = await svc.run_idempotent(
            USER, scope="scanner.sessions.create", key="key-1",
            request_obj=body, producer=producer)
        status2, second = await svc.run_idempotent(
            USER, scope="scanner.sessions.create", key="key-1",
            request_obj=body, producer=producer)
        assert status1 == status2 == 201
        assert first["id"] == second["id"]
        with pytest.raises(ConflictAppError):
            await svc.run_idempotent(
                USER, scope="scanner.sessions.create", key="key-1",
                request_obj={"device_id": str(DEVICE), "report_type": "hygiene"}, producer=producer)

    _run(tmp_path, scenario)


# -- tool registry ----------------------------------------------------------------

def test_scanner_tool_manifests_are_android_readonly():
    from app.agent.scanner_tools import register_scanner_tools
    from app.agent.tool_registry import ToolRegistry

    registry = ToolRegistry()
    manifests = register_scanner_tools(registry)
    names = {m.tool_name for m in manifests}
    assert "scanner.request_app_uninstall" not in names
    assert "scanner.request_file_delete" not in names
    for manifest in manifests:
        assert manifest.execution_target == "android"
        assert manifest.confirmation_policy == "never"
        assert manifest.risk_level == "low"
    usage = registry.lookup("scanner.get_usage_stats")
    assert "android.permission.PACKAGE_USAGE_STATS" in usage.required_permissions
    large = registry.lookup("scanner.find_large_files")
    assert "hamsafar.permission.MEDIA_READ" in large.required_permissions
    # Phase 3 application launcher: real Android tool, validated package input.
    open_app = registry.lookup("scanner.open_app")
    assert open_app.execution_target == "android"
    assert open_app.confirmation_policy == "never"
    assert open_app.risk_level == "low"
    assert open_app.idempotent is True
    assert open_app.required_permissions == []
    registry.validate_input(open_app, {"package_name": "app.hamsafar.android"})
    registry.validate_output(open_app, {
        "status": "succeeded", "observed_at": None, "coverage": {},
        "limitations": [], "opened": True, "package_name": "app.hamsafar.android",
    })
    # Input/output schemas are valid and enforce the Android-side bounds.
    registry.validate_input(usage, {"window_hours": 24})
    registry.validate_output(usage, {
        "status": "permission_required", "coverage": {}, "limitations": [],
        "usage": [],
    })


# -- HTTP smoke ---------------------------------------------------------------------

def test_scanner_endpoints_require_key_and_replay(tmp_path):
    from fastapi.testclient import TestClient

    from app.api.v1.deps import get_scanner_service
    from app.core.config import Settings
    from app.core.security import require_authenticated_identity
    from app.main import create_app

    async def scenario(factory):
        app = create_app(Settings(environment="test", database_url=None))
        app.dependency_overrides[get_scanner_service] = lambda: ScannerService(factory)
        app.dependency_overrides[require_authenticated_identity] = (
            lambda: {"user_id": USER})
        with TestClient(app, raise_server_exceptions=False) as client:
            missing = client.post("/api/v1/scanner/sessions",
                                  json={"device_id": str(DEVICE), "report_type": "hygiene"})
            assert missing.status_code == 422
            assert missing.json()["error"]["code"] == "VALIDATION_ERROR"
            created = client.post(
                "/api/v1/scanner/sessions", json={"device_id": str(DEVICE), "report_type": "hygiene"},
                headers={"Idempotency-Key": "http-key-1"})
            assert created.status_code == 201, created.text
            replay = client.post(
                "/api/v1/scanner/sessions", json={"device_id": str(DEVICE), "report_type": "hygiene"},
                headers={"Idempotency-Key": "http-key-1"})
            assert replay.json()["id"] == created.json()["id"]
            sid = created.json()["id"]
            synced = client.post(
                f"/api/v1/scanner/sessions/{sid}/sync",
                json={"status": "completed", "findings": [_good_finding()]},
                headers={"Idempotency-Key": "http-key-2"})
            assert synced.json() == {"accepted": 1, "rejected": 0}
            listing = client.get("/api/v1/scanner/findings",
                                 params={"report_id": sid})
            assert len(listing.json()["items"]) == 1

    _run(tmp_path, scenario)


# -- contract consistency (Android/Backend/DATA_DICTIONARY/OPENAPI) --------------

def test_scanner_contract_consistency():
    """Canonical Scanner vocabulary must agree across the ratified
    contracts and the backend constants (partial status, required
    device_id, recommendation field name)."""
    from pathlib import Path

    import yaml

    from app.db.models.scanner import (
        FINDING_SEVERITIES,
        REPORT_STATUSES,
        REPORT_TYPES,
    )

    root = Path(__file__).resolve().parents[3]
    spec = yaml.safe_load(
        (root / "docs/architecture/contracts/OPENAPI.yaml").read_text(encoding="utf-8"))
    schemas = spec["components"]["schemas"]
    for schema_name in ("ScannerSessionCreate", "ScannerSession"):
        enum = schemas[schema_name]["properties"]["status"]["enum"]
        assert enum == list(REPORT_STATUSES), schema_name
    assert schemas["ScannerSessionCreate"]["required"] == ["device_id", "report_type"]
    finding_props = schemas["ScannerFinding"]["properties"]
    assert "recommendation" in finding_props
    assert "remediation" not in finding_props
    assert finding_props["severity"]["enum"] == list(FINDING_SEVERITIES)

    dictionary = (root / "docs/architecture/contracts/DATA_DICTIONARY.md").read_text(encoding="utf-8")
    reports_section = dictionary.split("### scanner_reports")[1].split("###")[0]
    findings_section = dictionary.split("### scanner_findings")[1].split("###")[0]
    for status in REPORT_STATUSES:
        assert status in reports_section
    for report_type in REPORT_TYPES:
        assert report_type in reports_section
    assert "device_id UUID NN" in reports_section
    assert "recommendation JSONB" in findings_section
    assert "remediation" not in findings_section
