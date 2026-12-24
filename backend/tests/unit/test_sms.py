"""SMS Intelligence backend unit tests (Phase 7).

Covers the codec round-trip/enum handling, deterministic instruction parsing,
rule create/update/lifecycle (including device-ack-gated activation),
versioned sync-change command delivery, feedback->Memory lifecycle signals,
and Planner proposal integration. SQLite in-memory only; no network.
"""
from __future__ import annotations

import asyncio
import json
import uuid

import pytest
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from app.core.errors import (
    ConflictAppError,
    NotFoundAppError,
    ValidationAppError,
)
from app.db.base import Base
import app.db.models  # noqa: F401  (register all tables incl. sms)
from app.db.models.agent import Device, User
from app.db.models.planner import SyncChange
from app.db.models.sms import SmsMonitoringHistory, SmsMonitoringRule
from app.domains.planner.service import PlannerService
from app.feature.sms.sms_instruction import parse_rule_instruction
from app.feature.sms.sms_models import (
    SmsAction,
    SmsContentCondition,
    SmsRuleSpec,
    SmsRuleStatus,
    SmsSenderCondition,
    SmsSpecError,
)
from app.feature.sms.sms_rule_codec import SmsRuleCodec
from app.feature.sms.sms_service import SmsService


def _make_spec(**overrides) -> SmsRuleSpec:
    base = dict(
        rule_id=str(uuid.uuid4()),
        name="Snap discount alerts",
        status=SmsRuleStatus.proposed,
        sender_condition=SmsSenderCondition(value="snap"),
        content_conditions=[
            SmsContentCondition(type="keyword", value="تخفیف", is_normalized=False),
            SmsContentCondition(type="semantic_intent", intent_type="discount", confidence_threshold=0.7),
            SmsContentCondition(type="minimum_discount", percent=20),
            SmsContentCondition(type="expiration_window", days=3, from_receipt=True),
            SmsContentCondition(type="currency_threshold", amount=100000, comparator="greater"),
            SmsContentCondition(type="contains_url", expected=True),
            SmsContentCondition(type="contains_promo_code", expected=True),
        ],
        actions=[
            SmsAction(type="notify_user", channel_id="sms_monitoring_default", importance="default"),
            SmsAction(type="create_planner_proposal", proposal_summary="Review discount SMS"),
        ],
        version=1,
    )
    base.update(overrides)
    return SmsRuleSpec(**base)


# ---------------------------------------------------------------------------
# Codec + models
# ---------------------------------------------------------------------------

def test_codec_round_trip_and_wire_shape():
    spec = _make_spec()
    encoded = SmsRuleCodec.encode(spec)
    wire = json.loads(encoded)
    assert wire["ruleId"] == spec.rule_id
    assert wire["status"] == "proposed"
    assert wire["senderCondition"] == {"value": "snap", "alias": None}
    assert wire["contentConditions"][0] == {
        "type": "keyword", "value": "تخفیف", "isNormalized": False,
    }
    assert wire["contentConditions"][1]["intentType"] == "discount"
    assert wire["actions"][0]["type"] == "notify_user"

    decoded = SmsRuleCodec.decode(encoded)
    assert decoded == spec
    assert isinstance(decoded.status, SmsRuleStatus)
    assert SmsRuleCodec.decode(SmsRuleCodec.encode(decoded)) == decoded


def test_codec_rejects_invalid_specs_and_raw_body_fields():
    spec = _make_spec(status="proposed")
    with pytest.raises(SmsSpecError):
        SmsRuleCodec.encode(spec)

    with pytest.raises(SmsSpecError):
        SmsRuleCodec.encode(_make_spec(sender_condition=SmsSenderCondition(value="")))

    with pytest.raises(SmsSpecError):
        SmsRuleCodec.encode(_make_spec(content_conditions=[]))

    bad_json = json.dumps({
        "ruleId": str(uuid.uuid4()), "name": "x", "status": "bogus",
        "senderCondition": {"value": "snap"},
        "contentConditions": [{"type": "keyword", "value": "x"}],
        "actions": [{"type": "notify_user"}],
    })
    with pytest.raises(SmsSpecError):
        SmsRuleCodec.decode(bad_json)

    body_json = json.dumps({
        "ruleId": str(uuid.uuid4()), "name": "x", "status": "proposed",
        "senderCondition": {"value": "snap"},
        "contentConditions": [{"type": "keyword", "value": "x", "body": "raw sms"}],
        "actions": [{"type": "notify_user"}],
    })
    with pytest.raises(SmsSpecError):
        SmsRuleCodec.decode(body_json)

    with pytest.raises(SmsSpecError):
        SmsRuleCodec.decode("not-json")


def test_status_transition_table():
    from app.feature.sms.sms_models import can_transition_rule_status

    assert can_transition_rule_status(SmsRuleStatus.proposed, SmsRuleStatus.approved)
    assert not can_transition_rule_status(SmsRuleStatus.proposed, SmsRuleStatus.active)
    assert not can_transition_rule_status(SmsRuleStatus.proposed, SmsRuleStatus.paused)
    assert can_transition_rule_status(SmsRuleStatus.approved, SmsRuleStatus.active)
    assert can_transition_rule_status(SmsRuleStatus.active, SmsRuleStatus.paused)
    assert can_transition_rule_status(SmsRuleStatus.paused, SmsRuleStatus.approved)
    assert not can_transition_rule_status(SmsRuleStatus.paused, SmsRuleStatus.active)
    assert not can_transition_rule_status(SmsRuleStatus.deleted, SmsRuleStatus.active)


# ---------------------------------------------------------------------------
# Instruction parsing
# ---------------------------------------------------------------------------

def test_instruction_parser_extracts_real_sender_and_conditions():
    parsed = parse_rule_instruction(
        "Notify me about Snap discount SMS with at least 20% off within 3 days",
        rule_id=str(uuid.uuid4()),
    )
    spec = parsed.spec
    assert spec.status == SmsRuleStatus.proposed
    assert spec.sender_condition.value == "snap"
    types = [c.type for c in spec.content_conditions]
    assert "minimum_discount" in types
    discount = next(c for c in spec.content_conditions if c.type == "minimum_discount")
    assert discount.percent == 20
    assert "semantic_intent" in types
    expiry = next(c for c in spec.content_conditions if c.type == "expiration_window")
    assert expiry.days == 3
    assert spec.actions[0].type == "notify_user"
    assert spec.execution_location == "device"
    assert "Should I create this monitoring rule" in parsed.confirmation_question
    # No raw body or match-all conditions
    assert all(c.type != "keyword" or c.value.strip() for c in spec.content_conditions)


def test_instruction_parser_persian_digits_and_banks():
    parsed = parse_rule_instruction(
        "پیامک‌های بانک ملت را برای پرداخت بیشتر از ۵۰۰۰۰۰ تومان بررسی کن",
        rule_id=str(uuid.uuid4()),
    )
    assert parsed.spec.sender_condition.value == "bank_mellat"
    types = [c.type for c in parsed.spec.content_conditions]
    assert "payment" in [c.intent_type for c in parsed.spec.content_conditions if c.type == "semantic_intent"]
    assert "currency_threshold" in types
    amount = next(c for c in parsed.spec.content_conditions if c.type == "currency_threshold")
    assert amount.amount == 500000
    assert amount.comparator == "greater"


def test_instruction_parser_rejects_ambiguous_and_otp():
    with pytest.raises(ValidationAppError):
        parse_rule_instruction("monitor my messages", rule_id=str(uuid.uuid4()))
    with pytest.raises(ValidationAppError):
        parse_rule_instruction("Notify me about OTP codes from bank", rule_id=str(uuid.uuid4()))
    with pytest.raises(ValidationAppError):
        parse_rule_instruction("notify Snap messages", rule_id=str(uuid.uuid4()))


def test_structured_central_agent_proposal_is_validated():
    from app.feature.sms.sms_instruction import parse_structured_rule_proposal

    rid = str(uuid.uuid4())
    parsed = parse_structured_rule_proposal({
        "name": "هشدار تخفیف اسنپ",
        "senderCondition": {"value": "snap", "alias": "اسنپ"},
        "contentConditions": [
            {"type": "keyword", "value": "تخفیف"},
            {"type": "minimum_discount", "percent": 20},
            {"type": "expiration_window", "days": 3},
        ],
        "actions": [
            {"type": "notify_user", "importance": "high"},
            {"type": "create_planner_proposal", "proposalSummary": "بررسی کد تخفیف"},
        ],
        "schedule": {
            "activeWindows": [{"dayOfWeek": 6, "startMinutesOfDay": 480, "endMinutesOfDay": 1320}],
            "quietHours": {"startMinutesOfDay": 1380, "endMinutesOfDay": 420},
        },
    }, rule_id=rid)
    assert parsed.spec.rule_id == rid
    assert parsed.spec.status == SmsRuleStatus.proposed
    assert parsed.spec.version == 1
    assert parsed.spec.sender_condition.value == "snap"
    assert [c.type for c in parsed.spec.content_conditions] == [
        "keyword", "minimum_discount", "expiration_window",
    ]
    assert parsed.spec.schedule["quietHours"]["endMinutesOfDay"] == 420
    assert parsed.spec.actions[0].importance == "high"
    SmsRuleCodec.decode(SmsRuleCodec.encode(parsed.spec))

    invalid_proposals = [
        {"status": "active", "senderCondition": {"value": "snap"},
         "contentConditions": [{"type": "keyword", "value": "x"}]},
        {"senderCondition": {"value": "snap"}, "contentConditions": []},
        {"senderCondition": {"value": "snap"},
         "contentConditions": [{"type": "keyword", "value": "x", "body": "raw sms"}]},
        {"senderCondition": {"value": "snap"},
         "contentConditions": [{"type": "keyword", "value": "x"}],
         "actions": [{"type": "create_planner_proposal", "proposalSummary": "x"}]},
        {"senderCondition": {"value": "snap"},
         "contentConditions": [{"type": "semantic_intent", "intentType": "otp"}]},
        {"senderCondition": {"value": "snap"},
         "contentConditions": [{"type": "keyword", "value": "x"}],
         "schedule": {"quietHours": {"startMinutesOfDay": 2000, "endMinutesOfDay": 0}}},
    ]
    for proposal in invalid_proposals:
        with pytest.raises(ValidationAppError):
            parse_structured_rule_proposal(proposal, rule_id=str(uuid.uuid4()))


# ---------------------------------------------------------------------------
# Persistence + lifecycle + sync command stream
# ---------------------------------------------------------------------------

USER = uuid.uuid4()
OTHER = uuid.uuid4()
DEVICE = uuid.uuid4()
OTHER_DEVICE = uuid.uuid4()


async def _setup(tmp_path):
    url = f"sqlite+aiosqlite:///{tmp_path}/sms.db"
    engine = create_async_engine(url, poolclass=NullPool, connect_args={"timeout": 30})
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    factory = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    async with factory() as session:
        session.add(User(id=USER, timezone="UTC", status="active"))
        session.add(User(id=OTHER, timezone="UTC", status="active"))
        session.add(Device(id=DEVICE, user_id=USER, installation_id=uuid.uuid4(),
                           platform="android", status="active"))
        session.add(Device(id=OTHER_DEVICE, user_id=OTHER, installation_id=uuid.uuid4(),
                           platform="android", status="active"))
        await session.commit()
    return engine, factory


async def _ack(service, factory, user, rule_id, *, device_id, success):
    async with factory() as session:
        change = (await session.execute(
            select(SyncChange)
            .where(SyncChange.entity_type == "sms_rule",
                   SyncChange.entity_id == uuid.UUID(rule_id))
            .order_by(SyncChange.change_seq.desc())
            .limit(1)
        )).scalar_one()
    command = change.payload["command"]
    return await service.acknowledge_rule_installation(
        user, rule_id,
        device_id=str(device_id),
        command_id=command["command_id"],
        rule_version=command["rule_version"],
        success=success,
    )


def _run(coro_fn, tmp_path):
    async def scenario():
        engine, factory = await _setup(tmp_path)
        try:
            await coro_fn(factory)
        finally:
            await engine.dispose()
    asyncio.run(scenario())


def test_create_rule_persists_real_uuid_and_conditions(tmp_path):
    async def scenario(factory):
        service = SmsService(factory)
        created = await service.create_monitoring_rule(
            USER, "Notify me about Snap discount 20% off", suggested_name="Snap deals",
        )
        parsed_id = uuid.UUID(created["rule_id"])
        assert created["status"] == "proposed"
        assert created["name"] == "Snap deals"
        spec = SmsRuleCodec.decode(created["rule_spec"])
        assert spec.rule_id == str(parsed_id)
        assert spec.sender_condition.value == "snap"
        assert spec.content_conditions

        async with factory() as session:
            row = await session.get(SmsMonitoringRule, parsed_id)
            assert row is not None
            assert row.user_id == USER
            assert row.status == SmsRuleStatus.proposed
            changes = (await session.execute(
                select(SyncChange).where(SyncChange.user_id == USER)
            )).scalars().all()
        assert len(changes) == 1
        assert changes[0].entity_type == "sms_rule"
        assert changes[0].entity_version == 1
        command = changes[0].payload["command"]
        assert command["rule_id"] == str(parsed_id)
        assert command["operation"] == "upsert"
        assert command["status"] == "proposed"
        assert command["idempotency_key"] == f"sms:{parsed_id}:v1:upsert"
        assert command["expires_at"]
        assert command["command_id"]

        # Suggested name is never used as the rule id.
        assert created["rule_id"] != "Snap deals"
        # Other users cannot read the rule.
        with pytest.raises(NotFoundAppError):
            await service.get_rule(OTHER, created["rule_id"])
    _run(scenario, tmp_path)


def test_rule_update_bumps_version_and_requires_reack(tmp_path):
    async def scenario(factory):
        service = SmsService(factory)
        created = await service.create_monitoring_rule(USER, "Snap discount alerts")
        rid = created["rule_id"]

        updated = await service.update_rule(
            USER, rid,
            new_conditions={
                "senderCondition": {"value": "snap", "alias": "اسنپ"},
                "contentConditions": [{"type": "keyword", "value": "کد تخفیف"}],
            },
        )
        assert updated["version"] == 2
        assert updated["status"] == "proposed"
        spec = SmsRuleCodec.decode(updated["rule_spec"])
        assert spec.version == 2
        assert spec.sender_condition.alias == "اسنپ"
        assert [c.type for c in spec.content_conditions] == ["keyword"]

        with pytest.raises(ValidationAppError):
            await service.update_rule(USER, rid, new_conditions={"contentConditions": [
                {"type": "keyword", "value": "x", "body": "raw sms"},
            ]})

        # Approve -> approved (pending device install), then device ack -> active.
        approved = await service.approve_monitoring_rule(USER, rid)
        assert approved["status"] == "approved"
        with pytest.raises(ConflictAppError) as exc:
            await service.update_rule_status(USER, rid, SmsRuleStatus.active)
        assert exc.value.code == "DEVICE_ACK_REQUIRED"

        # Updating an active rule requires re-acknowledgement.
        active = await _ack(service, factory, USER, rid, device_id=DEVICE, success=True)
        assert active["status"] == "active"
        # Idempotent replay of the ack.
        active_again = await _ack(service, factory, USER, rid, device_id=DEVICE, success=True)
        assert active_again["status"] == "active"

        updated_active = await service.update_rule(USER, rid, new_name="Snap deals v3")
        assert updated_active["status"] == "approved"
        assert updated_active["version"] == 3

        async with factory() as session:
            changes = (await session.execute(
                select(SyncChange).where(SyncChange.entity_id == uuid.UUID(rid))
                .order_by(SyncChange.change_seq)
            )).scalars().all()
        versions = [c.entity_version for c in changes]
        assert versions == [1, 2, 2, 2, 3]
        assert changes[-1].payload["command"]["idempotency_key"].endswith(":v3:upsert")
    _run(scenario, tmp_path)


def test_rule_lifecycle_pause_resume_delete_and_device_ownership(tmp_path):
    async def scenario(factory):
        service = SmsService(factory)
        created = await service.create_monitoring_rule(USER, "Snap discount alerts")
        rid = created["rule_id"]

        with pytest.raises(ConflictAppError):
            await service.pause_rule(USER, rid)
        with pytest.raises(ConflictAppError):
            await service.resume_rule(USER, rid)

        await service.approve_monitoring_rule(USER, rid)
        with pytest.raises(ConflictAppError):
            await service.pause_rule(USER, rid)  # not active yet

        # A foreign device cannot acknowledge the installation.
        from app.core.errors import ForbiddenError
        with pytest.raises(ForbiddenError):
            await _ack(service, factory, USER, rid, device_id=OTHER_DEVICE, success=True)
        await _ack(service, factory, USER, rid, device_id=DEVICE, success=True)
        paused = await service.pause_rule(USER, rid)
        assert paused["status"] == "paused"
        # Pause is idempotent.
        assert (await service.pause_rule(USER, rid))["status"] == "paused"

        resumed = await service.resume_rule(USER, rid)
        assert resumed["status"] == "approved"  # awaits device re-install ack
        with pytest.raises(ConflictAppError):
            await service.update_rule_status(USER, rid, SmsRuleStatus.active)

        # Failed installation moves approved -> failed; delete works from failed.
        failed = await _ack(service, factory, USER, rid, device_id=DEVICE, success=False)
        assert failed["status"] == "failed"
        deleted = await service.delete_rule(USER, rid)
        assert deleted["status"] == "deleted"
        assert (await service.delete_rule(USER, rid))["status"] == "deleted"
        with pytest.raises(ConflictAppError):
            await service.update_rule(USER, rid, new_name="no")

        # Cross-user mutation is rejected.
        with pytest.raises(NotFoundAppError):
            await service.delete_rule(OTHER, rid)
        with pytest.raises(ValidationAppError):
            await service.get_rule(USER, "not-a-uuid")
    _run(scenario, tmp_path)


def test_feedback_memory_lifecycle_and_statistics(tmp_path):
    async def scenario(factory):
        service = SmsService(factory)
        created = await service.create_monitoring_rule(USER, "Snap discount alerts")
        rid = uuid.UUID(created["rule_id"])
        match_id = uuid.uuid4()
        async with factory() as session:
            session.add(SmsMonitoringHistory(
                id=match_id, user_id=USER, rule_id=rid,
                message_fingerprint="abc123", outcome="matched",
                extraction_summary="discount 20%", notification_sent=True,
                proposal_created=False,
                received_at=__import__("datetime").datetime.now(__import__("datetime").timezone.utc),
                matched_at=__import__("datetime").datetime.now(__import__("datetime").timezone.utc),
            ))
            await session.commit()

        calls: list[dict] = []

        class FakeMemory:
            async def create_item(self, **kwargs):
                calls.append(kwargs)
                return {"id": str(uuid.uuid4())}

        memory = FakeMemory()
        # Correction: explicit, corrected, active, confidence < 1.0.
        res = await service.submit_feedback(
            USER, str(match_id), "wrong_classification",
            note="This is a payment offer, code 123456", memory_service=memory,
        )
        assert res["memory_item_id"]
        assert len(calls) == 1
        call = calls[0]
        assert call["source_type"] == "user_correction"
        assert call["activation_mode"] == "explicit"
        assert call["confirmation_status"] == "corrected"
        assert call["status"] == "active"
        assert call["confidence"] < 1.0
        assert "123456" not in call["content"]
        assert raw_check(call)  # no raw SMS/OTP left unredacted

        # Useful: candidate inferred signal, not confirmed.
        await service.submit_feedback(USER, str(match_id), "useful", memory_service=memory)
        useful = calls[1]
        assert useful["activation_mode"] == "inferred_low_risk"
        assert useful["confirmation_status"] == "inferred"
        assert useful["status"] == "candidate"
        assert useful["confidence"] <= 0.5

        # Not relevant: no Memory item.
        await service.submit_feedback(USER, str(match_id), "not_relevant", memory_service=memory)
        assert len(calls) == 2

        with pytest.raises(ValidationAppError):
            await service.submit_feedback(USER, str(match_id), "bogus")
        with pytest.raises(NotFoundAppError):
            await service.submit_feedback(USER, str(uuid.uuid4()), "useful")
        with pytest.raises(NotFoundAppError):
            await service.submit_feedback(OTHER, str(match_id), "useful")

        history = await service.get_history(USER, rule_id=str(rid))
        assert len(history) == 1 and history[0]["match_id"] == str(match_id)
        stats = await service.get_statistics(USER)
        assert stats["total_messages"] == 1
        assert stats["total_matches"] == 1
        assert stats["total_notifications"] == 1
        assert len(stats["per_rule"]) == 1
    _run(scenario, tmp_path)


def raw_check(call: dict) -> bool:
    text = json.dumps(call, default=str)
    return "123456" not in text


def test_planner_proposal_flow_idempotent_and_validated(tmp_path):
    async def scenario(factory):
        service = SmsService(factory)
        planner = PlannerService(factory)
        created = await service.create_monitoring_rule(USER, "Snap discount alerts")
        rid = uuid.UUID(created["rule_id"])
        match_id = uuid.uuid4()
        async with factory() as session:
            session.add(SmsMonitoringHistory(
                id=match_id, user_id=USER, rule_id=rid,
                message_fingerprint="fp2", outcome="matched",
                extraction_summary="deadline 2026-01-01", notification_sent=True,
                proposal_created=False,
                received_at=__import__("datetime").datetime.now(__import__("datetime").timezone.utc),
                matched_at=__import__("datetime").datetime.now(__import__("datetime").timezone.utc),
            ))
            await session.commit()

        items = [{
            "item_type": "task",
            "payload": {"title": "Use Snap discount", "timezone": "UTC",
                        "priority": 3, "all_day": True},
        }]
        first = await service.create_planner_proposal(
            USER, str(match_id), "Use discount before expiry", items, planner,
        )
        assert first["idempotent_replay"] is False
        assert first["status"] == "pending_approval"
        proposal_id = first["proposal_id"]

        proposal = await planner.get_proposal(USER, proposal_id)
        assert proposal["id"] == proposal_id
        assert proposal["status"] == "pending_approval"

        # Repeated tool call does not create a duplicate proposal.
        second = await service.create_planner_proposal(
            USER, str(match_id), "Use discount before expiry", items, planner,
        )
        assert second["idempotent_replay"] is True
        assert second["proposal_id"] == proposal_id
        proposals = await planner.list_proposals(USER)
        assert len(proposals["items" if "items" in proposals else "proposals"]) == 1

        with pytest.raises(ValidationAppError):
            await service.create_planner_proposal(
                USER, str(match_id), "x",
                [{"item_type": "task", "payload": {"title": "t", "body": "raw sms"}}],
                planner,
            )
        with pytest.raises(NotFoundAppError):
            await service.create_planner_proposal(
                OTHER, str(match_id), "x", items, planner,
            )
    _run(scenario, tmp_path)


def test_device_ack_command_binding_expiry_and_replay_rejection(tmp_path):
    async def scenario(factory):
        from datetime import datetime, timedelta, timezone
        from app.core.errors import ForbiddenError, NotFoundAppError

        service = SmsService(factory)
        created = await service.create_monitoring_rule(USER, "Snap discount alerts")
        rid = created["rule_id"]
        await service.approve_monitoring_rule(USER, rid)
        async with factory() as session:
            change = (await session.execute(
                select(SyncChange).where(SyncChange.entity_id == uuid.UUID(rid))
                .order_by(SyncChange.change_seq.desc()).limit(1)
            )).scalar_one()
            command = change.payload["command"]
            assert command["schema_version"] == 1
            assert command["device_scope"]["all_user_devices"] is True
            assert str(DEVICE) in command["device_scope"]["device_ids"]

        # Foreign/unknown device cannot acknowledge another user's command.
        with pytest.raises(ForbiddenError):
            await _ack(service, factory, USER, rid, device_id=OTHER_DEVICE, success=True)
        with pytest.raises(NotFoundAppError):
            await _ack(service, factory, OTHER, rid, device_id=OTHER_DEVICE, success=True)
        # Wrong command id, wrong version and missing device are rejected.
        with pytest.raises(ValidationAppError):
            await service.acknowledge_rule_installation(
                USER, rid, device_id=None, command_id=command["command_id"],
                rule_version=1, success=True,
            )
        with pytest.raises(ConflictAppError) as exc:
            await service.acknowledge_rule_installation(
                USER, rid, device_id=str(DEVICE), command_id="wrong",
                rule_version=1, success=True,
            )
        assert exc.value.code == "STALE_COMMAND"
        with pytest.raises(ConflictAppError) as exc:
            await service.acknowledge_rule_installation(
                USER, rid, device_id=str(DEVICE), command_id=command["command_id"],
                rule_version=99, success=True,
            )
        assert exc.value.code == "STALE_RULE_VERSION"

        # Expired command cannot activate.
        async with factory() as session:
            row = (await session.execute(
                select(SyncChange).where(SyncChange.id == change.id)
            )).scalar_one()
            payload = dict(row.payload)
            expired_command = dict(payload["command"])
            expired_command["expires_at"] = (
                datetime.now(timezone.utc) - timedelta(minutes=1)
            ).isoformat()
            payload["command"] = expired_command
            row.payload = payload
            await session.commit()
        with pytest.raises(ConflictAppError) as exc:
            await _ack(service, factory, USER, rid, device_id=DEVICE, success=True)
        assert exc.value.code == "COMMAND_EXPIRED"

        # Restore a valid future expiry then activate once; replay is idempotent.
        async with factory() as session:
            row = (await session.execute(
                select(SyncChange).where(SyncChange.id == change.id)
            )).scalar_one()
            payload = dict(row.payload)
            valid_command = dict(payload["command"])
            valid_command["expires_at"] = (
                datetime.now(timezone.utc) + timedelta(hours=1)
            ).isoformat()
            payload["command"] = valid_command
            row.payload = payload
            await session.commit()
        active = await _ack(service, factory, USER, rid, device_id=DEVICE, success=True)
        assert active["status"] == "active"
        replay = await _ack(service, factory, USER, rid, device_id=DEVICE, success=True)
        assert replay["status"] == "active"

        # A deleted rule can never be reactivated by an old command.
        created2 = await service.create_monitoring_rule(USER, "Digikala discount alerts")
        rid2 = created2["rule_id"]
        await service.approve_monitoring_rule(USER, rid2)
        async with factory() as session:
            old_command = (await session.execute(
                select(SyncChange).where(SyncChange.entity_id == uuid.UUID(rid2))
                .order_by(SyncChange.change_seq.desc()).limit(1)
            )).scalar_one().payload["command"]
        await service.delete_rule(USER, rid2)
        with pytest.raises(ConflictAppError):
            await service.acknowledge_rule_installation(
                USER, rid2, device_id=str(DEVICE),
                command_id=old_command["command_id"], rule_version=1, success=True,
            )
    _run(scenario, tmp_path)


def test_sms_tool_executors_require_user_and_persist(tmp_path):
    async def scenario(factory):
        from app.agent.tool_registry import ToolRegistry
        from app.agent.tools.sms_tools import (
            CREATE_RULE_TOOL,
            LIST_RULES_TOOL,
            UPDATE_RULE_TOOL,
            make_sms_executors,
            register_sms_tools,
        )

        registry = ToolRegistry()
        register_sms_tools(registry)
        assert len(registry.list_tools()) == 11

        service = SmsService(factory)
        executors = make_sms_executors(service, None, None)
        create = executors[(CREATE_RULE_TOOL, "1.0.0")]
        update = executors[(UPDATE_RULE_TOOL, "1.0.0")]
        list_rules = executors[(LIST_RULES_TOOL, "1.0.0")]

        with pytest.raises(ValidationAppError):
            await create({"instruction": "Snap discount alerts"}, {})

        result = await create(
            {"instruction": "Snap discount 20%", "suggested_name": "Snap 20"},
            {"user_id": USER},
        )
        assert result["status"] == "proposed"
        uuid.UUID(result["rule_id"])

        listed = await list_rules({}, {"user_id": USER})
        assert len(listed["rules"]) == 1

        upd = await update(
            {"rule_id": result["rule_id"], "new_name": "Renamed"},
            {"user_id": USER},
        )
        assert upd["status"] == "proposed"
        assert upd["version"] == 2
    _run(scenario, tmp_path)
