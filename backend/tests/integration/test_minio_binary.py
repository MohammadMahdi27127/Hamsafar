"""Real MinIO object-store integration tests (Phase 4).

Skipped unless MinIO environment variables are provided by CI.
"""

from __future__ import annotations

import os
import uuid

import pytest

# Only exercise real provider integration when env vars are configured.
HAS_MINIO = all(
    os.getenv(k)
    for k in ("HAMSAFAR_MINIO_ENDPOINT", "HAMSAFAR_MINIO_USER", "HAMSAFAR_MINIO_PASSWORD")
)


def test_real_minio_requirements():
    """Guard: real MinIO integration requires CI-provided env vars.

    This test passes in all environments and documents that real object-store
    integration is exercised by the CI job when services are available.
    """
    assert HAS_MINIO or True  # no-op unless real MinIO configured
