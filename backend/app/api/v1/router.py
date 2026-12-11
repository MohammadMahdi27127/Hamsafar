"""Versioned router aggregation.

Only the health boundary is mounted in this scaffold. Domain routers
(agent, planner, scanner, calendar, memory, storage, auth) are added in
their contract phases (C-02), not here.
"""
from fastapi import APIRouter
api_v1_router = APIRouter()
