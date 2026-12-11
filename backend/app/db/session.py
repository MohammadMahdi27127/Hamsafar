"""Session factory boundary.

No engine is created at import time and no real database is contacted.
Phase 2 will wire SQLAlchemy 2.x session handling once the PostgreSQL
plan/endpoint is unblocked (B-01/F.12). Until then this fails closed.
"""
from collections.abc import Iterator

def get_session() -> Iterator[None]:
    raise RuntimeError("Database session is not configured in scaffold (blocked: B-01).")
    yield  # pragma: no cover
