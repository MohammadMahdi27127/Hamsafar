"""Storage provider abstractions (Phase 4)."""
from app.providers.storage.base import (
    ObjectMeta,
    UploadResult,
    DownloadResult,
    ProviderError,
    ProviderTimeoutError,
    ProviderUnavailableError,
    ProviderProtocolError,
    ProviderNotConfiguredError,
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
    "StorageProvider",
    "MinIOProvider",
    "FakeStorageProvider",
]


def get_storage_provider(settings) -> StorageProvider:
    """Build a provider instance from the project Settings.

    If storage is fully configured (bucket, endpoint etc. set and the
    environment is not production), returns a real MinIOProvider.  If the
    environment is a development / local / test environment and no real
    configuration is present, returns a FakeStorageProvider so that unrelated
    functionality continues to work.  In any other case (including production
    without full configuration) raises ``ProviderNotConfiguredError`` so that
    the service fails fast rather than silently falling back to fake storage.
    """
    if settings is None:
        raise ProviderNotConfiguredError(
            "Storage settings are not configured."
        )
    if settings.storage_configured:
        return MinIOProvider(
            endpoint=settings.storage_s3_endpoint or "localhost:9000",
            region=settings.storage_s3_region or "us-east-1",
            bucket=settings.storage_s3_bucket,
            access_key=settings.storage_s3_access_key,
            secret_key=settings.storage_s3_secret_key,
            secure=bool(settings.storage_s3_secure),
        )
    # Development / local / test environments may operate without MinIO.
    if settings.environment in ("development", "local", "test"):
        return FakeStorageProvider()
    # Production without full configuration must not silently fall back.
    raise ProviderNotConfiguredError(
        "Storage is not configured for production. "
        "Set STORAGE_PROVIDER, STORAGE_S3_ENDPOINT, STORAGE_S3_REGION, "
        "and STORAGE_S3_BUCKET, or run in a development environment."
    )
