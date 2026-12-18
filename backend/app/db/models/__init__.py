"""ORM models package.

Phase 4 imports the Agent Runtime subset models so ``Base.metadata`` is
populated for test ``create_all`` and future migrations. Phase 5 adds
Planner/Sync models; the approved migration strategy is Alembic
(migrations/). ``create_all`` remains test-only.

Note: New tables for identity, memory, storage, calendar extensions,
outbox, usage and audit domains are added via migrations 0005+. Import
them here so ``Base.metadata`` includes them for test/create_all usage.
"""
from app.db.models.agent import (  # noqa: F401
    AgentRun,
    AgentRunEvent,
    Conversation,
    ConversationMessage,
    Device,
    PendingConfirmation,
    ToolExecutionAttempt,
    ToolGrant,
    ToolInvocation,
    User,
)
from app.db.models.calendar import (  # noqa: F401
    CalendarConnection,
    CalendarSyncRecord,
    CalendarSyncState,
)
from app.db.models.planner import (  # noqa: F401
    IdempotencyRecord,
    PlanningProposal,
    PlanningProposalItem,
    SyncChange,
    SyncConflict,
    SyncOperation,
    Task,
    TaskReminder,
)
from app.db.models.scanner import (  # noqa: F401
    ScannerFinding,
    ScannerReport,
)
from app.db.models.identity import (  # noqa: F401
    Session,
    SessionTokenHistory,
    UserPreference,
)
from app.db.models.message_attachments import (  # noqa: F401
    MessageAttachment,
)
from app.db.models.agent_memory_items import (  # noqa: F401
    AgentMemoryItem,
)
from app.db.models.preference_observations import (  # noqa: F401
    PreferenceObservation,
)
from app.db.models.task_recurrence_rules import (  # noqa: F401
    TaskRecurrenceRule,
)
from app.db.models.storage_quotas import (  # noqa: F401
    StorageQuota,
    StorageObject,
    StorageReservation,
)
from app.db.models.outbox_events import (  # noqa: F401
    OutboxEvent,
)
from app.db.models.usage_events import (  # noqa: F401
    UsageEvent,
)
from app.db.models.audit_events import (  # noqa: F401
    AuditEvent,
)

__all__ = [
    "AgentRun",
    "CalendarConnection",
    "CalendarSyncRecord",
    "CalendarSyncState",
    "AgentRunEvent",
    "Conversation",
    "ConversationMessage",
    "Device",
    "IdempotencyRecord",
    "PendingConfirmation",
    "PlanningProposal",
    "PlanningProposalItem",
    "PreferenceObservation",
    "RecurrenceRule",
    "SyncChange",
    "SyncConflict",
    "SyncOperation",
    "StorageObject",
    "StorageQuota",
    "StorageReservation",
    "Task",
    "TaskReminder",
    "TaskRecurrenceRule",
    "ToolExecutionAttempt",
    "ToolGrant",
    "ToolInvocation",
    "User",
    "Session",
    "SessionTokenHistory",
    "UserPreference",
    "MessageAttachment",
    "AgentMemoryItem",
    "OutboxEvent",
    "UsageEvent",
    "AuditEvent",
]


