# Hamsafar — Canonical ERD (C-01)

Source: Architecture §47 + §33–54 (PostgreSQL). Android mirror: ANDROID_DATA_CONTRACT.md.
Composite ownership FKs `(parent_id, user_id) → (id, user_id)` are shown as normal relationships; see DATABASE_CONTRACT.md §3.

```mermaid
erDiagram
    users ||--o{ devices : owns
    users ||--o{ sessions : has
    users ||--o{ user_preferences : has
    users ||--o{ conversations : owns
    users ||--o{ agent_memory_items : owns
    users ||--o{ planning_proposals : owns
    users ||--o{ tasks : owns
    users ||--o{ tool_grants : has
    users ||--o{ calendar_connections : links
    users ||--o{ scanner_reports : owns
    users ||--o{ storage_objects : owns
    users ||--|| storage_quotas : quota
    users ||--o{ sync_operations : sends
    users ||--o{ sync_changes : receives
    users ||--o{ sync_conflicts : has
    users ||--o{ idempotency_records : scoped
    users ||--o{ usage_events : emits
    devices ||--o{ sessions : binds
    devices ||--o{ conversations : originates
    devices ||--o{ agent_runs : triggers
    devices ||--o{ scanner_reports : produces
    devices ||--o{ sync_operations : sends
    sessions ||--o{ session_token_history : rotates
    sessions }o--|| devices : device
    conversations ||--o{ conversation_messages : contains
    conversations ||--o{ agent_runs : runs
    conversation_messages ||--o{ message_attachments : has
    conversation_messages ||--o{ agent_runs : triggers
    conversation_messages ||--o{ agent_memory_items : sources
    agent_runs ||--o{ agent_run_events : emits
    agent_runs ||--o{ tool_invocations : invokes
    agent_runs ||--o{ planning_proposals : proposes
    tool_invocations ||--o{ tool_execution_attempts : attempts
    tool_invocations ||--o{ pending_confirmations : may_need
    planning_proposals ||--o{ planning_proposal_items : contains
    tasks ||--o{ task_reminders : schedules
    tasks ||--o{ task_recurrence_rules : may_recur
    tasks ||--o{ calendar_sync_records : syncs_to
    calendar_connections ||--o{ calendar_sync_state : tracks
    calendar_connections ||--o{ calendar_sync_records : records
    scanner_reports ||--o{ scanner_findings : yields
    storage_objects ||--o{ message_attachments : backs
    storage_objects ||--o{ storage_reservations : reserved_by
    agent_memory_items ||--o{ agent_memory_items : supersedes
    agent_memory_items ||--o{ preference_observations : observed_via
    sync_operations ||--o{ sync_conflicts : may_raise
    outbox_events }o--o{ users : aggregate
    audit_events }o--o{ users : actor
```

## Relationship notes

- Every `||--o{` from `users` is a composite-FK ownership edge: the child stores `(parent_fk…, user_id)` referencing `UQ(user_id, id)` on the parent.
- `pending_confirmations.invocation_id` is unique: at most one confirmation row per invocation (re-request after expiry creates the flow again only via a new invocation/attempt policy — see STATE_MACHINES.md).
- `planning_proposal_items` payloads are proposals, not tasks; `created_task_id` linkage exists only after approval commit (payload in newer §47 shape carries `source_reference` on `tasks` instead — canonical §47 wins; see CROSS_CONTRACT_MATRIX.md).
- `calendar_sync_records.task_id` nullable: remote-only events exist before linking.
- `sync_changes` is append-only per user, ordered by `change_seq`.
- `audit_events`/`outbox_events` are server-internal (no tenant FK enforcement beyond nullable `user_id` for system events).


## Phase 5 worker extension relationships

```mermaid
erDiagram
    users ||--o{ background_jobs : owns_nullable
    periodic_schedules ||--o{ background_jobs : latest_optional
    background_jobs ||--o{ job_attempts : ledger
    background_jobs ||--o{ job_dead_letters : failures
    background_jobs ||--o| job_dead_letters : one_open_letter
    outbox_events ||--o| job_dead_letters : dispatch_identity
    outbox_events ||--o{ background_jobs : job_requested_delivery
```

Phase 5 extension tables (`periodic_schedules`, `background_jobs`, `job_attempts`, `job_dead_letters`) sit alongside the canonical 36-table model and do not alter canonical ownership edges. `background_jobs.user_id` is nullable for system jobs; `background_jobs.schedule_name` is nullable; `job_dead_letters.job_id` cascades with the job; a partial unique index enforces at most one `open` dead letter per job. `outbox_events` remains the canonical durable dispatch ledger and now also carries `locked_by` and `lease_expires_at` lease metadata for `FOR UPDATE SKIP LOCKED` claiming.
