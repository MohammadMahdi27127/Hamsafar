"""Redis broker connectivity probe (never exposes the URL or credentials)."""
from __future__ import annotations

import asyncio

from app.core.config import Settings


async def ping_redis(settings: Settings) -> bool:
    if not settings.redis_url:
        return False
    try:
        import redis.asyncio as redis_async
    except Exception:
        return False
    client = None
    try:
        client = redis_async.from_url(
            settings.redis_url,
            socket_connect_timeout=settings.redis_health_timeout_seconds,
            socket_timeout=settings.redis_health_timeout_seconds,
        )
        return bool(await asyncio.wait_for(client.ping(), timeout=settings.redis_health_timeout_seconds))
    except Exception:
        return False
    finally:
        if client is not None:
            try:
                await client.aclose()
            except Exception:
                pass


__all__ = ["ping_redis"]
