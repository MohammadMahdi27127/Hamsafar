"""Storage provider abstractions (Phase 4)."""
from __future__ import annotations

from app.providers.storage.base import (
    ObjectMeta,
    UploadResult,
    DownloadResult,
    ProviderError,
    ProviderTimeoutError,
    ProviderUnavailableError,
    ProviderProtocolError,
    ProviderNotConfiguredError,
    ProviderNotFoundError,
    StorageProvider,
)
from app.providers.storage.minio_adapter import MinIOProvider
from app.providers.storage.fake import FakeStorageProvider

__all__ = [
    "ObjectMeta",
    "UploadResult",
    "DownloadResult",
    "ProviderError",
    "ProviderTimeoutError",
    "ProviderUnavailableError",
    "ProviderProtocolError",
    "ProviderNotConfiguredError",
    "ProviderNotFoundError",
    "StorageProvider",
    "MinIOProvider",
    "FakeStorageProvider",
    "get_storage_provider",
]

_SUPPORTED_PROVIDERS = {"minio"}
_FAKE_PROVIDER = "fake"


def _any_storage_setting(settings) -> bool:
    return any(bool(value) for value in (
        settings.storage_provider,
        settings.storage_s3_endpoint,
        settings.storage_s3_region,
        settings.storage_s3_bucket,
        settings.storage_s3_access_key,
        settings.storage_s3_secret_key,
    ))


def get_storage_provider(settings) -> StorageProvider:
    """Build and validate a provider instance from Settings.

    - ``minio`` requires provider, endpoint, region and bucket together.
    - Partial configuration is rejected explicitly in every environment.
    - Fake storage is allowed only when explicitly selected or when no storage
      configuration exists at all in development/local/test environments.
    - Production never falls back to FakeStorageProvider.
    """
    if settings is None:
        raise ProviderNotConfiguredError("Storage settings are not configured.")

    raw_provider = (settings.storage_provider or "").strip().lower()
    if raw_provider and raw_provider not in _SUPPORTED_PROVIDERS and raw_provider != _FAKE_PROVIDER:
        raise ProviderNotConfiguredError("Unsupported storage provider.")

    environment = str(getattr(settings, "environment", "") or "").strip().lower()
    if raw_provider == _FAKE_PROVIDER:
        if environment not in ("development", "local", "test"):
            raise ProviderNotConfiguredError("Fake storage provider is unavailable in this environment.")
        return FakeStorageProvider()

    missing = [
        name for name, value in (
            ("STORAGE_PROVIDER", raw_provider),
            ("STORAGE_S3_ENDPOINT", (settings.storage_s3_endpoint or "").strip()),
            ("STORAGE_S3_REGION", (settings.storage_s3_region or "").strip()),
            ("STORAGE_S3_BUCKET", (settings.storage_s3_bucket or "").strip()),
        ) if not value
    ]
    if raw_provider in _SUPPORTED_PROVIDERS:
        if missing:
            raise ProviderNotConfiguredError(
                "Storage provider configuration is incomplete: " + ", ".join(missing) + "."
            )
        try:
            return MinIOProvider(
                endpoint=(settings.storage_s3_endpoint or "").strip(),
                region=(settings.storage_s3_region or "").strip(),
                bucket=(settings.storage_s3_bucket or "").strip(),
                access_key=settings.storage_s3_access_key,
                secret_key=settings.storage_s3_secret_key,
                secure=bool(settings.storage_s3_secure),
                connect_timeout_seconds=int(getattr(settings, "storage_connect_timeout_seconds", 10) or 10),
                read_timeout_seconds=int(getattr(settings, "storage_read_timeout_seconds", 30) or 30),
            )
        except ProviderError:
            raise
        except Exception as exc:  # noqa: BLE001 - normalize without leaking config
            raise ProviderNotConfiguredError(
                "Storage provider could not be initialized."
            ) from exc

    if _any_storage_setting(settings):
        raise ProviderNotConfiguredError(
            "Storage provider configuration is incomplete: STORAGE_PROVIDER is required."
        )
    if environment in ("development", "local", "test"):
        return FakeStorageProvider()
    raise ProviderNotConfiguredError(
        "Storage is not configured for this environment. "
        "Set STORAGE_PROVIDER=minio together with STORAGE_S3_ENDPOINT, "
        "STORAGE_S3_REGION and STORAGE_S3_BUCKET."
    )
