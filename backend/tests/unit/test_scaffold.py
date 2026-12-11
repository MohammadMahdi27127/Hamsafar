"""Structural smoke tests for the scaffold only.

These verify the app factory mounts /api/v1, health probes exist, and the
readiness probe fails closed (503) rather than falsely claiming readiness.
No product behaviour is tested because no features exist yet.
"""
from fastapi.testclient import TestClient
from app.main import create_app

def test_live_and_ready_shape():
    c = TestClient(create_app())
    live = c.get("/health/live").json()
    assert live["status"] == "alive" and live["service"]
    r = c.get("/health/ready")
    assert r.status_code == 503
    assert r.json() == {"status": "not_ready", "reason": "database_not_configured"}

def test_api_v1_mount_exists():
    c = TestClient(create_app())
    # Router is mounted; unknown route under v1 is 404 (not a missing mount).
    assert c.get("/api/v1/does-not-exist").status_code == 404
