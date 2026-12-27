"""Unit tests for OTP abuse-protection rate limiting.

Covers:
- In-memory backend window counting (allow → deny → window reset).
- Redis backend atomic Lua semantics (fake eval client): first-hit expiry,
  no window extension on subsequent increments, TTL repair for pre-existing
  keys without expiry, unique counts under concurrency, and fail-closed
  errors.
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
    """Deterministic Lua-eval simulator matching the backend script contract.

    Implements exactly the semantics of ``RedisRateLimitBackend._LUA_INCR_WITH_TTL``
    so unit tests verify the atomic increment/TTL/repair behavior without a
    live Redis server:
    - INCR (or a seeded pre-existing value) atomically increments.
    - EXPIRE runs only when ``count == 1`` or TTL is missing/negative,
      repairing pre-existing keys that lack expiry.
    - Ordinary subsequent increments never touch the TTL.
    """

    def __init__(self):
        self.counts: dict[str, int] = {}
        self.ttls: dict[str, float | None] = {}
        self.calls: list[tuple] = []

    def seed(self, key: str, count: int, ttl: float | None) -> None:
        self.counts[key] = count
        self.ttls[key] = ttl

    async def eval(self, script, numkeys, key, ttl):
        self.calls.append(("eval", key, ttl))
        self.counts[key] = self.counts.get(key, 0) + 1
        current_ttl = self.ttls.get(key)
        if self.counts[key] == 1 or current_ttl is None or current_ttl < 0:
            self.ttls[key] = float(ttl)
        return self.counts[key]

    async def ttl(self, key):
        value = self.ttls.get(key)
        if value is None:
            return -1
        return int(value)


class FakeRedisBroken:
    async def eval(self, script, numkeys, key, ttl):
        raise ConnectionError("redis down")


class TestRedisBackend:
    @pytest.mark.asyncio
    async def test_first_increment_sets_expiration(self):
        client = FakeRedisOK()
        backend = RedisRateLimitBackend(client)
        assert await backend.incr_with_ttl("k", 42) == 1
        assert client.ttls["k"] == 42.0
        # Exactly one eval performed the atomic increment + expiry.
        assert len(client.calls) == 1

    @pytest.mark.asyncio
    async def test_subsequent_increments_do_not_extend_window(self):
        client = FakeRedisOK()
        backend = RedisRateLimitBackend(client)
        await backend.incr_with_ttl("k", 42)
        # Simulate window elapsing partway: TTL shrinks below the original 42.
        client.ttls["k"] = 30.0
        await backend.incr_with_ttl("k", 42)
        await backend.incr_with_ttl("k", 42)
        assert client.counts["k"] == 3
        # The original (shrinking) window is preserved, not reset to 42.
        assert client.ttls["k"] == 30.0
        assert len(client.calls) == 3

    @pytest.mark.asyncio
    async def test_pre_existing_key_without_ttl_is_repaired(self):
        client = FakeRedisOK()
        # A crash between INCR and EXPIRE left a counter with no expiry.
        client.seed("k", count=5, ttl=None)
        backend = RedisRateLimitBackend(client)
        assert await backend.incr_with_ttl("k", 42) == 6
        # TTL repair applied the full window again for the repaired key.
        assert client.ttls["k"] == 42.0
        # A further ordinary increment keeps the repaired window.
        client.ttls["k"] = 20.0
        assert await backend.incr_with_ttl("k", 42) == 7
        assert client.ttls["k"] == 20.0

    @pytest.mark.asyncio
    async def test_negative_ttl_key_is_repaired_on_next_increment(self):
        client = FakeRedisOK()
        client.seed("k", count=2, ttl=-1)
        backend = RedisRateLimitBackend(client)
        assert await backend.incr_with_ttl("k", 42) == 3
        assert client.ttls["k"] == 42.0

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
    async def test_concurrent_redis_increments_produce_unique_counts(self):
        client = FakeRedisOK()
        backend = RedisRateLimitBackend(client)
        counts = await asyncio.gather(
            *[backend.incr_with_ttl("k", 60) for _ in range(20)]
        )
        assert sorted(counts) == list(range(1, 21))
        assert client.ttls["k"] == 60.0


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
