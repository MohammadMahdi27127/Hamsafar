"""Scanner repository (Phase 7, Appendix B).

Thin, user-scoped queries over ``scanner_reports`` /
``scanner_findings``. Every query is filtered by ``user_id`` so a
report or finding is invisible (404) to any other owner. Business
rules (validation, redaction caps, upsert semantics) live in the
service, mirroring the Planner domain split.
"""
from __future__ import annotations

import uuid
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.models.agent import Device
from app.db.models.scanner import ScannerFinding, ScannerReport


async def get_owned_device(session: AsyncSession, user_id: uuid.UUID,
                           device_id: uuid.UUID) -> Device | None:
    stmt = select(Device).where(Device.id == device_id, Device.user_id == user_id)
    return (await session.execute(stmt)).scalar_one_or_none()


async def get_report(session: AsyncSession, user_id: uuid.UUID,
                     report_id: uuid.UUID) -> ScannerReport | None:
    stmt = select(ScannerReport).where(
        ScannerReport.id == report_id, ScannerReport.user_id == user_id)
    return (await session.execute(stmt)).scalar_one_or_none()


async def list_reports(session: AsyncSession, user_id: uuid.UUID, *,
                       cursor: tuple[datetime, uuid.UUID] | None,
                       limit: int) -> list[ScannerReport]:
    stmt = select(ScannerReport).where(ScannerReport.user_id == user_id)
    if cursor is not None:
        created_at, report_id = cursor
        stmt = stmt.where(
            (ScannerReport.created_at < created_at)
            | ((ScannerReport.created_at == created_at) & (ScannerReport.id < report_id)))
    stmt = stmt.order_by(ScannerReport.created_at.desc(), ScannerReport.id.desc()).limit(limit + 1)
    return list((await session.execute(stmt)).scalars().all())


async def get_finding(session: AsyncSession, user_id: uuid.UUID,
                      finding_id: uuid.UUID) -> ScannerFinding | None:
    stmt = select(ScannerFinding).where(
        ScannerFinding.id == finding_id, ScannerFinding.user_id == user_id)
    return (await session.execute(stmt)).scalar_one_or_none()


async def list_findings(session: AsyncSession, user_id: uuid.UUID, *,
                        report_id: uuid.UUID | None,
                        cursor: tuple[datetime, uuid.UUID] | None,
                        limit: int) -> list[ScannerFinding]:
    stmt = select(ScannerFinding).where(ScannerFinding.user_id == user_id)
    if report_id is not None:
        stmt = stmt.where(ScannerFinding.report_id == report_id)
    if cursor is not None:
        created_at, finding_id = cursor
        stmt = stmt.where(
            (ScannerFinding.created_at < created_at)
            | ((ScannerFinding.created_at == created_at) & (ScannerFinding.id < finding_id)))
    stmt = stmt.order_by(ScannerFinding.created_at.desc(), ScannerFinding.id.desc()).limit(limit + 1)
    return list((await session.execute(stmt)).scalars().all())
