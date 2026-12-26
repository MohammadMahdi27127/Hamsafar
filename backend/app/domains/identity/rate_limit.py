"""OTP abuse-protection rate limiting.

Independent, configurable limits for the public OTP endpoints:

- Per-phone  (keyed HMAC fingerprint — never the raw phone number).
- Per-IP     (SHA-256 of the peer address — never the raw IP).
- Per-installation (opaque client UUID, never the sole control).

Backends:
- ``RedisRateLimitBackend`` — atomic INCR + EXPIRE window counters backed by
  the existing Redis infrastructure.  Any Redis failure raises
  :class:`RateLimitBackendError`; callers must fail CLOSED (503), never
  silently bypass the control.
- ``InMemoryRateLimitBackend`` — per-process window counters for local/test
  environments only.  Production startup validation requires REDIS_URL so
  the in-memory backend can never be selected in production.

No new queue, worker, or infrastructure dependency is introduced.
"""
from __future__ import annotations

import hashlib
import time
import uuid
from dataclasses import dataclass
from typing import Protocol


class OtpRateLimitExceeded(Exception):
    """A configured OTP rate limit was exceeded.

    ``scope`` is internal-only (never returned to clients) so responses stay
    generic and reveal neither the phone nor which control tripped.
    """

    def __init__(self, scope: str, retry_after_seconds: int) -> None:
        super().__init__("OTP rate limit exceeded.")
        self.scope = scope
        self.retry_after_seconds = retry_after_seconds


class RateLimitBackendError(Exception):
    """The rate-limit backend (Redis) failed; the caller must fail closed."""


class RateLimitBackend(Protocol):
    async def incr_with_ttl(self, key: str, ttl_seconds: int) -> int:
        """Atomically increment ``key`` and return the new count.

        The key MUST expire ``ttl_seconds`` after its first increment in the
        current window.  Implementations raise :class:`RateLimitBackendError`
        on backend failure (never silently return a permissive value).
        """
        ...


class RedisRateLimitBackend:
    """Redis INCR/EXPIRE window backend.

    Uses the plain ``incr``/``expire`` calls on an existing async Redis
    client; the increment itself is atomic, and the TTL is set on the first
    hit of each window.  All Redis errors surface as
    :class:`RateLimitBackendError` so endpoints can fail closed with 503.
    """

    def __init__(self, client) -> None:
        self._client = client

    async def incr_with_ttl(self, key: str, ttl_seconds: int) -> int:
        try:
            count = int(await self._client.incr(key))
            if count == 1:
                await self._client.expire(key, ttl_seconds)
            return count
        except RateLimitBackendError:
            raise
        except Exception as exc:  # noqa: BLE001 - backend failure boundary
            raise RateLimitBackendError("Redis rate-limit backend failed.") from exc


class InMemoryRateLimitBackend:
    """Per-process window counters (local/test only; never production)."""

    def __init__(self, clock: float = time.monotonic) -> None:
        self._clock = clock
        self._counters: dict[str, tuple[int, float]] = {}

    async def incr_with_ttl(self, key: str, ttl_seconds: int) -> int:
        now = self._clock()
        count, expires_at = self._counters.get(key, (0, now + ttl_seconds))
        if expires_at <= now:
            count, expires_at = 0, now + ttl_seconds
        count += 1
        self._counters[key] = (count, expires_at)
        return count


def _ip_digest(peer_ip: str) -> str:
    """SHA-256 digest of the peer address so raw IPs never enter keys/logs."""
    return hashlib.sha256(peer_ip.encode("utf-8")).hexdigest()


@dataclass(frozen=True)
class OtpRateLimits:
    phone_max: int
    phone_window_seconds: int
    ip_max: int
    ip_window_seconds: int
    install_max: int
    install_window_seconds: int
    verify_ip_max: int
    verify_ip_window_seconds: int


class OtpRateLimiter:
    """Enforces request-side and verify-side OTP limits.

    Keys embed only opaque identifiers: the keyed phone fingerprint, a SHA-256
    IP digest, and the client installation UUID.  All checks increment first
    and compare after, so concurrent requests cannot slip under the limit.
    """

    def __init__(self, backend: RateLimitBackend, limits: OtpRateLimits) -> None:
        self._backend = backend
        self._limits = limits

    async def check_request(
        self,
        *,
        phone_fingerprint: str,
        peer_ip: str | None,
        installation_id: uuid.UUID,
    ) -> None:
        limits = self._limits
        await self._enforce(
            key=f"otp:rl:phone:{phone_fingerprint}",
            scope="phone",
            limit=limits.phone_max,
            window=limits.phone_window_seconds,
        )
        if peer_ip:
            await self._enforce(
                key=f"otp:rl:ip:{_ip_digest(peer_ip)}",
                scope="ip",
                limit=limits.ip_max,
                window=limits.ip_window_seconds,
            )
        await self._enforce(
            key=f"otp:rl:inst:{installation_id}",
            scope="installation",
            limit=limits.install_max,
            window=limits.install_window_seconds,
        )

    async def check_verify(
        self,
        *,
        peer_ip: str | None,
        installation_id: uuid.UUID,
    ) -> None:
        limits = self._limits
        if peer_ip:
            await self._enforce(
                key=f"otp:rl:vip:{_ip_digest(peer_ip)}",
                scope="verify_ip",
                limit=limits.verify_ip_max,
                window=limits.verify_ip_window_seconds,
            )

    async def _enforce(self, *, key: str, scope: str, limit: int, window: int) -> None:
        count = await self._backend.incr_with_ttl(key, window)
        if count > limit:
            raise OtpRateLimitExceeded(scope, retry_after_seconds=window)
