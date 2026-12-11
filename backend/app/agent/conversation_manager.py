"""Conversation Manager (Phase 4).

Thin, ownership-scoped conversation/message persistence over the agent
repository: ensure conversation, append user/assistant/tool messages in
per-conversation sequence order, and read bounded history for context
building. No conversation versioning is implemented — ARCH-CONFLICT-14
(the §69 ``expected_version`` vs §47 shape without a version column) is
held for the architect and deliberately not guessed here.
"""
from __future__ import annotations


class ConversationManager:
    def __init__(self, repository):
        self._repo = repository

    async def ensure_conversation(self, *, user_id: str, conversation_id: str | None = None,
                                  device_id: str | None = None) -> dict:
        return await self._repo.ensure_conversation(user_id, conversation_id, device_id=device_id)

    async def append_message(self, *, user_id: str, conversation_id: str, role: str,
                             content: str | None, structured_content: dict | None = None) -> dict:
        if role not in ("user", "assistant", "tool", "system"):
            raise ValueError(f"Invalid message role {role!r}.")
        return await self._repo.append_message(
            user_id=user_id, conversation_id=conversation_id, role=role,
            content=content, structured_content=structured_content)

    async def history(self, *, user_id: str, conversation_id: str, limit: int = 100) -> list[dict]:
        return await self._repo.list_messages(user_id=user_id, conversation_id=conversation_id, limit=limit)

