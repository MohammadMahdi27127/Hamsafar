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
    # ── OTP / phone authentication (Phase L-13) ──────────────────────────────
    # HMAC secret for OTP digest and phone fingerprint; must be a base64-encoded
    # 32-byte value. Required in production; in non-production environments an
    # ephemeral key is generated per process (OTP challenges do not survive restart).
    otp_hmac_secret: str | None = field(default_factory=lambda: _env("HAMSAFAR_OTP_HMAC_SECRET"), repr=False)
    otp_hmac_secret_ephemeral: bool = False
    otp_ttl_seconds: int = field(default_factory=lambda: int(_env("OTP_TTL_SECONDS", "120") or "120"))
    otp_max_attempts: int = field(default_factory=lambda: int(_env("OTP_MAX_ATTEMPTS", "5") or "5"))
    otp_resend_cooldown_seconds: int = field(
        default_factory=lambda: int(_env("OTP_RESEND_COOLDOWN_SECONDS", "60") or "60")
    )
    # ── OTP abuse-protection rate limits (Redis-backed in production) ────────
    # Keys store only keyed phone fingerprints / SHA-256 IP digests / the
    # opaque installation UUID — never raw phones or IPs.  Redis failures
    # fail CLOSED (503) because these are security controls.
    otp_rate_limit_phone_max: int = field(
        default_factory=lambda: int(_env("OTP_RATE_LIMIT_PHONE_MAX", "5") or "5")
    )
    otp_rate_limit_phone_window_seconds: int = field(
        default_factory=lambda: int(_env("OTP_RATE_LIMIT_PHONE_WINDOW_SECONDS", "600") or "600")
    )
    otp_rate_limit_ip_max: int = field(
        default_factory=lambda: int(_env("OTP_RATE_LIMIT_IP_MAX", "30") or "30")
    )
    otp_rate_limit_ip_window_seconds: int = field(
        default_factory=lambda: int(_env("OTP_RATE_LIMIT_IP_WINDOW_SECONDS", "600") or "600")
    )
    otp_rate_limit_install_max: int = field(
        default_factory=lambda: int(_env("OTP_RATE_LIMIT_INSTALL_MAX", "10") or "10")
    )
    otp_rate_limit_install_window_seconds: int = field(
        default_factory=lambda: int(_env("OTP_RATE_LIMIT_INSTALL_WINDOW_SECONDS", "600") or "600")
    )
    otp_rate_limit_verify_ip_max: int = field(
        default_factory=lambda: int(_env("OTP_RATE_LIMIT_VERIFY_IP_MAX", "60") or "60")
    )
    otp_rate_limit_verify_ip_window_seconds: int = field(
        default_factory=lambda: int(_env("OTP_RATE_LIMIT_VERIFY_IP_WINDOW_SECONDS", "600") or "600")
    )
    # ── Faraz SMS provider ───────────────────────────────────────────────────
    # All Faraz values are server-side only. Never commit, log, or send to Android.
    faraz_api_key: str | None = field(default=None, repr=False)
    faraz_originator: str | None = field(default_factory=lambda: _env("FARAZ_ORIGINATOR"))
    faraz_pattern_code: str | None = field(default_factory=lambda: _env("FARAZ_PATTERN_CODE"))
    faraz_base_url: str = field(
        default_factory=lambda: _env("FARAZ_BASE_URL", "https://api.iranpayamak.com") or "https://api.iranpayamak.com"
    )
    faraz_timeout_seconds: float = field(
        default_factory=lambda: float(_env("FARAZ_TIMEOUT_SECONDS", "15") or "15")
    )
    # SMS provider selector: "faraz" for production, "fake" for development/testing.
    sms_provider: str = field(
        default_factory=lambda: _env("SMS_PROVIDER", "fake") or "fake"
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
    # Legacy shared redirect. New deployments register separate exact-match
    # URIs per provider (Google requires the redirect_uri to match exactly),
    # so GOOGLE_CALENDAR_REDIRECT_URI / GOOGLE_GMAIL_REDIRECT_URI take
    # precedence when present; GOOGLE_REDIRECT_URI remains a fallback so
    # existing local/test configuration keeps working.
    google_redirect_uri: str | None = field(default_factory=lambda: _env("GOOGLE_REDIRECT_URI"))
    google_calendar_redirect_uri: str | None = field(
        default_factory=lambda: _env("GOOGLE_CALENDAR_REDIRECT_URI"))
    google_gmail_redirect_uri: str | None = field(
        default_factory=lambda: _env("GOOGLE_GMAIL_REDIRECT_URI"))
    # Where the backend returns the browser after a backend-owned OAuth
    # callback. May be an HTTPS App Link or the app's registered scheme; it
    # carries only a safe status + opaque correlation, never code/state.
    oauth_android_redirect_uri: str | None = field(
        default_factory=lambda: _env("HAMSAFAR_OAUTH_ANDROID_REDIRECT_URI"))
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
    storage_max_upload_bytes: int | None = field(
        default_factory=lambda: int(_env("STORAGE_MAX_UPLOAD_BYTES") or "104857600")
    )
    storage_signed_url_ttl_seconds: int | None = field(
        default_factory=lambda: int(_env("STORAGE_SIGNED_URL_TTL_SECONDS") or "3600")
    )
    storage_connect_timeout_seconds: int = field(
        default_factory=lambda: int(_env("STORAGE_CONNECT_TIMEOUT_SECONDS") or "10")
    )
    storage_read_timeout_seconds: int = field(
        default_factory=lambda: int(_env("STORAGE_READ_TIMEOUT_SECONDS") or "30")
    )
    # Phase 5 background infrastructure. Redis is the Celery broker/transport
    # only; PostgreSQL remains the durable source of truth for jobs and outbox.
    redis_url: str | None = field(default_factory=lambda: _env("REDIS_URL"))
    redis_health_timeout_seconds: float = field(
        default_factory=lambda: float(_env("HAMSAFAR_REDIS_HEALTH_TIMEOUT_SECONDS", "2") or "2")
    )
    operations_token: str | None = field(default=None, repr=False)
    worker_lease_seconds: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_WORKER_LEASE_SECONDS", "120") or "120")
    )
    worker_max_attempts: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_WORKER_MAX_ATTEMPTS", "5") or "5")
    )
    worker_retry_base_seconds: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_WORKER_RETRY_BASE_SECONDS", "30") or "30")
    )
    worker_retry_max_seconds: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_WORKER_RETRY_MAX_SECONDS", "1800") or "1800")
    )
    outbox_lease_seconds: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_OUTBOX_LEASE_SECONDS", "60") or "60")
    )
    outbox_max_attempts: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_OUTBOX_MAX_ATTEMPTS", "8") or "8")
    )
    outbox_retry_base_seconds: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_OUTBOX_RETRY_BASE_SECONDS", "10") or "10")
    )
    outbox_retry_max_seconds: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_OUTBOX_RETRY_MAX_SECONDS", "900") or "900")
    )
    outbox_batch_size: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_OUTBOX_BATCH_SIZE", "50") or "50")
    )
    scheduler_poll_seconds: float = field(
        default_factory=lambda: float(_env("HAMSAFAR_SCHEDULER_POLL_SECONDS", "5") or "5")
    )
    scheduler_lease_seconds: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_SCHEDULER_LEASE_SECONDS", "60") or "60")
    )
    scheduler_interval_seconds: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_SCHEDULER_INTERVAL_SECONDS", "1800") or "1800")
    )
    periodic_health_check_enabled: bool = field(
        default_factory=lambda: (_env("HAMSAFAR_PERIODIC_HEALTH_CHECK_ENABLED", "true") or "true").lower()
        in {"1", "true", "yes"}
    )
    # Search & Research Engine (Phase 7). No provider is selected by default;
    # the search capability fails closed until a real provider is configured.
    research_enabled: bool = field(
        default_factory=lambda: (_env("HAMSAFAR_RESEARCH_ENABLED", "true") or "true").lower()
        in {"1", "true", "yes"}
    )
    research_deep_enabled: bool = field(
        default_factory=lambda: (_env("HAMSAFAR_RESEARCH_DEEP_ENABLED", "false") or "false").lower()
        in {"1", "true", "yes"}
    )
    search_provider_enabled: bool = field(
        default_factory=lambda: (_env("SEARCH_PROVIDER_ENABLED", "false") or "false").lower()
        in {"1", "true", "yes"}
    )
    search_provider_name: str = field(
        default_factory=lambda: _env("SEARCH_PROVIDER_NAME", "configured") or "configured"
    )
    search_provider_base_url: str | None = field(default_factory=lambda: _env("SEARCH_PROVIDER_BASE_URL"))
    search_provider_api_key: str | None = field(default=None, repr=False)
    search_provider_auth_header: str = field(
        default_factory=lambda: _env("SEARCH_PROVIDER_AUTH_HEADER", "Authorization") or "Authorization"
    )
    search_provider_auth_scheme: str = field(
        default_factory=lambda: _env("SEARCH_PROVIDER_AUTH_SCHEME", "Bearer") or "Bearer"
    )
    search_provider_timeout_seconds: float = field(
        default_factory=lambda: float(_env("SEARCH_PROVIDER_TIMEOUT_SECONDS", "15") or "15")
    )
    search_provider_max_results: int = field(
        default_factory=lambda: int(_env("SEARCH_PROVIDER_MAX_RESULTS", "10") or "10")
    )
    research_max_steps: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_RESEARCH_MAX_STEPS", "8") or "8")
    )
    research_max_subqueries: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_RESEARCH_MAX_SUBQUERIES", "6") or "6")
    )
    research_max_sources: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_RESEARCH_MAX_SOURCES", "10") or "10")
    )
    research_max_fetches: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_RESEARCH_MAX_FETCHES", "12") or "12")
    )
    research_max_redirects: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_RESEARCH_MAX_REDIRECTS", "4") or "4")
    )
    research_max_response_bytes: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_RESEARCH_MAX_RESPONSE_BYTES", "1000000") or "1000000")
    )
    research_max_total_bytes: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_RESEARCH_MAX_TOTAL_BYTES", "8000000") or "8000000")
    )
    research_max_duration_seconds: float = field(
        default_factory=lambda: float(_env("HAMSAFAR_RESEARCH_MAX_DURATION_SECONDS", "90") or "90")
    )
    research_max_provider_calls: int = field(
        default_factory=lambda: int(_env("HAMSAFAR_RESEARCH_MAX_PROVIDER_CALLS", "12") or "12")
    )

    def __post_init__(self) -> None:
        # frozen dataclass: set via object.__setattr__ during construction only.
        if self.faraz_api_key is None:
            object.__setattr__(self, "faraz_api_key", _env("FARAZ_API_KEY"))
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
        if self.search_provider_api_key is None:
            object.__setattr__(self, "search_provider_api_key", _env("SEARCH_PROVIDER_API_KEY"))
        if self.operations_token is None:
            object.__setattr__(self, "operations_token", _env("HAMSAFAR_OPERATIONS_TOKEN"))
        if self.auth_signing_key is None and self.environment != "production":
            object.__setattr__(
                self,
                "auth_signing_key",
                base64.b64encode(secrets.token_bytes(32)).decode("ascii"),
            )
            object.__setattr__(self, "auth_key_ephemeral", True)
        # Generate ephemeral OTP HMAC secret for non-production environments.
        if self.otp_hmac_secret is None and self.environment != "production":
            object.__setattr__(
                self,
                "otp_hmac_secret",
                base64.b64encode(secrets.token_bytes(32)).decode("ascii"),
            )
            object.__setattr__(self, "otp_hmac_secret_ephemeral", True)

    @property
    def otp_hmac_secret_bytes(self) -> bytes:
        if not self.otp_hmac_secret:
            raise ConfigurationError("HAMSAFAR_OTP_HMAC_SECRET is not configured.")
        try:
            raw = base64.b64decode(self.otp_hmac_secret, validate=True)
        except Exception as exc:  # noqa: BLE001
            raise ConfigurationError("HAMSAFAR_OTP_HMAC_SECRET must be base64.") from exc
        if len(raw) != 32:
            raise ConfigurationError("HAMSAFAR_OTP_HMAC_SECRET must decode to exactly 32 bytes.")
        return raw

    @property
    def faraz_configured(self) -> bool:
        return bool(self.faraz_api_key and self.faraz_originator and self.faraz_pattern_code)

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
    def google_client_id_malformed(self) -> bool:
        """True if GOOGLE_CLIENT_ID is set with disallowed characters.

        Does NOT strip or normalize the value; rejects angle brackets
        (e.g. ``<client-id>``), quotes, or any whitespace before sending
        a client_id to Google. Never exposes the raw value.
        """
        val = self.google_client_id
        if not val:
            return False
        return (
            any(ch.isspace() for ch in val)
            or "<" in val
            or ">" in val
            or '"' in val
            or "'" in val
        )

    @property
    def google_configured(self) -> bool:
        return bool(
            self.google_client_id
            and not self.google_client_id_malformed
            and self.google_client_secret
            and self._google_redirect()
        )

    @property
    def calendar_configured(self) -> bool:
        return bool(
            self.google_client_id
            and not self.google_client_id_malformed
            and self.google_client_secret
            and self.calendar_redirect_uri
        )

    @property
    def gmail_configured(self) -> bool:
        return bool(
            self.google_client_id
            and not self.google_client_id_malformed
            and self.google_client_secret
            and self.gmail_redirect_uri
        )

    @property
    def calendar_redirect_uri(self) -> str | None:
        """Provider-specific exact-match redirect; falls back to the shared value."""
        return self.google_calendar_redirect_uri or self.google_redirect_uri

    @property
    def gmail_redirect_uri(self) -> str | None:
        return self.google_gmail_redirect_uri or self.google_redirect_uri

    def _google_redirect(self) -> str | None:
        return (self.google_calendar_redirect_uri or self.google_gmail_redirect_uri
                or self.google_redirect_uri)

    def android_oauth_redirect_uri(self, *, provider: str, status: str,
                                   correlation: str | None = None) -> str:
        """Safe post-callback handoff back to the app.

        Carries only ``status``/``provider``/``correlation`` — never the
        authorization code or OAuth state. Defaults to the app's registered
        custom scheme when no HTTPS App Link is configured; the manifest
        registers this scheme as an OAuth return intent filter.
        """
        from urllib.parse import urlencode

        base = self.oauth_android_redirect_uri or "hamsafar://oauth/callback"
        params = {"status": status, "provider": provider}
        if correlation:
            params["correlation"] = correlation
        sep = "&" if "?" in base else "?"
        return f"{base}{sep}{urlencode(params)}"

    @property
    def token_crypto_configured(self) -> bool:
        return bool(self.token_kek)

    @property
    def storage_configured(self) -> bool:
        return bool(self.storage_provider and self.storage_s3_bucket and
                    self.storage_s3_endpoint and self.storage_s3_region)

    @property
    def redis_configured(self) -> bool:
        return bool(self.redis_url)

    def _validate_worker_settings(self) -> None:
        if self.redis_url and any(ch.isspace() for ch in self.redis_url):
            raise ConfigurationError("REDIS_URL contains whitespace; check the environment configuration.")
        if not str(self.redis_url or "").lower().startswith(("redis://", "rediss://", "unix://")):
            if self.redis_url:
                raise ConfigurationError("REDIS_URL must use redis://, rediss://, or unix://.")
        positive = {
            "HAMSAFAR_REDIS_HEALTH_TIMEOUT_SECONDS": self.redis_health_timeout_seconds,
            "HAMSAFAR_SCHEDULER_POLL_SECONDS": self.scheduler_poll_seconds,
        }
        for name, value in positive.items():
            if value <= 0:
                raise ConfigurationError(f"{name} must be positive.")
        integer_positive = {
            "HAMSAFAR_WORKER_LEASE_SECONDS": self.worker_lease_seconds,
            "HAMSAFAR_WORKER_MAX_ATTEMPTS": self.worker_max_attempts,
            "HAMSAFAR_WORKER_RETRY_BASE_SECONDS": self.worker_retry_base_seconds,
            "HAMSAFAR_WORKER_RETRY_MAX_SECONDS": self.worker_retry_max_seconds,
            "HAMSAFAR_OUTBOX_LEASE_SECONDS": self.outbox_lease_seconds,
            "HAMSAFAR_OUTBOX_MAX_ATTEMPTS": self.outbox_max_attempts,
            "HAMSAFAR_OUTBOX_RETRY_BASE_SECONDS": self.outbox_retry_base_seconds,
            "HAMSAFAR_OUTBOX_RETRY_MAX_SECONDS": self.outbox_retry_max_seconds,
            "HAMSAFAR_OUTBOX_BATCH_SIZE": self.outbox_batch_size,
            "HAMSAFAR_SCHEDULER_LEASE_SECONDS": self.scheduler_lease_seconds,
            "HAMSAFAR_SCHEDULER_INTERVAL_SECONDS": self.scheduler_interval_seconds,
        }
        for name, value in integer_positive.items():
            if value <= 0:
                raise ConfigurationError(f"{name} must be a positive integer.")
        if self.worker_retry_max_seconds < self.worker_retry_base_seconds:
            raise ConfigurationError("HAMSAFAR_WORKER_RETRY_MAX_SECONDS must be >= HAMSAFAR_WORKER_RETRY_BASE_SECONDS.")
        if self.outbox_retry_max_seconds < self.outbox_retry_base_seconds:
            raise ConfigurationError("HAMSAFAR_OUTBOX_RETRY_MAX_SECONDS must be >= HAMSAFAR_OUTBOX_RETRY_BASE_SECONDS.")

    def validate_for_worker_startup(self) -> None:
        self.validate_for_startup()
        if not self.database_configured:
            raise ConfigurationError("DATABASE_URL is required for worker/scheduler processes.")
        if not self.redis_configured:
            raise ConfigurationError("REDIS_URL is required for worker/scheduler processes (Celery broker).")
        self._validate_worker_settings()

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
        if self.environment == "production" and not self.otp_hmac_secret:
            raise ConfigurationError(
                "HAMSAFAR_OTP_HMAC_SECRET is required when HAMSAFAR_ENV=production "
                "(base64 of exactly 32 bytes; see backend/.env.example)."
            )
        if self.environment == "production" and self.sms_provider == "fake":
            raise ConfigurationError(
                "SMS_PROVIDER=fake is not allowed in production. "
                "Set SMS_PROVIDER=faraz and configure FARAZ_* environment variables."
            )
        if self.sms_provider == "faraz" and not self.faraz_configured:
            raise ConfigurationError(
                "SMS_PROVIDER=faraz requires FARAZ_API_KEY, FARAZ_ORIGINATOR, and FARAZ_PATTERN_CODE."
            )
        # OTP rate limits are security controls backed by Redis window
        # counters; production must fail closed, so REDIS_URL is mandatory.
        if self.environment == "production" and not self.redis_configured:
            raise ConfigurationError(
                "REDIS_URL is required when HAMSAFAR_ENV=production "
                "(OTP rate limiting fails closed without Redis; see backend/.env.example)."
            )
        rate_limit_positive = {
            "OTP_RATE_LIMIT_PHONE_MAX": self.otp_rate_limit_phone_max,
            "OTP_RATE_LIMIT_PHONE_WINDOW_SECONDS": self.otp_rate_limit_phone_window_seconds,
            "OTP_RATE_LIMIT_IP_MAX": self.otp_rate_limit_ip_max,
            "OTP_RATE_LIMIT_IP_WINDOW_SECONDS": self.otp_rate_limit_ip_window_seconds,
            "OTP_RATE_LIMIT_INSTALL_MAX": self.otp_rate_limit_install_max,
            "OTP_RATE_LIMIT_INSTALL_WINDOW_SECONDS": self.otp_rate_limit_install_window_seconds,
            "OTP_RATE_LIMIT_VERIFY_IP_MAX": self.otp_rate_limit_verify_ip_max,
            "OTP_RATE_LIMIT_VERIFY_IP_WINDOW_SECONDS": self.otp_rate_limit_verify_ip_window_seconds,
            "OTP_TTL_SECONDS": self.otp_ttl_seconds,
            "OTP_MAX_ATTEMPTS": self.otp_max_attempts,
            "OTP_RESEND_COOLDOWN_SECONDS": self.otp_resend_cooldown_seconds,
        }
        for name, value in rate_limit_positive.items():
            if value <= 0:
                raise ConfigurationError(f"{name} must be a positive integer.")

        if self.auth_signing_key:
            try:
                auth_raw = base64.b64decode(self.auth_signing_key, validate=True)
            except Exception as exc:  # noqa: BLE001 - config validation boundary
                raise ConfigurationError("HAMSAFAR_AUTH_SIGNING_KEY must be base64.") from exc
            if len(auth_raw) != 32:
                raise ConfigurationError("HAMSAFAR_AUTH_SIGNING_KEY must decode to exactly 32 bytes.")
        if self.google_client_id_malformed:
            raise ConfigurationError(
                "GOOGLE_CLIENT_ID is malformed (must not contain angle brackets, quotes, or whitespace)."
            )
        if self.environment == "production" and self.google_configured and not self.token_kek:
            raise ConfigurationError(
                "HAMSAFAR_TOKEN_KEK is required when Google Calendar/Gmail is configured in production."
            )
        if self.search_provider_enabled:
            if not self.search_provider_base_url:
                raise ConfigurationError(
                    "SEARCH_PROVIDER_BASE_URL is required when SEARCH_PROVIDER_ENABLED=true."
                )
            if not self.search_provider_base_url.lower().startswith("https://"):
                raise ConfigurationError("SEARCH_PROVIDER_BASE_URL must use https://.")
            if self.search_provider_timeout_seconds <= 0 or self.search_provider_max_results <= 0:
                raise ConfigurationError("SEARCH_PROVIDER timeout and max results must be positive.")
        research_limits = {
            "HAMSAFAR_RESEARCH_MAX_STEPS": self.research_max_steps,
            "HAMSAFAR_RESEARCH_MAX_SUBQUERIES": self.research_max_subqueries,
            "HAMSAFAR_RESEARCH_MAX_SOURCES": self.research_max_sources,
            "HAMSAFAR_RESEARCH_MAX_FETCHES": self.research_max_fetches,
            "HAMSAFAR_RESEARCH_MAX_REDIRECTS": self.research_max_redirects,
            "HAMSAFAR_RESEARCH_MAX_RESPONSE_BYTES": self.research_max_response_bytes,
            "HAMSAFAR_RESEARCH_MAX_TOTAL_BYTES": self.research_max_total_bytes,
            "HAMSAFAR_RESEARCH_MAX_PROVIDER_CALLS": self.research_max_provider_calls,
        }
        for name, value in research_limits.items():
            if value <= 0:
                raise ConfigurationError(f"{name} must be a positive integer.")
        if self.research_max_duration_seconds <= 0:
            raise ConfigurationError("HAMSAFAR_RESEARCH_MAX_DURATION_SECONDS must be positive.")
        self._validate_worker_settings()


# Documented contract: variables a deployment must provide (values never here).
REQUIRED_ENVIRONMENT_VARIABLES = {
    "DATABASE_URL": "PostgreSQL SQLAlchemy URL (driver TBD with B-01, e.g. postgresql+asyncpg://...).",
    "HAMSAFAR_ENV": "local|production (production requires DATABASE_URL).",
    "LOG_LEVEL": "DEBUG|INFO|WARNING|ERROR|CRITICAL.",
    "AI_BASE_URL": "Arvan Chat Completions base URL (server env only; confirmed https://api.arvancloudai.ir/v1).",
    "AI_MODEL": "Arvan model identifier for the configured DeepSeek V4.1 model (server env only; set exact slug from Arvan dashboard).",
    "AI_API_KEY": "SECRET: Arvan API key, server environment only — never commit/log/Android.",
    "AI_TIMEOUT_SECONDS": "Provider request timeout, minimum 60 (default 60).",
    "AI_MAX_RETRIES": "Bounded retries for 429/5xx/network failures (default 2).",
    "AI_NATIVE_TOOL_CALLING_ENABLED": "false until Arvan tool calling is verified (default false).",
    "GOOGLE_CLIENT_ID": "Google OAuth 2.0 client ID shared by Calendar and Gmail (server env only).",
    "GOOGLE_CLIENT_SECRET": "SECRET: Google OAuth 2.0 client secret (server env only).",
    "GOOGLE_CALENDAR_REDIRECT_URI": "Exact-match HTTPS backend callback URI for Google Calendar OAuth.",
    "GOOGLE_GMAIL_REDIRECT_URI": "Exact-match HTTPS backend callback URI for Gmail OAuth.",
    "HAMSAFAR_OAUTH_ANDROID_REDIRECT_URI": "App Link or custom scheme return URI carrying only status/provider/correlation.",
    "HAMSAFAR_TOKEN_KEK": "SECRET: base64 of exactly 32 bytes for AES-256-GCM envelope encryption of OAuth tokens.",
    "HAMSAFAR_TOKEN_KEK_VERSION": "Version label stored alongside encrypted OAuth tokens (default v1).",
    "HAMSAFAR_AUTH_SIGNING_KEY": "SECRET: base64 32-byte HMAC key for access tokens (required in production; provisional B-12).",
    "HAMSAFAR_ACCESS_TOKEN_TTL_SECONDS": "Provisional access token lifetime (default 900; final value TBD-B12).",
    "HAMSAFAR_SESSION_TTL_SECONDS": "Provisional session lifetime (default 2592000 / 30 days; final value TBD-B12).",
    "HAMSAFAR_DEV_AUTH_ENABLED": "Development-only session bootstrap; must be false/absent in production.",
    "HAMSAFAR_RESEARCH_ENABLED": "Enable the read-only Research capability (default true; fails closed without a provider).",
    "HAMSAFAR_RESEARCH_DEEP_ENABLED": "Feature flag for bounded Deep Research (default false).",
    "SEARCH_PROVIDER_ENABLED": "Enable live web search; default false (no provider selected yet).",
    "SEARCH_PROVIDER_BASE_URL": "HTTPS endpoint of the chosen JSON Search Provider API (required when enabled).",
    "SEARCH_PROVIDER_NAME": "Provider identifier for normalized results/usage (default configured).",
    "SEARCH_PROVIDER_API_KEY": "SECRET: server-side Search Provider API key, if required by the chosen provider.",
    "SEARCH_PROVIDER_AUTH_HEADER": "Header name for provider auth (default Authorization).",
    "SEARCH_PROVIDER_AUTH_SCHEME": "Auth scheme prefix, empty for raw key (default Bearer).",
    "SEARCH_PROVIDER_TIMEOUT_SECONDS": "Provider HTTP timeout (default 15).",
    "SEARCH_PROVIDER_MAX_RESULTS": "Maximum candidate results per provider call (default 10).",
    "HAMSAFAR_RESEARCH_MAX_STEPS": "Maximum research steps per job (default 8).",
    "HAMSAFAR_RESEARCH_MAX_SUBQUERIES": "Maximum subqueries per job (default 6).",
    "HAMSAFAR_RESEARCH_MAX_SOURCES": "Maximum distinct sources per job (default 10).",
    "HAMSAFAR_RESEARCH_MAX_FETCHES": "Maximum page fetches per job (default 12).",
    "HAMSAFAR_RESEARCH_MAX_REDIRECTS": "Maximum redirects per fetch (default 4).",
    "HAMSAFAR_RESEARCH_MAX_RESPONSE_BYTES": "Maximum bytes per fetched response (default 1000000).",
    "HAMSAFAR_RESEARCH_MAX_TOTAL_BYTES": "Maximum total response bytes per job (default 8000000).",
    "HAMSAFAR_RESEARCH_MAX_DURATION_SECONDS": "Maximum execution duration per job (default 90).",
    "HAMSAFAR_RESEARCH_MAX_PROVIDER_CALLS": "Maximum provider calls per job (default 12).",
}
