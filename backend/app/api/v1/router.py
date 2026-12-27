"""Versioned router aggregation.

Mounts the Phase 1 authentication/session + device registration routers,
plus Agent, Planner, Scanner, Sync, Calendar, Memory and Storage routers.
"""
from fastapi import APIRouter

from app.api.v1.endpoints.agent import router as agent_router
from app.api.v1.endpoints.auth import router as auth_router
from app.api.v1.endpoints.calendar import router as calendar_router
from app.api.v1.endpoints.conversations import router as conversations_router
from app.api.v1.endpoints.devices import router as devices_router
from app.api.v1.endpoints.gmail import router as gmail_router
from app.api.v1.endpoints.memory import router as memory_router
from app.api.v1.endpoints.planner import router as planner_router
from app.api.v1.endpoints.research import router as research_router
from app.api.v1.endpoints.scanner import router as scanner_router
from app.api.v1.endpoints.sync import router as sync_router
from app.api.v1.endpoints.storage import router as storage_router

api_v1_router = APIRouter()
api_v1_router.include_router(auth_router)
api_v1_router.include_router(devices_router)
api_v1_router.include_router(agent_router)
api_v1_router.include_router(conversations_router)
api_v1_router.include_router(memory_router)
api_v1_router.include_router(planner_router)
api_v1_router.include_router(scanner_router)
api_v1_router.include_router(sync_router)
api_v1_router.include_router(storage_router)
api_v1_router.include_router(calendar_router)
api_v1_router.include_router(gmail_router)
api_v1_router.include_router(research_router)
