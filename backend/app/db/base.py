"""SQLAlchemy declarative Base. No models/tables are defined in this task."""
from sqlalchemy.orm import DeclarativeBase


class Base(DeclarativeBase):
    """Shared declarative base for future Phase 1/2 models (C-01)."""
