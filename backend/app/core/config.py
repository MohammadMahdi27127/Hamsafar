"""Centralised environment configuration.

All values come from environment variables; no secret or production
endpoint is hard-coded or committed. Unresolved items (real PostgreSQL
plan/endpoint and async driver, Arvan slug, Redis/MinIO endpoints, token
policy) stay BLOCKED/TBD in the architecture (F.12) and are simply absent
here — see backend/.env.example for the full variable list.

Fail-safe rule: a missing DATABASE_URL is a valid *local scaffold* state
(health/live works, readiness reports 503), but in a `production`
environment startup fails fast instead of serving traffic without a DB.
"""
import os
from dataclasses import dataclass, field

ALLOWED_LOG_LEVELS = {"DEBUG", "INFO", "WARNING", "ERROR", "CRITICAL"}


class ConfigurationError(RuntimeError):
    """Raised when required configuration is missing or invalid."""


def _env(name: str, default: str | None = None) -> str | None:
    value = os.getenv(name)
    return value if value not in (None, "") else default


@dataclass(frozen=True)
class Settings:
    environment: str = field(default_factory=lambda: _env("HAMSAFAR_ENV", "local") or "local")
    service_name: str = field(default_factory=lambda: _env("HAMSAFAR_SERVICE_NAME", "hamsafar-api") or "hamsafar-api")
    log_level: str = field(default_factory=lambda: (_env("LOG_LEVEL", "INFO") or "INFO").upper())
    # Read at runtime only (may embed credentials) — never log this value.
    database_url: str | None = field(default_factory=lambda: _env("DATABASE_URL"))
    database_echo: bool = field(default_factory=lambda: (_env("DATABASE_ECHO", "false") or "false").lower() in {"1", "true", "yes"})
    db_health_timeout_seconds: float = field(default_factory=lambda: float(_env("HAMSAFAR_DB_HEALTH_TIMEOUT_SECONDS", "5") or "5"))

    @property
    def database_configured(self) -> bool:
        return bool(self.database_url)

    def validate_for_startup(self) -> None:
        if self.log_level not in ALLOWED_LOG_LEVELS:
            raise ConfigurationError(f"LOG_LEVEL must be one of {sorted(ALLOWED_LOG_LEVELS)}, got {self.log_level!r}.")
        if not self.environment.strip():
            raise ConfigurationError("HAMSAFAR_ENV must not be empty.")
        if self.database_url and any(ch.isspace() for ch in self.database_url):
            raise ConfigurationError("DATABASE_URL contains whitespace; check the environment configuration.")
        if self.environment == "production" and not self.database_configured:
            raise ConfigurationError(
                "DATABASE_URL is required when HAMSAFAR_ENV=production "
                "(real PostgreSQL endpoint/credentials are deployment configuration, F.12/B-01)."
            )


# Documented contract: variables a deployment must provide (values never here).
REQUIRED_ENVIRONMENT_VARIABLES = {
    "DATABASE_URL": "PostgreSQL SQLAlchemy URL (driver TBD with B-01, e.g. postgresql+asyncpg://...).",
    "HAMSAFAR_ENV": "local|production (production requires DATABASE_URL).",
    "LOG_LEVEL": "DEBUG|INFO|WARNING|ERROR|CRITICAL.",
}
