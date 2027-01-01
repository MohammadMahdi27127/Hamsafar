"""Real PostgreSQL 18 Memory integration tests (Phase 4 recovery).

Coverage:
- migration 0007 backfill of memory_profiles for pre-existing users
- idempotent profile provisioning/reactivation/defaults
- atomic identity provisioning with memory profile + elastic storage quota
- explicit and inferred memory provenance/confidence/confirmation
- correction, reject, supersede, and logical delete lifecycle
- lifecycle-aware bounded retrieval and tenant isolation
- Memory API correct/reject/supersede routes and ownership checks

Requires HAMSAFAR_TEST_POSTGRES_URL pointing at a throwaway PostgreSQL 18
server. Set HAMSAFAR_REQUIRE_POSTGRES=1 in CI so missing configuration fails
instead of skipping.
"""
from __future__ import annotations

import asyncio
import base64
import os
import uuid
from datetime import datetime, timedelta, timezone

import httpx
import pytest
from alembic import command
from alembic.config import Config
from alembic.script import ScriptDirectory
from fastapi import FastAPI
from sqlalchemy import create_engine, func, select, text
from sqlalchemy.engine import make_url
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

from app.api.v1.endpoints.memory import router as memory_router
from app.core.config import Settings
from app.core.errors import NotFoundAppError, ValidationAppError, register_error_handlers
from app.core.security import require_authenticated_identity
from app.db.models.agent import User
from app.db.models.agent_memory_items import AgentMemoryItem
from app.db.models.memory_profile import MemoryProfile
from app.db.models.storage import StorageQuota
from app.domains.identity.service import IdentityService
from app.domains.memory.service import MemoryService
from app.domains.storage.repository import StorageRepository

SIGNING_KEY = base64.b64encode(b"m" * 32).decode("ascii")


def _postgres_url() -> str:
    raw = os.environ.get("HAMSAFAR_TEST_POSTGRES_URL")
    if not raw:
        if os.environ.get("HAMSAFAR_REQUIRE_POSTGRES"):
            pytest.fail("HAMSAFAR_TEST_POSTGRES_URL is required in this CI job")
        pytest.skip("set HAMSAFAR_TEST_POSTGRES_URL to a throwaway PostgreSQL 18 server")
    return raw


@pytest.fixture(scope="module")
def pg_urls():
    raw = _postgres_url()
    base = make_url(raw)
    sync_base = base.set(drivername="postgresql+psycopg2")
    db_name = "hamsafar_memory_" + os.urandom(5).hex()
    admin = create_engine(sync_base, isolation_level="AUTOCOMMIT")
    with admin.connect() as conn:
        conn.execute(text(f'CREATE DATABASE "{db_name}"'))
        version = conn.execute(text("SHOW server_version")).scalar_one()
    assert str(version).split(".")[0] == "18", version
    sync_url = sync_base.set(database=db_name)
    async_url = sync_base.set(drivername="postgresql+asyncpg", database=db_name)
    previous_alembic_url = os.environ.get("ALEMBIC_DATABASE_URL")
    os.environ["ALEMBIC_DATABASE_URL"] = async_url.render_as_string(hide_password=False)
    cfg = Config("alembic.ini")
    cfg.set_main_option("script_location", "migrations")
    try:
        command.upgrade(cfg, "head")
        yield sync_url, async_url
    finally:
        if previous_alembic_url is None:
            os.environ.pop("ALEMBIC_DATABASE_URL", None)
        else:
            os.environ["ALEMBIC_DATABASE_URL"] = previous_alembic_url
        with admin.connect() as conn:
            conn.execute(text(f'DROP DATABASE IF EXISTS "{db_name}" WITH (FORCE)'))
        admin.dispose()


def _engine(async_url: str):
    engine = create_async_engine(async_url, pool_size=5, max_overflow=5)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    return engine, factory


def _settings() -> Settings:
    return Settings(
        environment="test",
        database_url=None,
        auth_signing_key=SIGNING_KEY,
        dev_auth_enabled=True,
    )


async def _new_user(factory) -> uuid.UUID:
    user_id = uuid.uuid4()
    async with factory() as session:
        session.add(User(id=user_id, timezone="UTC", status="active"))
        await session.commit()
    return user_id


async def _count(factory, model) -> int:
    async with factory() as session:
        return int((await session.execute(
            select(func.count()).select_from(model)
        )).scalar_one())


async def _raw_items(factory, user_id: uuid.UUID) -> list[AgentMemoryItem]:
    async with factory() as session:
        result = await session.execute(
            select(AgentMemoryItem)
            .where(AgentMemoryItem.user_id == user_id)
            .order_by(AgentMemoryItem.created_at, AgentMemoryItem.id)
        )
        return list(result.scalars().all())


def _create(service: MemoryService, user_id: uuid.UUID, **overrides):
    values = dict(
        memory_type="fact",
        content="default memory",
        source_type="explicit_user",
        activation_mode="explicit",
        confirmation_status="confirmed",
        sensitivity_level="normal",
    )
    values.update(overrides)
    return service.create_item(user_id, **values)


def test_profile_provisioning_idempotent_defaults_reactivate(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = _engine(async_url)
        try:
            service = MemoryService(factory)
            user_id = await _new_user(factory)
            assert await service.get_profile(user_id) is None

            first = await service.provision_on_user_creation(user_id)
            second = await service.provision_on_user_creation(user_id)
            assert first["user_id"] == str(user_id)
            assert first["active"] is True
            assert first["created_at"]
            assert first["updated_at"]
            assert second["created_at"] == first["created_at"]
            assert await _count(factory, MemoryProfile) == 1

            async with factory() as session:
                profile = (await session.execute(
                    select(MemoryProfile).where(MemoryProfile.user_id == user_id)
                )).scalar_one()
            assert profile.active is True

            deactivated = await service.deactivate_profile(user_id)
            assert deactivated is not None and deactivated["active"] is False
            assert (await service.get_profile(user_id))["active"] is False

            revived = await service.provision_on_user_creation(user_id)
            assert revived["active"] is True
            assert await _count(factory, MemoryProfile) == 1
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_identity_provisioning_atomic_profile_quota_and_rollback(
    pg_urls, monkeypatch
):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = _engine(async_url)
        try:
            identity = IdentityService(factory, _settings())
            phone = "+98912" + f"{uuid.uuid4().int % 10**7:07d}"
            result = await identity.create_dev_session(
                installation_id=uuid.uuid4(), phone_e164=phone,
                display_name="Memory Provisioning",
            )
            user_id = uuid.UUID(result["user_id"])
            profile = await MemoryService(factory).get_profile(user_id)
            assert profile is not None and profile["active"] is True
            async with factory() as session:
                quota = (await session.execute(
                    select(StorageQuota).where(StorageQuota.user_id == user_id)
                )).scalar_one()
            assert quota.quota_bytes is None
            assert int(quota.used_bytes) == 0
            assert int(quota.reserved_bytes) == 0

            users_before = await _count(factory, User)
            profiles_before = await _count(factory, MemoryProfile)
            quotas_before = await _count(factory, StorageQuota)

            async def _boom(self, target_user_id):
                raise RuntimeError("quota provisioning failure")

            monkeypatch.setattr(StorageRepository, "ensure_quota", _boom)
            failed_phone = "+98913" + f"{uuid.uuid4().int % 10**7:07d}"
            with pytest.raises(RuntimeError, match="quota provisioning failure"):
                await identity.create_dev_session(
                    installation_id=uuid.uuid4(), phone_e164=failed_phone,
                )

            assert await _count(factory, User) == users_before
            assert await _count(factory, MemoryProfile) == profiles_before
            assert await _count(factory, StorageQuota) == quotas_before
            async with factory() as session:
                rolled_back = (await session.execute(
                    select(User).where(User.phone_e164 == failed_phone)
                )).scalar_one_or_none()
            assert rolled_back is None
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_migration_0007_backfills_existing_users():
    raw = _postgres_url()
    base = make_url(raw)
    sync_base = base.set(drivername="postgresql+psycopg2")
    db_name = "hamsafar_mem_mig_" + os.urandom(5).hex()
    admin = create_engine(sync_base, isolation_level="AUTOCOMMIT")
    with admin.connect() as conn:
        conn.execute(text(f'CREATE DATABASE "{db_name}"'))
        version = conn.execute(text("SHOW server_version")).scalar_one()
    assert str(version).split(".")[0] == "18", version
    sync_url = sync_base.set(database=db_name)
    async_url = sync_base.set(drivername="postgresql+asyncpg", database=db_name)
    previous_alembic_url = os.environ.get("ALEMBIC_DATABASE_URL")
    os.environ["ALEMBIC_DATABASE_URL"] = async_url.render_as_string(hide_password=False)
    cfg = Config("alembic.ini")
    cfg.set_main_option("script_location", "migrations")
    engine = create_engine(sync_url)
    try:
        command.upgrade(cfg, "0006_recurrence_version")
        user_ids = [uuid.uuid4(), uuid.uuid4()]
        now = datetime.now(timezone.utc)
        with engine.begin() as conn:
            for user_id in user_ids:
                conn.execute(text(
                    "INSERT INTO users (id, phone_e164, email, display_name, "
                    "timezone, locale, status, created_at, updated_at, deleted_at) "
                    "VALUES (:id, NULL, NULL, NULL, 'UTC', NULL, 'active', "
                    ":now, :now, NULL)"
                ), {"id": user_id, "now": now})

        command.upgrade(cfg, "0007_memory_profile")
        command.upgrade(cfg, "0007_memory_profile")
        with engine.connect() as conn:
            rows = conn.execute(text(
                "SELECT user_id, active FROM memory_profiles "
                "ORDER BY created_at, user_id"
            )).all()
            heads = conn.execute(text(
                "SELECT version_num FROM alembic_version"
            )).scalars().all()
        assert heads == ["0007_memory_profile"]
        assert len(rows) == 2
        assert {r.user_id for r in rows} == set(user_ids)
        assert all(r.active is True for r in rows)

        command.upgrade(cfg, "head")
        with engine.connect() as conn:
            head = conn.execute(text(
                "SELECT version_num FROM alembic_version"
            )).scalar_one()
            count = conn.execute(text(
                "SELECT count(*) FROM memory_profiles"
            )).scalar_one()
        expected_head = ScriptDirectory.from_config(cfg).get_current_head()
        assert expected_head is not None
        assert head == expected_head
        assert count == 2
    finally:
        engine.dispose()
        if previous_alembic_url is None:
            os.environ.pop("ALEMBIC_DATABASE_URL", None)
        else:
            os.environ["ALEMBIC_DATABASE_URL"] = previous_alembic_url
        with admin.connect() as conn:
            conn.execute(text(f'DROP DATABASE IF EXISTS "{db_name}" WITH (FORCE)'))
        admin.dispose()


def test_explicit_inferred_provenance_confidence_and_confirmation(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = _engine(async_url)
        try:
            service = MemoryService(factory)
            user_id = await _new_user(factory)
            await service.provision_on_user_creation(user_id)

            explicit = await _create(
                service, user_id,
                memory_type="fact",
                content="My passport expires in 2030",
                source_type="explicit_user",
                activation_mode="explicit",
                confirmation_status="confirmed",
                sensitivity_level="sensitive",
                structured_value={"document": "passport", "year": 2030},
                confidence=0.92,
            )
            assert explicit["source_type"] == "explicit_user"
            assert explicit["activation_mode"] == "explicit"
            assert explicit["confirmation_status"] == "confirmed"
            assert explicit["sensitivity_level"] == "sensitive"
            assert explicit["structured_value"] == {"document": "passport", "year": 2030}
            assert explicit["confidence"] == pytest.approx(0.92)
            assert explicit["status"] == "active"

            inferred = await _create(
                service, user_id,
                memory_type="preference",
                content="Prefers morning meetings",
                source_type="conversation_inference",
                activation_mode="inferred_low_risk",
                confirmation_status="inferred",
                sensitivity_level="normal",
                confidence=0.55,
            )
            assert inferred["activation_mode"] == "inferred_low_risk"
            assert inferred["confirmation_status"] == "inferred"
            assert inferred["confidence"] == pytest.approx(0.55)

            with pytest.raises(ValidationAppError, match="Inferred activation is forbidden"):
                await _create(
                    service, user_id,
                    source_type="conversation_inference",
                    activation_mode="inferred_low_risk",
                    confirmation_status="inferred",
                    sensitivity_level="sensitive",
                )
            with pytest.raises(ValidationAppError, match="confidence"):
                await _create(service, user_id, confidence=1.2)
            with pytest.raises(ValidationAppError, match="unsupported|Unsupported"):
                await _create(service, user_id, source_type="made_up")
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_correction_reject_supersede_delete_lifecycle_and_history(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = _engine(async_url)
        try:
            service = MemoryService(factory)
            user_id = await _new_user(factory)
            other_id = await _new_user(factory)
            await service.provision_on_user_creation(user_id)
            await service.provision_on_user_creation(other_id)

            inferred = await _create(
                service, user_id,
                memory_type="preference",
                content="I like tea",
                source_type="conversation_inference",
                activation_mode="inferred_low_risk",
                confirmation_status="inferred",
                confidence=0.61,
                structured_value={"beverage": "tea"},
            )
            corrected = await service.correct_item(
                user_id, uuid.UUID(inferred["id"]), "I like coffee",
            )
            assert corrected["content"] == "I like coffee"
            assert corrected["source_type"] == "user_correction"
            assert corrected["confirmation_status"] == "corrected"
            assert corrected["activation_mode"] == "explicit"
            assert corrected["supersedes_memory_id"] == inferred["id"]
            assert corrected["structured_value"] == {"beverage": "tea"}
            assert corrected["confidence"] == pytest.approx(0.61)

            historical = await service.get_item(user_id, uuid.UUID(inferred["id"]))
            assert historical is not None
            assert historical["status"] == "superseded"
            assert historical["content"] == "I like tea"
            active = await service.list_items(user_id)
            assert [i["id"] for i in active["items"]] == [corrected["id"]]

            rejected = await service.reject_item(user_id, uuid.UUID(corrected["id"]))
            assert rejected["confirmation_status"] == "rejected"

            first_plan = await _create(
                service, user_id,
                memory_type="goal",
                content="Run three times a week",
            )
            superseded = await service.supersede_item(
                user_id, uuid.UUID(first_plan["id"]), "Run five times a week",
            )
            assert superseded["content"] == "Run five times a week"
            assert superseded["source_type"] == "user_correction"
            assert superseded["confirmation_status"] == "confirmed"
            assert superseded["supersedes_memory_id"] == first_plan["id"]
            old_plan = await service.get_item(user_id, uuid.UUID(first_plan["id"]))
            assert old_plan is not None and old_plan["status"] == "superseded"

            deleted = await service.delete_item(user_id, uuid.UUID(superseded["id"]))
            assert deleted["status"] == "deleted"
            assert await service.get_item(user_id, uuid.UUID(superseded["id"])) is None
            listed = await service.list_items(user_id)
            assert superseded["id"] not in {i["id"] for i in listed["items"]}

            for operation in (
                lambda: service.correct_item(other_id, uuid.UUID(inferred["id"]), "x"),
                lambda: service.reject_item(other_id, uuid.UUID(inferred["id"])),
                lambda: service.supersede_item(
                    other_id, uuid.UUID(inferred["id"]), "x"
                ),
                lambda: service.delete_item(other_id, uuid.UUID(inferred["id"])),
            ):
                with pytest.raises(NotFoundAppError):
                    await operation()
            assert await service.get_item(other_id, uuid.UUID(inferred["id"])) is None
            raw = await _raw_items(factory, user_id)
            assert any(
                i.id == uuid.UUID(inferred["id"])
                and i.status == "superseded"
                and i.content == "I like tea"
                for i in raw
            )
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_lifecycle_aware_retrieval_and_tenant_isolation(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = _engine(async_url)
        try:
            service = MemoryService(factory)
            user_a = await _new_user(factory)
            user_b = await _new_user(factory)
            await service.provision_on_user_creation(user_a)
            await service.provision_on_user_creation(user_b)
            now = datetime.now(timezone.utc)

            explicit = await _create(
                service, user_a,
                memory_type="fact", content="zorblax appointment tomorrow",
                confidence=0.95,
            )
            inferred = await _create(
                service, user_a,
                memory_type="preference", content="zorblax note",
                source_type="conversation_inference",
                activation_mode="inferred_low_risk",
                confirmation_status="inferred",
                confidence=0.5,
            )
            await _create(
                service, user_a, content="zorblax expired",
                expires_at=now - timedelta(days=1),
            )
            await _create(
                service, user_a, content="zorblax future",
                valid_from=now + timedelta(days=1),
            )
            await _create(
                service, user_a, content="zorblax secret",
                sensitivity_level="restricted",
            )
            rejected = await _create(
                service, user_a, content="zorblax rejected",
                source_type="conversation_inference",
                activation_mode="inferred_low_risk",
                confirmation_status="inferred",
            )
            await service.reject_item(user_a, uuid.UUID(rejected["id"]))
            await _create(
                service, user_a, memory_type="learning",
                content="zorblax learning",
            )
            deleted = await _create(service, user_a, content="zorblax deleted")
            await service.delete_item(user_a, uuid.UUID(deleted["id"]))
            await _create(
                service, user_a, content="zorblax candidate", status="candidate",
            )
            await _create(
                service, user_a, content="banana unrelated",
            )
            await _create(service, user_b, content="zorblax other tenant")

            results = await service.retrieve_relevant_items(user_a, query="zorblax")
            assert [r["id"] for r in results] == [explicit["id"], inferred["id"]]
            assert results[0]["provenance"] == "explicit"
            assert results[0]["confidence"] == pytest.approx(0.95)
            assert results[1]["provenance"] == "inferred_unconfirmed"
            assert results[1]["source_type"] == "conversation_inference"
            assert await service.retrieve_relevant_items(
                user_a, query="nomatchtoken"
            ) == []
            assert await service.retrieve_relevant_items(user_a, query="") == []
            other_results = await service.retrieve_relevant_items(
                user_b, query="zorblax"
            )
            assert len(other_results) == 1
            assert other_results[0]["content"] == "zorblax other tenant"

            learning = await service.list_learning_records(user_a)
            assert any(i["content"] == "zorblax learning" for i in learning["items"])
            assert all(r["id"] != explicit["id"] for r in learning["items"])

            await service.deactivate_profile(user_a)
            assert await service.retrieve_relevant_items(user_a, query="zorblax") == []
            await service.provision_on_user_creation(user_a)
            assert [r["id"] for r in await service.retrieve_relevant_items(
                user_a, query="zorblax"
            )] == [explicit["id"], inferred["id"]]
        finally:
            await engine.dispose()

    asyncio.run(scenario())


def test_memory_api_correct_reject_supersede_routes_and_ownership(pg_urls):
    _, async_url = pg_urls

    async def scenario():
        engine, factory = _engine(async_url)
        try:
            service = MemoryService(factory)
            user_id = await _new_user(factory)
            other_id = await _new_user(factory)
            await service.provision_on_user_creation(user_id)
            await service.provision_on_user_creation(other_id)

            app = FastAPI()
            register_error_handlers(app)
            app.include_router(memory_router, prefix="/api/v1")
            app.dependency_overrides[require_authenticated_identity] = (
                lambda: {"user_id": str(user_id)}
            )
            app.state.memory_service = service

            item = await _create(
                service, user_id, content="original API memory",
                source_type="conversation_inference",
                activation_mode="inferred_low_risk",
                confirmation_status="inferred",
            )
            transport = httpx.ASGITransport(app=app)
            async with httpx.AsyncClient(
                transport=transport, base_url="http://testserver"
            ) as client:
                corrected = await client.put(
                    f"/api/v1/memory/{user_id}/items/{item['id']}/correct",
                    json={"new_content": "corrected API memory"},
                )
                assert corrected.status_code == 200, corrected.text
                corrected_body = corrected.json()
                assert corrected_body["source_type"] == "user_correction"
                assert corrected_body["confirmation_status"] == "corrected"
                assert corrected_body["supersedes_memory_id"] == item["id"]

                rejected = await client.put(
                    f"/api/v1/memory/{user_id}/items/{corrected_body['id']}/reject",
                )
                assert rejected.status_code == 200, rejected.text
                assert rejected.json()["confirmation_status"] == "rejected"

                superseded = await client.put(
                    f"/api/v1/memory/{user_id}/items/{item['id']}/supersede",
                    json={"new_content": "superseding API memory"},
                )
                assert superseded.status_code == 200, superseded.text
                assert superseded.json()["content"] == "superseding API memory"
                assert superseded.json()["supersedes_memory_id"] == item["id"]

                for method, path, body in (
                    ("PUT", f"/api/v1/memory/{other_id}/items/{item['id']}/correct",
                     {"new_content": "cross tenant"}),
                    ("PUT", f"/api/v1/memory/{other_id}/items/{item['id']}/reject",
                     None),
                    ("PUT", f"/api/v1/memory/{other_id}/items/{item['id']}/supersede",
                     {"new_content": "cross tenant"}),
                ):
                    response = await client.request(method, path, json=body)
                    assert response.status_code == 404
            assert await service.get_item(other_id, uuid.UUID(item["id"])) is None
        finally:
            await engine.dispose()

    asyncio.run(scenario())
