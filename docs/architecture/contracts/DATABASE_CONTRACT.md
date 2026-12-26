# Hamsafar — Database Contract (C-01)

- Version: 1.0 (Phase 1, 2026-12-11)
- Source of truth: Architecture §§33–54, esp. §47 Data Dictionary (canonical per F.1 precedence rank 3)
- System of record: PostgreSQL. Android Room is the local/offline mirror (see ANDROID_DATA_CONTRACT.md).
- No DDL/migration is created by this contract (Phase 1 is design-only). Column detail: DATA_DICTIONARY.md; relationships: ERD.md.

## 1. Global rules

| Rule | Value |
|---|---|
| Identifiers | `UUID` everywhere unless stated. One policy for the whole system (§2.1 API design: UUIDv7 or standard random — contract fixes type, not ordering; final variant = TBD by architect) |
| Timestamps | `TIMESTAMPTZ` in PostgreSQL; RFC 3339 with offset on the wire; naive local time never accepted as an instant. Server time is authoritative; client clock untrusted |
| Timezones | IANA name stored separately (`timezone VARCHAR(64)`) wherever a wall-clock/local meaning exists (users, tasks, reminders, recurrence, message events) |
| Tenancy | Every tenant-owned table has `user_id` NOT NULL. Cross-resource references use composite FKs `(id, user_id)` (ARCH-CONFLICT-01, LOCKED) — a bare FK plus app-level check is not sufficient |
| Ownership uniqueness | Tenant tables expose `UQ(user_id, id)` so children can composite-FK into them |
| Enums | Stored as stable strings (`VARCHAR`), never ordinal integers. Allowed values are fixed in STATE_MACHINES.md |
| JSON payloads | `JSONB`, schema-versioned (`*_schema_version` column or version inside payload); validated at write boundary |
| `created_at`/`updated_at` | Default `now()`; `updated_at` maintained by one persistence-layer policy |
| Soft delete | `deleted_at` where listed; deletion propagates via tombstones (§36, §50.1). Physical purge only after retention policy fires |

## 2. Table inventory (36 tables, §47)

Identity & access: `users`, `devices`, `sessions`, `session_token_history`, `user_preferences`.
Conversation/agent/tools: `conversations`, `conversation_messages`, `message_attachments`, `agent_runs`, `agent_run_events`, `tool_invocations`, `tool_execution_attempts`, `pending_confirmations`, `tool_grants`.
Memory/planner/calendar: `agent_memory_items`, `preference_observations`, `planning_proposals`, `planning_proposal_items`, `tasks`, `task_reminders`, `task_recurrence_rules`, `calendar_connections`, `calendar_sync_state`, `calendar_sync_records`.
Scanner/storage/sync/ops: `scanner_reports`, `scanner_findings`, `storage_quotas`, `storage_objects`, `storage_reservations`, `sync_operations`, `sync_changes`, `sync_conflicts`, `idempotency_records`, `outbox_events`, `usage_events`, `audit_events`.

Phase 5 additive extensions (documented, migration `0009_worker_infrastructure`; not counted in the canonical 36): `periodic_schedules`, `background_jobs`, `job_attempts`, `job_dead_letters`. `outbox_events` gains lease columns `locked_by` and `lease_expires_at` plus index `(status, lease_expires_at)`. PostgreSQL remains authoritative for all job, attempt, dead-letter, schedule, and outbox state; Redis is broker only.

Phase 6 additive extensions (documented, migration `0010_gmail_integration`; not counted in the canonical 36): `gmail_connections`, `gmail_sync_state`. These mirror the `calendar_connections`/`calendar_sync_state` shape for the Gmail provider and reuse the **locked** envelope-encryption pattern (access/refresh token ciphertexts AES-256-GCM wrapped by a per-connection DEK stored in `token_dek_ciphertext`, key material outside the DB; `granted_scopes` is `TEXT[]` on PostgreSQL and JSON on SQLite test). Gmail is an additive email integration: it never replaces or redefines a canonical core table, and unexpected undocumented tables still fail schema parity validation. PostgreSQL remains the source of truth for all Gmail connection, token, and history-checkpoint state.

Phase L-13 additive extension (documented, migration `0013_otp_challenges`; not counted in the canonical 36): `otp_challenges` backs phone-number (OTP) authentication. It stores only an HMAC-SHA-256 digest of the OTP (raw OTP is never persisted) and a keyed HMAC fingerprint of the canonical phone (the plaintext number lives only in `users.phone_e164`). It is intentionally not tenant-owned (no `user_id`) because no account is created before a successful verification; existing `users`/`devices`/`sessions` remain the sole identity/session tables and are reused unchanged. Column detail: DATA_DICTIONARY.md. Alembic head on this branch is `0013_otp_challenges` (down_revision `0011_sms_intelligence`); when the search branch's `0012_research_engine` is also merged, an `alembic merge` migration is required before `upgrade head`.

## 3. Keys, constraints, indexes

- PK: `id UUID` on every table except `storage_quotas` (PK = `user_id`).
- Composite ownership FK pattern: child `(parent_id, user_id)` → parent `(id, user_id)` with parent `UQ(user_id, id)`. Applies to: sessions→devices, conversations→devices, messages→conversations, agent_runs→conversations/messages/devices, agent_run_events→agent_runs, tool_invocations→agent_runs, attempts→invocations, confirmations→invocations, proposal_items→proposals, reminders→tasks, recurrence→tasks, calendar sync rows→connections/tasks, findings→reports, sync_operations→devices, memory self-reference (`supersedes_memory_id`).
- Unique constraints (canonical, §47): `users.phone_e164` (partial, normalized), `users.email` partial on `lower(email)`; `devices(user_id, installation_id)`; `sessions.refresh_token_hash`; `session_token_history.token_hash`; `user_preferences(user_id, preference_key)`; `conversation_messages(conversation_id, sequence_no)`; `agent_run_events(run_id, sequence_no)`; `message_attachments(message_id, storage_object_id)`; `pending_confirmations.invocation_id` (one pending confirmation per invocation) and `confirmation_token_hash`; `task_recurrence_rules.task_id`; `calendar_sync_state(connection_id, calendar_id)`; `calendar_sync_records.remote_event_id` partial per connection; `storage_objects.object_key`; `storage_reservations` none beyond PK; `sync_operations(user_id, device_id, operation_id)`; `sync_changes(user_id, change_seq)`; `idempotency_records(user_id, operation_scope, idempotency_key)`; `tool_invocations.idempotency_key` partial per user.
- Check constraints: `confidence BETWEEN 0 AND 1` (memory, observations, findings); `tasks.priority 1..5 DEFAULT 3`; `due_at >= start_at`; `finished_at >= started_at` (runs, attempts); `expires_at > created_at` (sessions); `proposal_items.position >= 0`; quota: `used_bytes >= 0 AND reserved_bytes >= 0 AND (quota_bytes IS NULL OR used_bytes + reserved_bytes <= quota_bytes)`; token counts ≥ 0 where present.
- Indexes: `(user_id, updated_at)` on syncable/mutable tenant tables (sync pull); `(user_id, status, due_at)` tasks; `(user_id, status, memory_type)` memory (older §20 index, non-conflicting); `(task_id, remind_at)` reminders; `(run_id, sequence_no)` unique already; `(status, expires_at)` reservations/grants/confirmations for expiry sweeps; `(user_id, occurred_at)` audit/usage append scans. Index list is contractual minimum, not exhaustive DDL.
- `sync_changes.change_seq` is a per-user monotonic identity sequence — the pull cursor basis (SYNC_CONTRACT.md).

## 4. Versioning and concurrency

- Mutable syncable resources (`tasks`, `task_reminders`, `planning_proposals`, and Room-mirrored entities) carry `version BIGINT` = server revision, positive, incremented on every accepted mutation.
- `ETag: "<resource-id>:<version>"` / `resource_version` returned on reads; PATCH/DELETE require `If-Match` or `expected_version`; mismatch → `412 PRECONDITION_FAILED` or domain `409`.
- Sync writes carry `base_version`; stale base → conflict path, never silent overwrite. Last-Write-Wins is prohibited as a general policy.
- `sync_changes.entity_version` mirrors the resource `version` at change time.
- `task_recurrence_rules` additionally carries `version BIGINT NOT NULL DEFAULT 1` and `updated_at` (maintained on update) from migration `0006_recurrence_version` (chained after `0005_identity_missing_tables`; migrations `0001`–`0005` are unchanged). Recurrence `PATCH` requires `expected_version` in the body and `DELETE` requires it as a query parameter; a mismatch returns `412 PRECONDITION_FAILED` and never overwrites a newer rule. `exceptions` is a JSON list of `{occurrence_id, starts_at, action (cancel|reschedule), new_start_at?, new_due_at?}`; occurrence identity is `"{rule_id}:{starts_at UTC compact}"`, stable across expansion and repeated sync. `task_recurrence_rules.task_id` is unique (one rule per task).

## 5. Lifecycle and retention (locked values only)

| Data | Rule | Source |
|---|---|---|
| Raw source messages with extracted `event_at` | content purged after the event date (`retention_until`, `retention_status` lifecycle); Task/Reminder derived from them live independently | §36, ARCH-CONFLICT-05 |
| Raw messages without `event_at` | **TBD** — no guessed auto-delete | D.4.4 |
| Idempotency records | TTL must exceed max client retry window; starting proposal 7 days for general mutations | API design §4.1 |
| Refresh tokens | hash only; rotation each refresh; reuse revokes token family; session target max 30 days (final values TBD, B-12) | API §3 |
| Tool grants | bounded, visible, expirable, revocable; permanent-grant allowlist/scope/ceiling **TBD (B-10)** | §62–64 |
| Scanner raw data | local-first; server keeps summaries/selected findings only; exact retention **TBD** (B.14) | App. B.11 |
| Audit/usage | minimal, no content/secrets; exact retention **TBD** (C-12/B-09) | §47.4 |
| Account deletion | must cover scanner data; tombstone propagation to devices | B.11, §36 |

## 6. Transaction boundaries (atomic units)

1. Create run: user message + `agent_runs` row + user-scoped `idempotency_records` row + `run.accepted` event/outbox row, one transaction; replay returns the recorded accepted response; responds `202`.
2. Approve proposal: create Task(s) + Reminder(s) + mark proposal approved, one transaction; any failure rolls back all (ARCH-CONFLICT-04).
3. Idempotency record + domain mutation + response reference, one transaction (key locked before execution).
4. Sync push: apply operation + write `sync_changes` + bump `version` + record `sync_operations` status, one transaction per operation (batch may partially succeed per-operation).
5. Storage: reserve → commit/release against `storage_quotas` counters in one transaction (C-11; provider behaviour TBD B-03).
6. Confirmation decision: transition `pending_confirmations` + invocation status + audit, one transaction; decision valid only if `bound_input_hash` == current `input_hash` and not expired.
7. Worker job creation/enqueue: `background_jobs` row + minimal `job.requested` outbox row in one transaction; retry transitions update the job and add a fresh delivery outbox row in one transaction; scheduler occurrence creation updates `periodic_schedules` + creates job + outbox row in one transaction; dead-letter reprocessing updates dead-letter + job + new outbox row in one transaction.

## 7. PostgreSQL ↔ Room relationship

PostgreSQL is the server system of record. Room holds the same entities locally under Android-side names (`local_*`) with extra sync columns (`server_version`, `local_revision`, `sync_state`, tombstone). Identifiers are the same UUIDs end-to-end (device-generated for syncable entities). Mapping table: ANDROID_DATA_CONTRACT.md. Server-only tables (sessions, token history, quotas, outbox_events, usage/audit) have no Room counterpart, except local outbox/cursor analogues.

## 8. Blockers touching this contract

B-01 (PostgreSQL plan/persistence limits), B-03 (object storage config) → C-11 storage fields stay at §47 shape; B-09 (RPO/RTO/retention numbers), B-11 (recurrence model beyond stored RRULE), B-12 (token TTLs/hash params). None block the table/constraint design above.

## 9. SMS Intelligence extension tables (Phase 7)

These tables are additive extensions owned by SMS Intelligence (migration `0011_sms_intelligence`, following `0010_gmail_integration`). Raw SMS bodies never reach the backend: there are no backend tables for raw SMS text. The tables hold the rule specification, per-rule match/execution history metadata (fingerprints and safe summaries) and user feedback. They preserve the canonical 36-table count and are validated separately by `test_schema_parity_postgres.py` (`PHASE7_EXTENSION_TABLES`). Ownership follows the composite `(user_id, id)` pattern; both child FKs are `ON DELETE CASCADE`.

### sms_monitoring_rules
SMS monitoring rule specifications; rule lifecycle managed by Central Agent tools and device acknowledgements.

- `id UUID NN PK` · `user_id UUID NN` FK→users(id) `fk_sms_monitoring_rules_user` (CASCADE) · `UQ(user_id, id)` · `name VARCHAR(255) NN` · `status smsrulestatus NN` enum proposed/approved/active/paused/failed/deleted · `spec_json TEXT NN` canonical rule spec (no bodies/OTPs) · `version INTEGER NN` optimistic lock · `last_execution_at TIMESTAMPTZ Y` · `match_count INTEGER NN` · `created_at, updated_at TIMESTAMPTZ NN` · indexes `ix_sms_monitoring_rules_user_id`, `ix_sms_monitoring_rules_user_status`

Lifecycle: `proposed` (created, awaiting user approval) → `approved` (user approved; device installation requested, not yet active) → `active` (device acknowledged installation) → `paused`/`deleted`/`failed`. Backend never marks a rule `active` before the device confirms.

### sms_monitoring_history
Per-match/execution history metadata for a rule (never raw SMS bodies).

- `id UUID NN PK` · `user_id, rule_id UUID NN` composite FK→sms_monitoring_rules(user_id, id) `fk_sms_monitoring_history_rule` (CASCADE) · `UQ(user_id, id)` · `message_fingerprint VARCHAR(64) NN` truncated SHA-256 only · `received_at TIMESTAMPTZ NN` · `outcome VARCHAR(50) NN` matched/not_matched/skipped_sensitive/error · `matched_at TIMESTAMPTZ Y` · `extraction_summary TEXT NN` safe summary · `notification_sent BOOLEAN NN` · `proposal_created BOOLEAN NN` · `proposal_id UUID Y` · indexes `ix_sms_monitoring_history_user_id`, `ix_sms_monitoring_history_rule_id`, `ix_sms_monitoring_history_message_fingerprint`

### sms_extraction_feedback
User feedback on extraction outcomes (records a learning signal, never raw SMS).

- `id UUID NN PK` · `user_id, match_id UUID NN` composite FK→sms_monitoring_history(user_id, id) `fk_sms_extraction_feedback_match` (CASCADE) · `feedback_type VARCHAR(50) NN` useful/not_relevant/wrong_sender/wrong_classification/threshold_correction · `feedback_note TEXT Y` · `created_at TIMESTAMPTZ NN` · indexes `ix_sms_extraction_feedback_user_id`, `ix_sms_extraction_feedback_match_id`
