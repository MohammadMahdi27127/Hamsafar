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


def get_storage_provider(settings) -> StorageProvider | None:
    """Build a provider instance from the project Settings.

    If storage is fully configured (bucket, endpoint etc.), returns a real
    MinIOProvider. If only optional bits are present (or none), returns a
    FakeStorageProvider so that unrelated functionality continues to work
    without breaking. Returns None when provider cannot be determined.
    """
    if settings and getattr(settings, "storage_configured", False):
        return MinIOProvider(
            endpoint=settings.storage_s3_endpoint or "localhost:9000",
            region=settings.storage_s3_region or "us-east-1",
            bucket=settings.storage_s3_bucket,
            access_key=settings.storage_s3_access_key,
            secret_key=settings.storage_s3_secret_key,
            secure=bool(settings.storage_s3_secure),
        )
    # Fallback to fake for development / test paths that don't have MinIO.
    return FakeStorageProvider()