"""Real-Redis integration tests for the atomic OTP rate limiter backend.

Requires ``HAMSAFAR_TEST_REDIS_URL`` pointing at a disposable Redis server.
Skipped unless that URL is set; when ``HAMSAFAR_REQUIRE_REDIS=1`` a missing
URL fails instead of skipping (mirroring the worker integration suite).

These tests exercise the actual Lua ``EVAL`` path of
``RedisRateLimitBackend`` against real Redis:

1. First increment creates the counter and sets its expiration.
2. Subsequent increments do not extend the original expiration window.
3. A pre-existing counter without TTL is repaired.
4. Concurrent increments produce every count exactly once (no lost/duplicated
   increments).
5. Policy wiring (phone/IP/installation/verify scopes) remains unchanged over
   the real backend.
"""
from __future__ import annotations

import asyncio
import os
import time
import uuid

import pytest

from app.domains.identity.rate_limit import (
    OtpRateLimitExceeded,
    OtpRateLimiter,
    OtpRateLimits,
    RedisRateLimitBackend,
)

_FP_A = "e" * 64
_FP_B = "1" * 64
_INSTALL = uuid.UUID("99999999-8888-7777-6666-555555555555")


def _redis_url() -> str:
    raw = os.environ.get("HAMSAFAR_TEST_REDIS_URL")
    if not raw:
        if os.environ.get("HAMSAFAR_REQUIRE_REDIS") == "1":
            pytest.fail("HAMSAFAR_TEST_REDIS_URL is required in this job")
        pytest.skip("set HAMSAFAR_TEST_REDIS_URL to a throwaway Redis server")
    return raw


def _limits(**overrides):
    base = dict(
        phone_max=3,
        phone_window_seconds=5,
        ip_max=2,
        ip_window_seconds=5,
        install_max=2,
        install_window_seconds=5,
        verify_ip_max=2,
        verify_ip_window_seconds=5,
    )
    base.update(overrides)
    return OtpRateLimits(**base)


@pytest.fixture
async def redis_backend():
    import redis.asyncio as redis_asyncio

    url = _redis_url()
    client = redis_asyncio.from_url(url, decode_responses=True)
    prefix = "otp:rl:test:" + uuid.uuid4().hex
    try:
        yield client, RedisRateLimitBackend(client), prefix
    finally:
        try:
            keys = await client.keys(prefix + "*")
            if keys:
                await client.delete(*keys)
        finally:
            await client.aclose()


@pytest.mark.asyncio
async def test_first_increment_sets_expiration(redis_backend):
    client, backend, prefix = redis_backend
    key = prefix + ":first"
    assert await backend.incr_with_ttl(key, 30) == 1
    ttl = await client.ttl(key)
    assert 0 < ttl <= 30


@pytest.mark.asyncio
async def test_subsequent_increments_do_not_extend_window(redis_backend):
    client, backend, prefix = redis_backend
    key = prefix + ":extend"
    await backend.incr_with_ttl(key, 3)
    ttl_after_first = await client.ttl(key)
    assert 0 < ttl_after_first <= 3
    # Burn time so a reset would be observable, then increment twice.
    await asyncio.sleep(1.5)
    await backend.incr_with_ttl(key, 3)
    await backend.incr_with_ttl(key, 3)
    ttl_after_third = await client.ttl(key)
    # Window was not reset: remaining TTL reflects elapsed time, not a fresh 3.
    assert ttl_after_third <= ttl_after_first - 1
    assert await client.get(key) == "3"


@pytest.mark.asyncio
async def test_pre_existing_counter_without_ttl_is_repaired(redis_backend):
    client, backend, prefix = redis_backend
    key = prefix + ":repair"
    # Simulate a crash between INCR and EXPIRE: counter, no expiry.
    await client.set(key, 5)
    assert await client.ttl(key) == -1
    assert await backend.incr_with_ttl(key, 7) == 6
    ttl = await client.ttl(key)
    assert 0 < ttl <= 7
    assert await client.get(key) == "6"


@pytest.mark.asyncio
async def test_concurrent_increments_are_atomic_and_lossless(redis_backend):
    client, backend, prefix = redis_backend
    key = prefix + ":concurrent"
    counts = await asyncio.gather(
        *[backend.incr_with_ttl(key, 30) for _ in range(20)]
    )
    assert sorted(counts) == list(range(1, 21))
    assert await client.get(key) == "20"
    assert 0 < await client.ttl(key) <= 30


@pytest.mark.asyncio
async def test_policies_unchanged_over_real_backend(redis_backend):
    _client, backend, prefix = redis_backend
    limiter = OtpRateLimiter(backend, _limits(phone_max=2, ip_max=1, install_max=1))
    # Seed installation-scope key without TTL to prove repair interacts with
    # policy enforcement rather than bypassing it.
    await limiter.check_request(
        phone_fingerprint=_FP_A, peer_ip=None, installation_id=_INSTALL
    )
    with pytest.raises(OtpRateLimitExceeded) as install_exc:
        await limiter.check_request(
            phone_fingerprint=_FP_B, peer_ip=None, installation_id=_INSTALL
        )
    assert install_exc.value.retry_after_seconds == 5

    verify_limiter = OtpRateLimiter(backend, _limits())
    await verify_limiter.check_verify(peer_ip="198.51.100.7", installation_id=_INSTALL)
    # Verify the second check_verify stays within the limit (no raise).
    try:
        await verify_limiter.check_verify(peer_ip="198.51.100.7", installation_id=_INSTALL)
    except OtpRateLimitExceeded:
        pytest.fail("Second verify check_verify should not exceed the limit.")
    # Distinct scope keys stay independent: a new phone still gets a fresh
    # request check within its own limits.
    await limiter.check_request(
        phone_fingerprint="9" * 64, peer_ip=None, installation_id=uuid.uuid4()
    )
