"""Message attachments (DATA_DICTIONARY §Conversation, conversation_messages).

``message_attachments``: composite FKs ``(user_id, message_id)`` -> ``conversation_messages`` and
``(user_id, storage_object_id)`` -> ``storage_objects``; UQ(message_id, storage_object_id).
"""
from __future__ import annotations

import uuid
from datetime import datetime
from typing import Optional

from sqlalchemy import (
    DateTime,
    ForeignKeyConstraint,
    UniqueConstraint,
    Uuid,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.db.base import Base

_JSONB = JSON().with_variant(JSONB(), "postgresql")


def _uuid() -> uuid.UUID:
    return uuid.uuid4()


class MessageAttachment(Base):
    """message_attachments (DATA_DICTIONARY §Conversation, conversation_messages)."""

    __tablename__ = "message_attachments"
    __table_args__ = (
        ForeignKeyConstraint(
            ["user_id", "message_id"],
            ["conversation_messages.user_id", "conversation_messages.id"],
            name="fk_message_attachments_conversation_msg",
        ),
        ForeignKeyConstraint(
            ["user_id", "storage_object_id"],
            ["storage_objects.user_id", "storage_objects.id"],
            name="fk_message_attachments_storage_obj",
        ),
        UniqueConstraint(
            "message_id", "storage_object_id", name="uq_message_attachments_message_storage"
        ),
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=_uuid)
    user_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    message_id: Mapped[uuid.UUID] = mapped_column(nullable=False)
    storage_object_id: Mapped[Optional[uuid.UUID]] = mapped_column(Uuid, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)


__all__ = ["MessageAttachment"]
