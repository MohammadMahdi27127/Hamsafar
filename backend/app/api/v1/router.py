"""Versioned router aggregation.

Phase 4 mounts the Agent Runtime router (C-02 paths). Planner, scanner,
calendar, memory, storage and auth routers arrive in their own phases.
"""
from fastapi import APIRouter

from app.api.v1.endpoints.agent import router as agent_router
from app.api.v1.endpoints.calendar import router as calendar_router
from app.api.v1.endpoints.planner import router as planner_router
from app.api.v1.endpoints.scanner import router as scanner_router
from app.api.v1.endpoints.sync import router as sync_router

api_v1_router = APIRouter()
api_v1_router.include_router(agent_router)
api_v1_router.include_router(planner_router)
api_v1_router.include_router(scanner_router)
api_v1_router.include_router(sync_router)
api_v1_router.include_router(calendar_router)
