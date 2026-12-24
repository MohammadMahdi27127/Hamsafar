"""SMS Intelligence domain service (Phase 7).

Responsibilities:
- Persist rule specifications (never raw SMS bodies) through
  :class:`SmsRuleRepository`.
- Enforce the user-approved lifecycle: ``proposed`` -> ``approved`` (device
  installation pending) -> ``active`` (only after device acknowledgement).
- Publish versioned rule commands into the existing sync change stream
  (``sync_changes`` with ``entity_type='sms_rule'``) so devices receive each
  rule version through the existing ``/sync/pull`` transport.
- Integrate with Memory (lifecycle-aware learning signals) and Planner
  (proposals through the real :class:`PlannerService`).
"""
from __future__ import annotations

import uuid
from datetime import datetime, timedelta, timezone
from typing import Any

from sqlalchemy import select

from app.core.errors import (
    ConflictAppError,
    ForbiddenError,
    NotFoundAppError,
    ValidationAppError,
)
from app.db.models.agent import Device
from app.db.models.planner import SyncChange
from app.db.models.sms import SmsMonitoringHistory
from app.domains.planner import repository as planner_repo
from app.feature.sms.sms_instruction import (
    parse_rule_instruction,
    parse_structured_rule_proposal,
)
from app.feature.sms.sms_models import (
    SmsAction,
    SmsContentCondition,
    SmsRuleSpec,
    SmsRuleStatus,
    SmsSenderCondition,
    SmsSpecError,
    can_transition_rule_status,
)
from app.feature.sms.sms_rule_codec import SmsRuleCodec
from app.feature.sms.sms_repository import (
    SmsFeedbackRepository,
    SmsHistoryRepository,
    SmsMatchRepository,
    SmsRuleRepository,
    SmsStatisticsRepository,
)

_FEEDBACK_TYPES = frozenset({
    "useful", "not_relevant", "wrong_sender", "wrong_classification",
    "threshold_correction",
})
_CORRECTION_FEEDBACK_TYPES = frozenset({
    "wrong_sender", "wrong_classification", "threshold_correction",
})
_COMMAND_TTL = timedelta(hours=24)


def _uid(value, field: str = "user_id") -> uuid.UUID:
    if isinstance(value, uuid.UUID):
        return value
    try:
        return uuid.UUID(str(value))
    except (TypeError, ValueError, AttributeError):
        raise ValidationAppError(
            f"{field} must be a valid UUID.",
            details=[{"field": field, "type": "invalid"}],
        )


def _iso(value: datetime) -> str:
    return value.astimezone(timezone.utc).isoformat()


class SmsService:
    def __init__(self, session_factory):
        self._factory = session_factory

    # -- helpers -------------------------------------------------------------

    @staticmethod
    async def _append_rule_change(
        session, user_id: uuid.UUID, rule, spec: SmsRuleSpec | None,
        operation: str,
    ) -> None:
        now = datetime.now(timezone.utc)
        device_ids = sorted(
            str(device_id)
            for device_id in (await session.execute(
                select(Device.id).where(Device.user_id == user_id)
            )).scalars()
        )
        command_id = str(uuid.uuid4())
        payload = {
            "command": {
                "schema_version": 1,
                "command_id": command_id,
                "user_id": str(user_id),
                "device_scope": {"all_user_devices": True, "device_ids": device_ids},
                "rule_id": spec.rule_id if spec else str(rule.id),
                "rule_version": spec.version if spec else int(rule.version),
                "operation": operation,
                "status": spec.status.value if spec else SmsRuleStatus.deleted.value,
                "spec": spec.to_wire() if spec else None,
                "issued_at": _iso(now),
                "expires_at": _iso(now + _COMMAND_TTL),
                "idempotency_key": (
                    f"sms:{spec.rule_id if spec else rule.id}:"
                    f"v{spec.version if spec else rule.version}:{operation}"
                ),
            }
        }
        await planner_repo.append_change(
            session,
            user_id=user_id,
            entity_type="sms_rule",
            entity_id=rule.id,
            entity_version=int(spec.version if spec else rule.version),
            operation=operation,
            payload=payload,
        )

    @staticmethod
    def _parse_conditions_payload(payload: Any) -> tuple[SmsSenderCondition | None, list[SmsContentCondition] | None]:
        if not isinstance(payload, dict) or not payload:
            raise ValidationAppError(
                "new_conditions must be a non-empty object with senderCondition "
                "and/or contentConditions.",
                details=[{"field": "new_conditions", "type": "invalid"}],
            )
        aliases = {
            "senderCondition": "senderCondition",
            "sender_condition": "senderCondition",
            "contentConditions": "contentConditions",
            "content_conditions": "contentConditions",
        }
        normalized: dict[str, Any] = {}
        for key, value in payload.items():
            if key not in aliases:
                raise ValidationAppError(
                    f"Unsupported field in new_conditions: {key!r}",
                    details=[{"field": f"new_conditions.{key}", "type": "unknown"}],
                )
            normalized[aliases[key]] = value
        if "body" in payload or "rawBody" in payload or "raw_body" in payload:
            raise ValidationAppError("Raw SMS content is not allowed in rule conditions.")
        sender = None
        conditions = None
        try:
            if "senderCondition" in normalized:
                sender = SmsSenderCondition.from_wire(normalized["senderCondition"])
            if "contentConditions" in normalized:
                conditions = SmsRuleCodec.parse_content_conditions(normalized["contentConditions"])
        except SmsSpecError as exc:
            raise ValidationAppError(str(exc)) from exc
        return sender, conditions

    @staticmethod
    def _parse_actions_payload(payload: Any) -> list[SmsAction]:
        if isinstance(payload, dict) and "actions" in payload:
            raw_actions = payload["actions"]
        else:
            raw_actions = payload
        if not isinstance(raw_actions, list) or not raw_actions:
            raise ValidationAppError(
                "new_actions must provide a non-empty actions array.",
                details=[{"field": "new_actions", "type": "invalid"}],
            )
        try:
            SmsRuleCodec._assert_no_body_keys(raw_actions)
            actions = [SmsAction.from_wire(item) for item in raw_actions]
        except SmsSpecError as exc:
            raise ValidationAppError(str(exc)) from exc
        if not any(a.type == "notify_user" for a in actions):
            raise ValidationAppError(
                "actions must include a notify_user action so matches are visible to the user."
            )
        return actions

    @staticmethod
    def _validate_schedule(schedule: Any) -> dict:
        if not isinstance(schedule, dict):
            raise ValidationAppError("new_schedule must be an object or null.")
        allowed = {"activeWindows", "quietHours"}
        unknown = set(schedule) - allowed
        if unknown:
            raise ValidationAppError(f"Unknown schedule fields: {sorted(unknown)}")
        try:
            SmsRuleCodec._assert_no_body_keys(schedule)
        except SmsSpecError as exc:
            raise ValidationAppError(str(exc)) from exc
        windows = schedule.get("activeWindows", [])
        if not isinstance(windows, list):
            raise ValidationAppError("activeWindows must be an array.")
        for window in windows:
            if not isinstance(window, dict):
                raise ValidationAppError("activeWindows entries must be objects.")
            if set(window) - {"dayOfWeek", "startMinutesOfDay", "endMinutesOfDay"}:
                raise ValidationAppError("Unknown activeWindow fields.")
            day = window.get("dayOfWeek")
            if day is not None and (
                isinstance(day, bool) or not isinstance(day, int) or not (0 <= day <= 6)
            ):
                raise ValidationAppError("dayOfWeek must be an integer in [0, 6].")
            start = window.get("startMinutesOfDay", 0)
            end = window.get("endMinutesOfDay", 1439)
            for name, val in (("startMinutesOfDay", start), ("endMinutesOfDay", end)):
                if isinstance(val, bool) or not isinstance(val, int) or not (0 <= val <= 1439):
                    raise ValidationAppError(f"{name} must be an integer in [0, 1439].")
        quiet = schedule.get("quietHours")
        if quiet is not None:
            if not isinstance(quiet, dict) or set(quiet) - {"startMinutesOfDay", "endMinutesOfDay"}:
                raise ValidationAppError("quietHours must be an object with start/end minutes.")
            for name in ("startMinutesOfDay", "endMinutesOfDay"):
                val = quiet.get(name, 0)
                if isinstance(val, bool) or not isinstance(val, int) or not (0 <= val <= 1439):
                    raise ValidationAppError(f"quietHours.{name} must be an integer in [0, 1439].")
        return schedule

    # -- rule creation -------------------------------------------------------

    async def create_monitoring_rule(
        self, user_id: uuid.UUID, instruction: str, suggested_name: str | None = None,
        *, constraints: dict | None = None, proposal: dict | None = None,
    ) -> dict:
        owner = _uid(user_id)
        if not isinstance(instruction, str) or not instruction.strip():
            raise ValidationAppError(
                "instruction must be a non-empty string.",
                details=[{"field": "instruction", "type": "invalid"}],
            )
        if len(instruction) > 2000:
            raise ValidationAppError("instruction is too long (max 2000 characters).")
        rule_id = str(uuid.uuid4())
        parsed = (
            parse_structured_rule_proposal(
                proposal, rule_id=rule_id, suggested_name=suggested_name,
            )
            if proposal is not None
            else parse_rule_instruction(
                instruction, rule_id=rule_id, suggested_name=suggested_name,
                constraints=constraints,
            )
        )
        spec = parsed.spec
        try:
            spec_json = SmsRuleCodec.encode(spec)
        except SmsSpecError as exc:
            raise ValidationAppError(str(exc)) from exc

        async with self._factory() as session:
            rule = await SmsRuleRepository.upsert(session, owner, {
                "rule_id": rule_id,
                "name": spec.name,
                "status": SmsRuleStatus.proposed,
                "spec_json": spec_json,
                "version": spec.version,
            })
            await self._append_rule_change(session, owner, rule, spec, "upsert")
            await session.commit()

        return {
            "rule_id": rule_id,
            "name": spec.name,
            "status": SmsRuleStatus.proposed.value,
            "rule_spec": spec_json,
            "version": spec.version,
            "user_summary": parsed.summary,
            "confirmation_question": parsed.confirmation_question,
            "requires_user_approval": True,
        }

    async def list_rules(self, user_id: uuid.UUID, only_active: bool = False) -> list[dict]:
        async with self._factory() as session:
            return await SmsRuleRepository.list_for_user(session, _uid(user_id), only_active)

    async def get_rule(self, user_id: uuid.UUID, rule_id: str) -> dict:
        async with self._factory() as session:
            rule = await SmsRuleRepository.get_by_id(session, _uid(user_id), rule_id)
            if not rule:
                raise NotFoundAppError("SMS rule not found")
            return rule

    # -- rule updates --------------------------------------------------------

    async def update_rule(
        self, user_id: uuid.UUID, rule_id: str, *, new_name: str | None = None,
        new_conditions: dict | None = None, new_schedule: dict | None = None,
        new_actions: dict | list | None = None,
    ) -> dict:
        owner = _uid(user_id)
        if new_name is None and new_conditions is None and new_schedule is None and new_actions is None:
            raise ValidationAppError("At least one field must be provided to update the rule.")
        if new_name is not None:
            if not isinstance(new_name, str) or not new_name.strip():
                raise ValidationAppError("new_name must be a non-empty string.")
            if len(new_name.strip()) > 255:
                raise ValidationAppError("new_name exceeds 255 characters.")

        async with self._factory() as session:
            row = await SmsRuleRepository.get_row(session, owner, rule_id)
            if row is None:
                raise NotFoundAppError("SMS rule not found")
            if row.status == SmsRuleStatus.deleted:
                raise ConflictAppError(
                    "Deleted SMS rules cannot be updated.",
                    code="INVALID_STATE_TRANSITION",
                )
            existing = SmsRuleCodec.decode_or_none(row.spec_json)
            if existing is None:
                raise ValidationAppError("Stored SMS rule specification is invalid.")
            if existing.rule_id != str(row.id):
                raise ValidationAppError("Stored SMS rule specification does not match the rule id.")

            sender = existing.sender_condition
            conditions = existing.content_conditions
            if new_conditions is not None:
                parsed_sender, parsed_conditions = self._parse_conditions_payload(new_conditions)
                if parsed_sender is not None:
                    sender = parsed_sender
                if parsed_conditions is not None:
                    conditions = parsed_conditions
            schedule = existing.schedule
            if new_schedule is not None:
                schedule = self._validate_schedule(new_schedule)
            actions = existing.actions
            if new_actions is not None:
                actions = self._parse_actions_payload(new_actions)

            # An active rule whose spec changes must wait for the device to
            # acknowledge the new version before it is considered active again.
            new_status = (
                SmsRuleStatus.approved if row.status == SmsRuleStatus.active else row.status
            )
            new_version = int(row.version) + 1
            new_spec = SmsRuleSpec(
                rule_id=existing.rule_id,
                name=new_name.strip() if new_name is not None else existing.name,
                status=new_status,
                sender_condition=sender,
                content_conditions=list(conditions),
                schedule=schedule,
                actions=list(actions),
                execution_location="device",
                version=new_version,
            )
            try:
                spec_json = SmsRuleCodec.encode(new_spec)
            except SmsSpecError as exc:
                raise ValidationAppError(str(exc)) from exc

            updated = await SmsRuleRepository.upsert(session, owner, {
                "rule_id": str(row.id),
                "name": new_spec.name,
                "status": new_status,
                "spec_json": spec_json,
                "version": new_version,
            })
            await self._append_rule_change(session, owner, updated, new_spec, "upsert")
            await session.commit()

        return {
            "rule_id": str(updated.id),
            "name": updated.name,
            "status": new_status.value,
            "version": new_version,
            "rule_spec": spec_json,
            "updated_at_epoch_ms": int(updated.updated_at.timestamp() * 1000),
        }

    async def update_rule_status(
        self, user_id: uuid.UUID, rule_id: str, new_status: SmsRuleStatus
    ) -> dict:
        owner = _uid(user_id)
        if not isinstance(new_status, SmsRuleStatus):
            try:
                new_status = SmsRuleStatus(new_status)
            except ValueError:
                raise ValidationAppError(f"Unsupported SMS rule status: {new_status!r}")
        async with self._factory() as session:
            row = await SmsRuleRepository.get_row(session, owner, rule_id)
            if row is None:
                raise NotFoundAppError("SMS rule not found")
            current = row.status if isinstance(row.status, SmsRuleStatus) else SmsRuleStatus(row.status)
            if current == new_status:
                return await SmsRuleRepository.get_by_id(session, owner, rule_id)
            if not can_transition_rule_status(current, new_status):
                raise ConflictAppError(
                    f"Cannot transition SMS rule from '{current.value}' to '{new_status.value}'.",
                    code="INVALID_STATE_TRANSITION",
                )
            if new_status == SmsRuleStatus.active:
                # Only device acknowledgement may activate a rule; direct tool
                # calls must go through acknowledge_rule_installation.
                raise ConflictAppError(
                    "A rule becomes active only after the device acknowledges installation.",
                    code="DEVICE_ACK_REQUIRED",
                )
            return await self._apply_status(session, owner, row, new_status)

    async def _apply_status(self, session, owner, row, new_status: SmsRuleStatus) -> dict:
        spec = SmsRuleCodec.decode_or_none(row.spec_json)
        if spec is not None:
            spec.status = new_status
        updated = await SmsRuleRepository.upsert(session, owner, {
            "rule_id": str(row.id),
            "status": new_status,
        })
        if spec is not None:
            try:
                updated.spec_json = SmsRuleCodec.encode(spec)
                await session.flush()
            except SmsSpecError:
                pass
        operation = "delete" if new_status == SmsRuleStatus.deleted else "upsert"
        await self._append_rule_change(session, owner, updated, spec, operation)
        await session.commit()
        result = await SmsRuleRepository.get_by_id(session, owner, str(updated.id))
        return result or {}

    async def approve_monitoring_rule(self, user_id: uuid.UUID, rule_id: str) -> dict:
        return await self.update_rule_status(user_id, rule_id, SmsRuleStatus.approved)

    async def pause_rule(self, user_id: uuid.UUID, rule_id: str) -> dict:
        owner = _uid(user_id)
        async with self._factory() as session:
            row = await SmsRuleRepository.get_row(session, owner, rule_id)
            if row is None:
                raise NotFoundAppError("SMS rule not found")
            current = row.status if isinstance(row.status, SmsRuleStatus) else SmsRuleStatus(row.status)
            if current == SmsRuleStatus.paused:
                return await SmsRuleRepository.get_by_id(session, owner, rule_id) or {}
            if current != SmsRuleStatus.active:
                raise ConflictAppError(
                    f"Only an active rule can be paused (current status: '{current.value}').",
                    code="INVALID_STATE_TRANSITION",
                )
        return await self.update_rule_status(user_id, rule_id, SmsRuleStatus.paused)

    async def resume_rule(self, user_id: uuid.UUID, rule_id: str) -> dict:
        """Resuming a paused rule re-requests installation (approved state)."""
        owner = _uid(user_id)
        async with self._factory() as session:
            row = await SmsRuleRepository.get_row(session, owner, rule_id)
            if row is None:
                raise NotFoundAppError("SMS rule not found")
            current = row.status if isinstance(row.status, SmsRuleStatus) else SmsRuleStatus(row.status)
            if current != SmsRuleStatus.paused:
                raise ConflictAppError(
                    f"Only a paused rule can be resumed (current status: '{current.value}').",
                    code="INVALID_STATE_TRANSITION",
                )
        return await self.update_rule_status(user_id, rule_id, SmsRuleStatus.approved)

    async def delete_rule(self, user_id: uuid.UUID, rule_id: str) -> dict:
        owner = _uid(user_id)
        async with self._factory() as session:
            row = await SmsRuleRepository.get_row(session, owner, rule_id)
            if row is None:
                raise NotFoundAppError("SMS rule not found")
            if row.status == SmsRuleStatus.deleted:
                return await SmsRuleRepository.get_by_id(session, owner, rule_id)
        return await self.update_rule_status(user_id, rule_id, SmsRuleStatus.deleted)

    async def acknowledge_rule_installation(
        self,
        user_id: uuid.UUID,
        rule_id: str,
        *,
        device_id,
        command_id: str,
        rule_version: int,
        success: bool,
    ) -> dict:
        """Authenticated, version- and command-bound installation acknowledgement.

        The caller's authenticated transport must derive ``device_id`` from the
        device credential; client-supplied ownership is never trusted. The
        command must be the latest device-scoped command for the rule, match
        its rule id/version, and be unexpired. Repeated identical successful
        acknowledgements are idempotent; stale, foreign, revoked or expired
        commands cannot activate a rule.
        """
        owner = _uid(user_id)
        device_uuid = _uid(device_id, "device_id")
        if not isinstance(command_id, str) or not command_id.strip():
            raise ValidationAppError("command_id is required.")
        if (
            isinstance(rule_version, bool)
            or not isinstance(rule_version, int)
            or rule_version < 1
        ):
            raise ValidationAppError("rule_version must be a positive integer.")
        async with self._factory() as session:
            device = (await session.execute(select(Device).where(
                Device.id == device_uuid, Device.user_id == owner
            ))).scalar_one_or_none()
            if device is None:
                raise ForbiddenError("Device does not belong to the authenticated user.")
            if str(getattr(device, "status", "active")).lower() in {"revoked", "disabled"}:
                raise ForbiddenError("Device credential has been revoked.")
            row = await SmsRuleRepository.get_row(session, owner, rule_id)
            if row is None:
                raise NotFoundAppError("SMS rule not found")
            current = row.status if isinstance(row.status, SmsRuleStatus) else SmsRuleStatus(row.status)
            if current == SmsRuleStatus.deleted:
                raise ConflictAppError(
                    "A deleted SMS rule cannot be acknowledged or reactivated.",
                    code="INVALID_STATE_TRANSITION",
                )
            if int(row.version) != rule_version:
                raise ConflictAppError(
                    "Acknowledgement rule version does not match the stored version.",
                    code="STALE_RULE_VERSION",
                )
            latest = (await session.execute(
                select(SyncChange)
                .where(
                    SyncChange.user_id == owner,
                    SyncChange.entity_type == "sms_rule",
                    SyncChange.entity_id == row.id,
                )
                .order_by(SyncChange.change_seq.desc())
                .limit(1)
            )).scalar_one_or_none()
            if latest is None:
                raise ConflictAppError(
                    "No device command exists for this SMS rule.",
                    code="COMMAND_NOT_FOUND",
                )
            command = (latest.payload or {}).get("command") if isinstance(latest.payload, dict) else None
            if not isinstance(command, dict):
                raise ConflictAppError("Stored SMS command payload is invalid.", code="COMMAND_INVALID")
            if command.get("command_id") != command_id.strip():
                raise ConflictAppError(
                    "Acknowledgement command id does not match the latest command.",
                    code="STALE_COMMAND",
                )
            if str(command.get("rule_id")) != str(row.id):
                raise ConflictAppError("Command rule id mismatch.", code="COMMAND_RULE_MISMATCH")
            if command.get("rule_version") != rule_version or int(latest.entity_version) != rule_version:
                raise ConflictAppError(
                    "Acknowledgement does not match the command rule version.",
                    code="STALE_RULE_VERSION",
                )
            scope = command.get("device_scope")
            if isinstance(scope, dict) and scope.get("all_user_devices") is not True:
                allowed_devices = scope.get("device_ids")
                if isinstance(allowed_devices, list) and str(device_uuid) not in {
                    str(value) for value in allowed_devices
                }:
                    raise ForbiddenError("Command is not scoped to this device.")
            operation = command.get("operation")
            if success and operation not in {"upsert", "update"}:
                raise ConflictAppError(
                    f"Command operation '{operation}' cannot activate a rule.",
                    code="INVALID_COMMAND_OPERATION",
                )
            target = SmsRuleStatus.active if success else SmsRuleStatus.failed
            if current == target:
                return await SmsRuleRepository.get_by_id(session, owner, rule_id) or {}
            try:
                expires_at = command.get("expires_at")
                if not isinstance(expires_at, str):
                    raise ValueError("missing expiry")
                expiry = datetime.fromisoformat(expires_at)
                if expiry.tzinfo is None:
                    expiry = expiry.replace(tzinfo=timezone.utc)
            except (TypeError, ValueError):
                raise ConflictAppError(
                    "Stored SMS command has an invalid expiry.",
                    code="COMMAND_INVALID",
                )
            if datetime.now(timezone.utc) > expiry:
                raise ConflictAppError(
                    "SMS installation command has expired.",
                    code="COMMAND_EXPIRED",
                )
            if current != SmsRuleStatus.approved:
                raise ConflictAppError(
                    f"Cannot acknowledge installation from status '{current.value}'.",
                    code="INVALID_STATE_TRANSITION",
                )
            return await self._apply_status(session, owner, row, target)

    # -- read-only views -----------------------------------------------------

    async def get_history(
        self, user_id: uuid.UUID, rule_id: str | None = None, limit: int = 50
    ) -> list[dict]:
        async with self._factory() as session:
            return await SmsHistoryRepository.list(session, _uid(user_id), rule_id, limit)

    async def get_statistics(self, user_id: uuid.UUID) -> dict:
        async with self._factory() as session:
            return await SmsStatisticsRepository.get(session, _uid(user_id))

    # -- feedback + memory ---------------------------------------------------

    async def submit_feedback(
        self, user_id: uuid.UUID, match_id: str, feedback_type: str,
        note: str | None = None, memory_service=None,
    ) -> dict:
        owner = _uid(user_id)
        match_uuid = _uid(match_id, "match_id")
        if feedback_type not in _FEEDBACK_TYPES:
            raise ValidationAppError(
                f"Unsupported feedback_type: {feedback_type!r}",
                details=[{"field": "feedback_type", "type": "invalid"}],
            )
        if note is not None:
            if not isinstance(note, str):
                raise ValidationAppError("feedback_note must be a string.")
            note = note.strip()
            if len(note) > 500:
                raise ValidationAppError("feedback_note exceeds 500 characters.")
            if not note:
                note = None

        feedback_id = str(uuid.uuid4())
        async with self._factory() as session:
            match = await SmsMatchRepository.get_row(session, owner, match_uuid)
            if match is None:
                raise NotFoundAppError("SMS match not found")
            await SmsFeedbackRepository.insert(session, owner, {
                "id": feedback_id,
                "match_id": str(match_uuid),
                "feedback_type": feedback_type,
                "feedback_note": note,
                "created_at_epoch_ms": int(datetime.now(timezone.utc).timestamp() * 1000),
            })
            await session.commit()

        memory_item_id = None
        if memory_service is not None:
            memory_item_id = await self._record_feedback_memory(
                memory_service, owner, str(match_uuid), feedback_type, note
            )
        return {
            "match_id": str(match_uuid),
            "feedback_id": feedback_id,
            "feedback_type": feedback_type,
            "memory_item_id": memory_item_id,
            "updated_at_epoch_ms": int(datetime.now(timezone.utc).timestamp() * 1000),
        }

    @staticmethod
    async def _record_feedback_memory(
        memory_service, user_id: uuid.UUID, match_id: str, feedback_type: str,
        note: str | None,
    ) -> str | None:
        """Record only meaningful learning signals; never raw SMS or 1.0 confidence.

        - Explicit user corrections become active, corrected preference items
          with high (but not 1.0) confidence.
        - ``not_relevant`` is not persisted to Memory (weak/noisy signal).
        - ``useful`` becomes a candidate, inferred, low-confidence signal that
          still requires confirmation.
        """
        if feedback_type == "not_relevant":
            return None
        safe_note = note or ""
        # Never persist something that looks like an OTP/code in memory text.
        if any(ch.isdigit() for ch in safe_note):
            import re
            if re.search(r"\d{4,8}", safe_note):
                safe_note = re.sub(r"\d{4,8}", "[redacted]", safe_note)
        content = f"SMS extraction feedback ({feedback_type}) for match {match_id}."
        if safe_note:
            content += f" {safe_note}"
        content = content[:500]
        structured = {
            "feature": "sms_intelligence",
            "match_id": match_id,
            "feedback_type": feedback_type,
            "note": safe_note[:200],
        }
        try:
            if feedback_type in _CORRECTION_FEEDBACK_TYPES:
                item = await memory_service.create_item(
                    user_id=user_id,
                    memory_type="learning",
                    content=content,
                    source_type="user_correction",
                    activation_mode="explicit",
                    confirmation_status="corrected",
                    sensitivity_level="normal",
                    status="active",
                    confidence=0.9,
                    structured_value=structured,
                )
            else:  # useful
                item = await memory_service.create_item(
                    user_id=user_id,
                    memory_type="learning",
                    content=content,
                    source_type="tool_result",
                    activation_mode="inferred_low_risk",
                    confirmation_status="inferred",
                    sensitivity_level="normal",
                    status="candidate",
                    confidence=0.5,
                    structured_value=structured,
                )
        except Exception:
            # Memory failures must not fail feedback persistence.
            return None
        return str(item.get("id")) if isinstance(item, dict) else None

    # -- planner proposals ---------------------------------------------------

    async def create_planner_proposal(
        self, user_id: uuid.UUID, match_id: str, summary: str, items: list[dict],
        planner_service,
    ) -> dict:
        owner = _uid(user_id)
        match_uuid = _uid(match_id, "match_id")
        if not isinstance(summary, str) or not summary.strip():
            raise ValidationAppError("proposal_summary must be a non-empty string.")
        if len(summary) > 500:
            raise ValidationAppError("proposal_summary exceeds 500 characters.")
        if not isinstance(items, list) or not items:
            raise ValidationAppError("proposal_items must be a non-empty array.")
        try:
            SmsRuleCodec._assert_no_body_keys(items)
        except SmsSpecError as exc:
            raise ValidationAppError(str(exc)) from exc
        normalized_items: list[dict] = []
        for idx, raw in enumerate(items):
            if not isinstance(raw, dict):
                raise ValidationAppError(
                    "Each proposal item must be an object.",
                    details=[{"field": f"proposal_items[{idx}]", "type": "invalid"}],
                )
            if "item_type" in raw:
                normalized_items.append({
                    k: v for k, v in raw.items()
                    if k in {"item_type", "payload", "schema_version", "position"}
                })
                continue
            # Accept legacy SMS tool item shape {label, value, metadata} by
            # mapping it to a Planner task item (still requires user approval).
            if "label" in raw:
                label = raw.get("label")
                if not isinstance(label, str) or not label.strip():
                    raise ValidationAppError("proposal item label must be non-empty.")
                description_parts = [
                    str(part).strip()
                    for part in (raw.get("value"), raw.get("metadata"))
                    if part is not None and str(part).strip()
                ]
                payload: dict[str, Any] = {
                    "title": label.strip()[:240],
                    "priority": 3,
                    "timezone": "UTC",
                    "all_day": False,
                }
                if description_parts:
                    payload["description"] = " ".join(description_parts)[:2000]
                normalized_items.append({
                    "item_type": "task",
                    "payload": payload,
                    "position": idx,
                })
                continue
            normalized_items.append(raw)

        # Serialize proposal creation per SMS match. Holding a row lock while
        # the Planner transaction runs means concurrent workers cannot both
        # pass the preliminary check; the waiter sees the committed
        # proposal_created/proposal_id and returns the existing proposal.
        # No external network call is made inside this lock.
        async with self._factory() as session:
            match = (await session.execute(
                select(SmsMonitoringHistory)
                .where(
                    SmsMonitoringHistory.user_id == owner,
                    SmsMonitoringHistory.id == match_uuid,
                )
                .with_for_update()
            )).scalar_one_or_none()
            if match is None:
                raise NotFoundAppError("SMS match not found")
            if match.proposal_created and match.proposal_id:
                existing_id = str(match.proposal_id)
                get_existing = getattr(planner_service, "get_proposal", None)
                if callable(get_existing):
                    existing = await get_existing(owner, existing_id)
                    return {
                        "proposal_id": existing_id,
                        "status": existing.get("status", "pending_approval"),
                        "created_at_epoch_ms": int(datetime.now(timezone.utc).timestamp() * 1000),
                        "idempotent_replay": True,
                    }
                return {
                    "proposal_id": existing_id,
                    "status": "pending_approval",
                    "created_at_epoch_ms": int(datetime.now(timezone.utc).timestamp() * 1000),
                    "idempotent_replay": True,
                }

            try:
                planner_result = await planner_service.create_proposal(
                    user_id=owner,
                    summary=summary.strip(),
                    items=normalized_items,
                )
            except ValidationAppError:
                await session.rollback()
                raise
            except SmsSpecError as exc:
                await session.rollback()
                raise ValidationAppError(str(exc)) from exc
            except Exception:
                await session.rollback()
                raise

            proposal_id = planner_result.get("id")
            if not proposal_id:
                await session.rollback()
                raise ValidationAppError("Planner did not return a proposal id.")

            match.proposal_created = True
            match.proposal_id = _uid(proposal_id, "proposal_id")
            await session.commit()

        return {
            "proposal_id": str(proposal_id),
            "status": planner_result.get("status", "pending_approval"),
            "created_at_epoch_ms": int(datetime.now(timezone.utc).timestamp() * 1000),
            "idempotent_replay": False,
        }
