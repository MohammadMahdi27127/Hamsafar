"""Centralised environment configuration.

All values come from environment variables; no secret or production
endpoint is hard-coded or committed. Unresolved items (real PostgreSQL
endpoint, Arvan slug, Redis/MinIO endpoints, token policy) stay
BLOCKED/TBD in the architecture (F.12) and are simply absent here —
see backend/.env.example for the full variable list.

Fail-safe rule: a missing DATABASE_URL is a valid local state (health/live
works, readiness reports 503), but in a `production` environment startup
fails fast instead of serving traffic without a DB.
"""
import base64
import os
import secrets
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
    # Provisional identity policy (B-12 remains BLOCKED until threat
    # modeling): signed short-lived access tokens + opaque rotating refresh
    # tokens hashed at rest. The signing key is a base64 32-byte server
    # secret; in a production environment it is mandatory. Local/test
    # environments without it get an ephemeral per-process key (tokens do
    # not survive a restart).
    auth_signing_key: str | None = field(default_factory=lambda: _env("HAMSAFAR_AUTH_SIGNING_KEY"), repr=False)
    auth_key_ephemeral: bool = False
    access_token_ttl_seconds: int = field(default_factory=lambda: int(_env("HAMSAFAR_ACCESS_TOKEN_TTL_SECONDS", "900") or "900"))
    session_ttl_seconds: int = field(default_factory=lambda: int(_env("HAMSAFAR_SESSION_TTL_SECONDS", "2592000") or "2592000"))
    # Development-only session bootstrap; refused when HAMSAFAR_ENV=production.
    dev_auth_enabled: bool = field(
        default_factory=lambda: (_env("HAMSAFAR_DEV_AUTH_ENABLED", "false") or "false").lower() in {"1", "true", "yes"}
    )
    # AI provider (Arvan Cloud AI, OpenAI-compatible Chat Completions).
    # Values come only from the server environment (AI_BASE_URL / AI_API_KEY /
    # AI_MODEL per architecture §6); the key stays server-side only and is
    # excluded from reprs — never log it, never send it to clients/Android.
    ai_base_url: str | None = field(default_factory=lambda: _env("AI_BASE_URL"))
    ai_model: str | None = field(default_factory=lambda: _env("AI_MODEL"))
    ai_api_key: str | None = field(default=None, repr=False)
    ai_timeout_seconds: float = field(default_factory=lambda: float(_env("AI_TIMEOUT_SECONDS", "60") or "60"))
    ai_max_retries: int = field(default_factory=lambda: int(_env("AI_MAX_RETRIES", "2") or "2"))
    ai_native_tool_calling_enabled: bool = field(
        default_factory=lambda: (_env("AI_NATIVE_TOOL_CALLING_ENABLED", "false") or "false").lower() in {"1", "true", "yes"}
    )
    # Google Calendar OAuth (Phase 6, B-06). Server environment ONLY.
    # No credential/client-id ships in the repo; absent values make the
    # calendar endpoints fail closed with 503 (never a fake connection).
    # The redirect URI is exact-match configuration owned by the OAuth
    # project (B-06) — never invented here.
    google_client_id: str | None = field(default_factory=lambda: _env("GOOGLE_CLIENT_ID"))
    google_client_secret: str | None = field(default=None, repr=False)
    google_redirect_uri: str | None = field(default_factory=lambda: _env("GOOGLE_REDIRECT_URI"))
    # Token envelope-encryption KEK: base64 of exactly 32 bytes, server env
    # only. token_key_version labels the KEK generation stored per row.
    token_kek: str | None = field(default=None, repr=False)
    token_kek_version: str = field(default_factory=lambda: _env("HAMSAFAR_TOKEN_KEK_VERSION", "v1") or "v1")
    # Storage provider (Phase 4, C-11). Server environment ONLY; credentials
    # never ship to clients/Android.
    storage_provider: str | None = field(default_factory=lambda: _env("STORAGE_PROVIDER"))
    storage_s3_endpoint: str | None = field(default_factory=lambda: _env("STORAGE_S3_ENDPOINT"))
    storage_s3_region: str | None = field(default_factory=lambda: _env("STORAGE_S3_REGION"))
    storage_s3_bucket: str | None = field(default_factory=lambda: _env("STORAGE_S3_BUCKET"))
    storage_s3_access_key: str | None = field(default=None, repr=False)
    storage_s3_secret_key: str | None = field(default=None, repr=False)
    storage_s3_secure: bool = field(default_factory=lambda: (_env("STORAGE_S3_SECURE", "true") or "true").lower() in {"1", "true", "yes"})
    storage_max_upload_bytes: int | None = field(default_factory=lambda: int(_env("STORAGE_MAX_UPLOAD_BYTES") or "0") if (_env("STORAGE_MAX_UPLOAD_BYTES") or "").isdigit() else None)
    storage_signed_url_ttl_seconds: int | None = field(default_factory=lambda: int(_env("STORAGE_SIGNED_URL_TTL_SECONDS") or "3600") if (_env("STORAGE_SIGNED_URL_TTL_SECONDS") or "").isdigit() else None)

    def __post_init__(self) -> None:
        # frozen dataclass: set via object.__setattr__ during construction only.
        if self.ai_api_key is None:
            object.__setattr__(self, "ai_api_key", _env("AI_API_KEY"))
        if self.google_client_secret is None:
            object.__setattr__(self, "google_client_secret", _env("GOOGLE_CLIENT_SECRET"))
        if self.token_kek is None:
            object.__setattr__(self, "token_kek", _env("HAMSAFAR_TOKEN_KEK"))
        if self.storage_s3_access_key is None:
            object.__setattr__(self, "storage_s3_access_key", _env("STORAGE_S3_ACCESS_KEY"))
        if self.storage_s3_secret_key is None:
            object.__setattr__(self, "storage_s3_secret_key", _env("STORAGE_S3_SECRET_KEY"))
        if self.auth_signing_key is None and self.environment != "production":
            object.__setattr__(
                self,
                "auth_signing_key",
                base64.b64encode(secrets.token_bytes(32)).decode("ascii"),
            )
            object.__setattr__(self, "auth_key_ephemeral", True)

    @property
    def database_configured(self) -> bool:
        return bool(self.database_url)

    @property
    def auth_configured(self) -> bool:
        return bool(self.auth_signing_key)

    @property
    def auth_signing_key_bytes(self) -> bytes:
        if not self.auth_signing_key:
            raise ConfigurationError("HAMSAFAR_AUTH_SIGNING_KEY is not configured.")
        try:
            raw = base64.b64decode(self.auth_signing_key, validate=True)
        except Exception as exc:  # noqa: BLE001 - config validation boundary
            raise ConfigurationError("HAMSAFAR_AUTH_SIGNING_KEY must be base64.") from exc
        if len(raw) != 32:
            raise ConfigurationError("HAMSAFAR_AUTH_SIGNING_KEY must decode to exactly 32 bytes.")
        return raw

    @property
    def ai_configured(self) -> bool:
        return bool(self.ai_base_url and self.ai_model and self.ai_api_key)

    @property
    def google_configured(self) -> bool:
        return bool(self.google_client_id and self.google_client_secret and self.google_redirect_uri)

    @property
    def token_crypto_configured(self) -> bool:
        return bool(self.token_kek)

    @property
    def storage_configured(self) -> bool:
        return bool(self.storage_provider and self.storage_s3_bucket and
                    self.storage_s3_endpoint and self.storage_s3_region)

    @property
    def token_crypto_configured(self) -> bool:
        return bool(self.token_kek)

    @property
    def storage_configured(self) -> bool:
        return bool(self.storage_provider and self.storage_s3_bucket and
                    self.storage_s3_endpoint and self.storage_s3_region)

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
        ai_parts = {
            "AI_BASE_URL": self.ai_base_url,
            "AI_MODEL": self.ai_model,
            "AI_API_KEY": self.ai_api_key,
        }
        configured_ai = [name for name, value in ai_parts.items() if value]
        if configured_ai and len(configured_ai) != len(ai_parts):
            missing = [name for name in ai_parts if name not in configured_ai]
            raise ConfigurationError(
                "Incomplete AI provider configuration: "
                + ", ".join(missing)
                + " must be set together with the other AI_* variables."
            )
        if self.ai_timeout_seconds < 60:
            raise ConfigurationError("AI_TIMEOUT_SECONDS must be at least 60.")
        if self.ai_max_retries < 0:
            raise ConfigurationError("AI_MAX_RETRIES must not be negative.")
        if self.ai_base_url and not self.ai_base_url.lower().startswith("https://"):
            raise ConfigurationError("AI_BASE_URL must use https://.")
        if self.token_kek:
            try:
                raw = base64.b64decode(self.token_kek, validate=True)
            except Exception as exc:  # noqa: BLE001 - config validation boundary
                raise ConfigurationError("HAMSAFAR_TOKEN_KEK must be base64.") from exc
            if len(raw) != 32:
                raise ConfigurationError("HAMSAFAR_TOKEN_KEK must decode to exactly 32 bytes.")
        if self.access_token_ttl_seconds <= 0 or self.session_ttl_seconds <= 0:
            raise ConfigurationError("Token/session TTLs must be positive integers.")
        if self.access_token_ttl_seconds >= self.session_ttl_seconds:
            raise ConfigurationError("Access token TTL must be shorter than the session TTL.")
        if self.environment == "production" and self.dev_auth_enabled:
            raise ConfigurationError(
                "HAMSAFAR_DEV_AUTH_ENABLED is forbidden when HAMSAFAR_ENV=production."
            )
        if self.environment == "production" and not self.auth_signing_key:
            raise ConfigurationError(
                "HAMSAFAR_AUTH_SIGNING_KEY is required when HAMSAFAR_ENV=production "
                "(base64 of exactly 32 bytes; see backend/.env.example)."
            )
        if self.auth_signing_key:
            try:
                auth_raw = base64.b64decode(self.auth_signing_key, validate=True)
            except Exception as exc:  # noqa: BLE001 - config validation boundary
                raise ConfigurationError("HAMSAFAR_AUTH_SIGNING_KEY must be base64.") from exc
            if len(auth_raw) != 32:
                raise ConfigurationError("HAMSAFAR_AUTH_SIGNING_KEY must decode to exactly 32 bytes.")
        if self.environment == "production" and self.google_configured and not self.token_kek:
            raise ConfigurationError(
                "HAMSAFAR_TOKEN_KEK is required when Google Calendar is configured in production."
            )


# Documented contract: variables a deployment must provide (values never here).
REQUIRED_ENVIRONMENT_VARIABLES = {
    "DATABASE_URL": "PostgreSQL SQLAlchemy URL (driver TBD with B-01, e.g. postgresql+asyncpg://...).",
    "HAMSAFAR_ENV": "local|production (production requires DATABASE_URL).",
    "LOG_LEVEL": "DEBUG|INFO|WARNING|ERROR|CRITICAL.",
    "AI_BASE_URL": "Arvan Chat Completions base URL (server env only; confirmed https://api.arvancloudai.ir/v1).",
    "AI_MODEL": "Arvan model identifier (server env only; confirmed Gemini-2.5-Flash).",
    "AI_API_KEY": "SECRET: Arvan API key, server environment only — never commit/log/Android.",
    "AI_TIMEOUT_SECONDS": "Provider request timeout, minimum 60 (default 60).",
    "AI_MAX_RETRIES": "Bounded retries for 429/5xx/network failures (default 2).",
    "AI_NATIVE_TOOL_CALLING_ENABLED": "false until Arvan tool calling is verified (default false).",
    "HAMSAFAR_AUTH_SIGNING_KEY": "SECRET: base64 32-byte HMAC key for access tokens (required in production; provisional B-12).",
    "HAMSAFAR_ACCESS_TOKEN_TTL_SECONDS": "Provisional access token lifetime (default 900; final value TBD-B12).",
    "HAMSAFAR_SESSION_TTL_SECONDS": "Provisional session lifetime (default 2592000 / 30 days; final value TBD-B12).",
    "HAMSAFAR_DEV_AUTH_ENABLED": "Development-only session bootstrap; must be false/absent in production.",
}
