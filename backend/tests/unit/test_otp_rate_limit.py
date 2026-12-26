"""Unit tests for OTP abuse-protection rate limiting.

Covers:
- In-memory backend window counting (allow → deny → window reset).
- Redis backend INCR/EXPIRE contract (fake client) and fail-closed errors.
- OtpRateLimiter scopes: per-phone, per-IP, per-installation, verify-side.
- Key hygiene: raw phone numbers and raw IPs never appear in keys.
- Concurrent increments cannot slip under the limit.
"""
from __future__ import annotations

import asyncio
import uuid

import pytest

from app.domains.identity.rate_limit import (
    InMemoryRateLimitBackend,
    OtpRateLimitExceeded,
    OtpRateLimiter,
    OtpRateLimits,
    RateLimitBackendError,
    RedisRateLimitBackend,
)

_FP_A = "f" * 64
_FP_B = "0" * 64
_INSTALL = uuid.UUID("11111111-2222-3333-4444-555555555555")


def _limits(**overrides):
    base = dict(
        phone_max=3,
        phone_window_seconds=60,
        ip_max=3,
        ip_window_seconds=60,
        install_max=3,
        install_window_seconds=60,
        verify_ip_max=3,
        verify_ip_window_seconds=60,
    )
    base.update(overrides)
    return OtpRateLimits(**base)


class TestInMemoryBackend:
    @pytest.mark.asyncio
    async def test_counts_within_window_and_denies_over_limit(self):
        backend = InMemoryRateLimitBackend()
        assert await backend.incr_with_ttl("k", 60) == 1
        assert await backend.incr_with_ttl("k", 60) == 2
        assert await backend.incr_with_ttl("k", 60) == 3
        assert await backend.incr_with_ttl("k", 60) == 4  # caller compares to limit

    @pytest.mark.asyncio
    async def test_window_expiry_resets_counter(self):
        now = {"t": 0.0}
        backend = InMemoryRateLimitBackend(clock=lambda: now["t"])
        await backend.incr_with_ttl("k", 10)
        await backend.incr_with_ttl("k", 10)
        now["t"] += 11.0  # past the window
        assert await backend.incr_with_ttl("k", 10) == 1

    @pytest.mark.asyncio
    async def test_distinct_keys_are_independent(self):
        backend = InMemoryRateLimitBackend()
        await backend.incr_with_ttl("a", 60)
        assert await backend.incr_with_ttl("b", 60) == 1


class FakeRedisOK:
    def __init__(self):
        self.counts: dict[str, int] = {}
        self.ttls: dict[str, int] = {}
        self.calls: list[tuple] = []

    async def incr(self, key):
        self.calls.append(("incr", key))
        self.counts[key] = self.counts.get(key, 0) + 1
        return self.counts[key]

    async def expire(self, key, ttl):
        self.calls.append(("expire", key, ttl))
        self.ttls[key] = ttl
        return True


class FakeRedisBroken:
    async def incr(self, key):
        raise ConnectionError("redis down")

    async def expire(self, key, ttl):
        raise ConnectionError("redis down")


class TestRedisBackend:
    @pytest.mark.asyncio
    async def test_incr_sets_ttl_only_on_first_hit(self):
        client = FakeRedisOK()
        backend = RedisRateLimitBackend(client)
        assert await backend.incr_with_ttl("k", 42) == 1
        assert client.ttls["k"] == 42
        await backend.incr_with_ttl("k", 42)
        await backend.incr_with_ttl("k", 42)
        assert client.counts["k"] == 3
        # expire must have been called exactly once for the window start.
        expire_calls = [c for c in client.calls if c[0] == "expire"]
        assert len(expire_calls) == 1

    @pytest.mark.asyncio
    async def test_backend_failure_raises_and_never_permits(self):
        backend = RedisRateLimitBackend(FakeRedisBroken())
        with pytest.raises(RateLimitBackendError):
            await backend.incr_with_ttl("k", 60)


class TestOtpRateLimiter:
    def _limiter(self, backend, limits=None):
        return OtpRateLimiter(backend, limits or _limits())

    @pytest.mark.asyncio
    async def test_request_allows_until_phone_limit_then_denies(self):
        limiter = self._limiter(InMemoryRateLimitBackend())
        for _ in range(3):
            await limiter.check_request(
                phone_fingerprint=_FP_A, peer_ip="1.2.3.4", installation_id=_INSTALL
            )
        with pytest.raises(OtpRateLimitExceeded) as exc:
            await limiter.check_request(
                phone_fingerprint=_FP_A, peer_ip="1.2.3.4", installation_id=_INSTALL
            )
        assert exc.value.retry_after_seconds == 60

    @pytest.mark.asyncio
    async def test_per_ip_limit_trips_across_distinct_phones(self):
        limiter = self._limiter(InMemoryRateLimitBackend(), _limits(phone_max=100, ip_max=2))
        await limiter.check_request(
            phone_fingerprint=_FP_A, peer_ip="9.9.9.9", installation_id=_INSTALL
        )
        await limiter.check_request(
            phone_fingerprint=_FP_B, peer_ip="9.9.9.9", installation_id=_INSTALL
        )
        with pytest.raises(OtpRateLimitExceeded):
            await limiter.check_request(
                phone_fingerprint="ab" * 32, peer_ip="9.9.9.9", installation_id=_INSTALL
            )

    @pytest.mark.asyncio
    async def test_installation_limit_trips_across_distinct_phones_and_ips(self):
        limiter = self._limiter(
            InMemoryRateLimitBackend(), _limits(phone_max=100, ip_max=100, install_max=2)
        )
        await limiter.check_request(
            phone_fingerprint=_FP_A, peer_ip="1.1.1.1", installation_id=_INSTALL
        )
        await limiter.check_request(
            phone_fingerprint=_FP_B, peer_ip="2.2.2.2", installation_id=_INSTALL
        )
        with pytest.raises(OtpRateLimitExceeded):
            await limiter.check_request(
                phone_fingerprint="cd" * 32, peer_ip="3.3.3.3", installation_id=_INSTALL
            )

    @pytest.mark.asyncio
    async def test_verify_limit_is_independent_from_request_limits(self):
        limiter = self._limiter(InMemoryRateLimitBackend())
        for _ in range(3):
            await limiter.check_verify(peer_ip="5.5.5.5", installation_id=_INSTALL)
        with pytest.raises(OtpRateLimitExceeded):
            await limiter.check_verify(peer_ip="5.5.5.5", installation_id=_INSTALL)
        # Request-side controls are untouched by verify-side counters.
        await limiter.check_request(
            phone_fingerprint=_FP_A, peer_ip="5.5.5.5", installation_id=_INSTALL
        )

    @pytest.mark.asyncio
    async def test_missing_peer_ip_skips_ip_scope_without_bypassing_others(self):
        limiter = self._limiter(InMemoryRateLimitBackend(), _limits(phone_max=1, ip_max=1))
        await limiter.check_request(
            phone_fingerprint=_FP_A, peer_ip=None, installation_id=_INSTALL
        )
        with pytest.raises(OtpRateLimitExceeded):
            await limiter.check_request(
                phone_fingerprint=_FP_A, peer_ip=None, installation_id=_INSTALL
            )

    @pytest.mark.asyncio
    async def test_backend_failure_fails_closed_for_requests_and_verify(self):
        limiter = self._limiter(RedisRateLimitBackend(FakeRedisBroken()))
        with pytest.raises(RateLimitBackendError):
            await limiter.check_request(
                phone_fingerprint=_FP_A, peer_ip="1.2.3.4", installation_id=_INSTALL
            )
        with pytest.raises(RateLimitBackendError):
            await limiter.check_verify(peer_ip="1.2.3.4", installation_id=_INSTALL)

    @pytest.mark.asyncio
    async def test_keys_never_contain_raw_phone_or_ip(self):
        client = FakeRedisOK()
        limiter = self._limiter(RedisRateLimitBackend(client))
        raw_ip = "203.0.113.77"
        await limiter.check_request(
            phone_fingerprint=_FP_A, peer_ip=raw_ip, installation_id=_INSTALL
        )
        await limiter.check_verify(peer_ip=raw_ip, installation_id=_INSTALL)
        keys = [c[1] for c in client.calls]
        assert keys, "expected backend activity"
        for key in keys:
            assert raw_ip not in key
            assert "0912" not in key
        assert all(key.startswith("otp:rl:") for key in keys)

    @pytest.mark.asyncio
    async def test_concurrent_requests_cannot_slip_under_limit(self):
        limiter = self._limiter(InMemoryRateLimitBackend(), _limits(phone_max=5, install_max=5))
        tasks = [
            limiter.check_request(
                phone_fingerprint=_FP_A, peer_ip=None, installation_id=_INSTALL
            )
            for _ in range(20)
        ]
        results = await asyncio.gather(*tasks, return_exceptions=True)
        exceeded = [r for r in results if isinstance(r, OtpRateLimitExceeded)]
        allowed = [r for r in results if r is None]
        assert len(allowed) == 5
        assert len(exceeded) == 15
