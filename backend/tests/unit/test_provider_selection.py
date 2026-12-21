"""Smoke tests for Phase 4 storage provider selection and service wiring."""
import pytest

from app.core.config import Settings
from app.providers.storage import (
    get_storage_provider,
    ProviderNotConfiguredError,
)
from app.providers.storage.fake import FakeStorageProvider


def test_provider_requires_configured_settings():
    """In a production-like environment with no storage config,
    ProviderNotConfiguredError must be raised (no silent fake fallback)."""
    settings = Settings(
        environment="production",
        database_url="sqlite+aiosqlite:///:memory:",
        auth_signing_key="k" * 32,
        dev_auth_enabled=False,
    )
    with pytest.raises(ProviderNotConfiguredError):
        get_storage_provider(settings)


def test_provider_allows_fake_in_local():
    """In a local/dev environment without storage config, FakeStorageProvider is acceptable."""
    settings = Settings(
        environment="local",
        database_url="sqlite+aiosqlite:///:memory:",
        auth_signing_key="k" * 32,
        dev_auth_enabled=False,
    )
    provider = get_storage_provider(settings)
    assert isinstance(provider, FakeStorageProvider)


def test_provider_allows_fake_in_dev():
    """Development environment returns FakeStorageProvider when storage not configured."""
    settings = Settings(
        environment="development",
        database_url="sqlite+aiosqlite:///:memory:",
        auth_signing_key="k" * 32,
        dev_auth_enabled=False,
    )
    provider = get_storage_provider(settings)
    assert isinstance(provider, FakeStorageProvider)


def test_provider_allows_fake_in_test():
    """Test environment returns FakeStorageProvider when storage not configured."""
    settings = Settings(
        environment="test",
        database_url="sqlite+aiosqlite:///:memory:",
        auth_signing_key="k" * 32,
        dev_auth_enabled=False,
    )
    provider = get_storage_provider(settings)
    assert isinstance(provider, FakeStorageProvider)
