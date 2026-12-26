"""OTP challenge model.

Stores the server-side OTP challenge metadata.  The raw OTP code is
**never** stored; only an HMAC-SHA-256 digest is persisted.  The phone
number is stored as a keyed fingerprint to avoid unnecessary plaintext
storage in this table (the canonical phone lives in ``users``).

Challenge lifecycle status values:
  pending  – challenge created, SMS not yet dispatched
  sending  – SMS dispatch in-flight (transient; short window)
  sent     – SMS dispatched successfully, waiting for user input
  verified – OTP verified; challenge is consumed and may not be reused
  expired  – TTL elapsed before verification
  failed   – too many incorrect attempts; challenge locked out
  cancelled – superseded by a newer challenge for the same phone
"""
from __future__ import annotations

import uuid
from datetime import datetime
from typing import Optional

import sqlalchemy as sa
from sqlalchemy import (
    CheckConstraint,
    DateTime,
    Enum,
    Index,
    SmallInteger,
    String,
    Text,
    UniqueConstraint,
    Uuid,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class OtpChallenge(Base):
    """otp_challenges table.

    One row per outstanding challenge. A new request for the same phone
    cancels the previous pending/sent challenge (single active challenge
    per phone invariant enforced by the service, not a DB constraint,
    so old rows are updated to ``cancelled`` rather than deleted).
    """

    __tablename__ = "otp_challenges"
    __table_args__ = (
        UniqueConstraint("correlation_id", name="uq_otp_challenges_correlation_id"),
        Index("ix_otp_challenges_phone_fingerprint_status", "phone_fingerprint", "status"),
        Index("ix_otp_challenges_created_at", "created_at"),
        CheckConstraint(
            "attempt_count >= 0 AND attempt_count <= max_attempts",
            name="ck_otp_challenges_attempt_count",
        ),
        CheckConstraint(
            "expires_at > created_at",
            name="ck_otp_challenges_expires_after_created",
        ),
        CheckConstraint(
            "status IN ('pending','sending','sent','verified','expired','failed','cancelled')",
            name="ck_otp_challenges_status",
        ),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)

    # Keyed HMAC fingerprint of the canonical E.164 phone number.
    # Allows per-phone rate-limiting and challenge lookup without storing
    # the raw phone number in this table.
    phone_fingerprint: Mapped[str] = mapped_column(String(64), nullable=False)

    # HMAC-SHA-256 digest of the raw OTP (using a server secret + challenge id).
    otp_digest: Mapped[str] = mapped_column(String(64), nullable=False)

    attempt_count: Mapped[int] = mapped_column(SmallInteger, nullable=False, default=0)
    max_attempts: Mapped[int] = mapped_column(SmallInteger, nullable=False)

    status: Mapped[str] = mapped_column(
        Enum("pending", "sending", "sent", "verified", "expired", "failed", "cancelled", name="otpchallengestatus"),
        nullable=False,
        server_default="pending",
    )

    # RFC 9562 v4 UUID used as the public challenge reference returned to Android.
    correlation_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, default=_uuid)

    # Purpose tag so the same OTP infrastructure can be extended (e.g. for
    # phone-change verification) without schema changes.
    purpose: Mapped[str] = mapped_column(String(32), nullable=False, default="login")

    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False,
        server_default=sa.text("(CURRENT_TIMESTAMP)"),
    )
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)

    # Set when the SMS provider successfully accepts the message.
    sent_at: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)

    # Earliest time the user may request a resend.
    resend_after: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)

    # Set on successful verification.
    verified_at: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)

    # Optional metadata (IP, device fingerprint) for rate-limiting / audit.
    request_metadata: Mapped[Optional[str]] = mapped_column(Text, nullable=True)
