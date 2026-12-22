"""Bounded exponential backoff with jitter."""
from __future__ import annotations

import random


def exponential_backoff_seconds(
    attempt: int,
    *,
    base_seconds: int,
    max_seconds: int,
    rng: random.Random | None = None,
) -> int:
    """Return a bounded positive backoff for a 1-based failed attempt.

    The exponential schedule is ``base * 2^(attempt-1)`` capped at
    ``max_seconds``, then multiplied by uniform jitter in [0.5, 1.5] and
    capped again so a misconfigured jitter can never exceed the maximum.
    """
    if base_seconds <= 0 or max_seconds <= 0:
        raise ValueError("base_seconds and max_seconds must be positive")
    if max_seconds < base_seconds:
        raise ValueError("max_seconds must be >= base_seconds")
    exponent = max(0, attempt - 1)
    cap = min(max_seconds, base_seconds * (2 ** min(exponent, 30)))
    randomness = rng or random
    jittered = cap * randomness.uniform(0.5, 1.5)
    return max(1, min(max_seconds, int(round(jittered))))


__all__ = ["exponential_backoff_seconds"]
