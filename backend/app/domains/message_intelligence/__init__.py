"""Message Intelligence domain (Phase 6 Part 2).

Shared provider-neutral intelligence for Gmail-derived and SMS-derived
information. Integrates with the existing Memory lifecycle rather than
creating a parallel system.
"""
from __future__ import annotations

from .service import (
    IntelligenceCandidate,
    extract_from_gmail,
    extract_from_sms,
    intelligence_to_proposal_items,
)

__all__ = [
    "IntelligenceCandidate",
    "extract_from_gmail",
    "extract_from_sms",
    "intelligence_to_proposal_items",
]