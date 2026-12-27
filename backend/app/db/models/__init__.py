"""ORM models package.

Agent, identity, planner/sync, scanner, calendar, storage, outbox, usage and
audit models are imported here so ``Base.metadata`` is complete for
test ``create_all`` checks and Alembic autogenerate review. Production
schema changes go through Alembic migrations; ``create_all`` is test-only.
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
from app.db.models.gmail import (  # noqa: F401
    GmailConnection,
    GmailSyncState,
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
from app.db.models.memory_profile import (  # noqa: F401
    MemoryProfile,
)
from app.db.models.preference_observations import (  # noqa: F401
    PreferenceObservation,
)
from app.db.models.task_recurrence_rules import (  # noqa: F401
    TaskRecurrenceRule,
)
from app.db.models.storage import (  # noqa: F401
    StorageQuota,
    StorageObject,
    StorageReservation,
)
from app.db.models.outbox import (  # noqa: F401
    OutboxEvent,
)
from app.db.models.worker import (  # noqa: F401
    BackgroundJob,
    JobAttempt,
    JobDeadLetter,
    PeriodicScheduleState,
)
from app.db.models.usage import (  # noqa: F401
    UsageEvent,
)
from app.db.models.audit import (  # noqa: F401
    AuditEvent,
)
from app.db.models.sms import (  # noqa: F401
    SmsMonitoringRule,
    SmsMonitoringHistory,
    SmsExtractionFeedback,
)
# OTP challenges (migration 0013_otp_challenges, main branch)
from app.db.models.otp import OtpChallenge  # noqa: F401
# Search & Research extension tables (migration 0012_research_engine, feature branch)
from app.db.models.research import (  # noqa: F401
    ResearchJobRecord,
    ResearchSourceRecord,
    ResearchEvidenceRecord,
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
    "TaskRecurrenceRule",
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
    "BackgroundJob",
    "JobAttempt",
    "JobDeadLetter",
    "PeriodicScheduleState",
    "UsageEvent",
    "AuditEvent",
    "GmailConnection",
    "GmailSyncState",
    "SmsMonitoringRule",
    "SmsMonitoringHistory",
    "SmsExtractionFeedback",
    "OtpChallenge",
    "ResearchJobRecord",
    "ResearchSourceRecord",
    "ResearchEvidenceRecord",
]
