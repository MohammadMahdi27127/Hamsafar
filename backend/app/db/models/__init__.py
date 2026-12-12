"""ORM models package.

Phase 4 imports the Agent Runtime subset models so ``Base.metadata`` is
populated for test ``create_all`` and future migrations. Phase 5 adds
Planner/Sync models; the approved migration strategy is Alembic
(``migrations/``) — ``create_all`` remains test-only.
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
    "SyncChange",
    "SyncConflict",
    "SyncOperation",
    "Task",
    "TaskReminder",
    "ToolExecutionAttempt",
    "ToolGrant",
    "ToolInvocation",
    "User",
]

