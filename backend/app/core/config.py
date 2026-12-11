"""Environment settings structure.

Values come from environment variables only; no secrets are created or
committed. Provider/hosting values that are unresolved in the architecture
(Arvan model slug, Darkube plans, DB/Redis/Object-Storage endpoints) are
BLOCKED/TBD in F.12 and therefore intentionally absent/default-free here.
"""
from dataclasses import dataclass, field
import os

@dataclass(frozen=True)
class Settings:
    environment: str = field(default_factory=lambda: os.getenv("HAMSAFAR_ENV", "local"))
    log_level: str = field(default_factory=lambda: os.getenv("LOG_LEVEL", "INFO"))
    # Database URL is read at runtime only; never hard-code a real endpoint.
    database_url: str | None = field(default_factory=lambda: os.getenv("DATABASE_URL") or None)
