# Hamsafar — Column-Level Data Dictionary (C-01)

Canonical source: Architecture §47. `NN`=NOT NULL, `Y`=nullable. All ids `UUID`, all times `TIMESTAMPTZ` unless stated. Older §20 shapes conflicting with §47 are superseded (F.1 rank 8) and are not repeated here; reconciliations are listed in CROSS_CONTRACT_MATRIX.md.

## Identity & access

### users
`id UUID NN PK` · `phone_e164 VARCHAR(20) Y` unique-partial normalized E.164 · `email VARCHAR(254) Y` unique-partial on lower(email) · `display_name VARCHAR(120) Y` · `timezone VARCHAR(64) NN` IANA, default UTC · `locale VARCHAR(16) Y` · `status VARCHAR(24) NN` active/suspended/deletion_pending/deleted · `created_at, updated_at NN` · `deleted_at Y`

### devices
`id UUID NN PK` · `user_id UUID NN FK` · `UQ(user_id,id)` · `installation_id UUID NN UQ(user_id,installation_id)` · `platform VARCHAR(20) NN` android only · `app_version, os_version VARCHAR(40) Y` · `device_label VARCHAR(120) Y` user-editable, not hardware id · `last_seen_at Y` · `status VARCHAR(16) NN` active/revoked · `capabilities JSONB Y` device-reported capability states {id→granted/denied/not_determined/unsupported}; NULL = no report recorded (policy fails closed) · `capabilities_observed_at Y` timestamp of the most recent accepted capability report; NULL = none · `created_at, updated_at NN`

### sessions
`id UUID NN PK` · `user_id UUID NN FK` · `UQ(user_id,id)` · `device_id UUID Y` composite FK→devices · `token_family_id UUID NN` · `refresh_token_hash TEXT NN UQ` raw token never stored · `status VARCHAR(16) NN` active/rotated/revoked/expired · `created_at, expires_at NN` expires>created · `last_used_at, revoked_at Y` · `revoke_reason VARCHAR(80) Y`

### session_token_history
`id UUID NN PK` · `user_id, session_id UUID NN` composite FK→sessions · `token_family_id UUID NN` · `token_hash TEXT NN UQ` · `consumed_at, created_at NN` · `replaced_by_hash TEXT Y`

### user_preferences
`id UUID NN PK` · `user_id UUID NN FK` · `UQ(user_id, preference_key)` · `preference_key VARCHAR(120) NN` · `value JSONB NN` validated · `source VARCHAR(20) NN` explicit/inferred/system_default · `confidence NUMERIC(4,3) Y` 0..1 · `memory_item_id UUID Y` composite FK · `confirmation_status VARCHAR(16) NN` unconfirmed/confirmed/corrected/rejected · `created_at, updated_at NN`

## Conversation, agent, tools

### conversations
`id UUID NN PK` · `user_id UUID NN FK` · `UQ(user_id,id)` · `device_id UUID Y` composite FK · `title VARCHAR(200) Y` · `status VARCHAR(16) NN` active/archived/deleted · `last_message_at Y` · `created_at, updated_at NN`

### conversation_messages
`id UUID NN PK` · `user_id, conversation_id UUID NN` composite FK · `sequence_no BIGINT NN UQ(conversation_id,sequence_no)` · `role VARCHAR(16) NN` user/assistant/tool/system · `content TEXT Y` emptied after purge · `content_type VARCHAR(16) NN` text/mixed/structured · `structured_content JSONB Y` versioned, never a copy of purged raw text · `event_at TIMESTAMPTZ Y` · `event_timezone VARCHAR(64) Y` · `retention_until TIMESTAMPTZ Y` · `retention_status VARCHAR(20) NN` not_applicable/scheduled/due/deleted/held · `created_at NN` · `deleted_at Y`

### message_attachments
`id UUID NN PK` · `user_id, message_id, storage_object_id UUID NN` composite FKs · `UQ(message_id, storage_object_id)` · `created_at NN`

### agent_runs
`id UUID NN PK` · `user_id, conversation_id UUID NN` composite FK · `trigger_message_id, device_id UUID Y` composite FKs · `status VARCHAR(24) NN` (STATE_MACHINES.md) · `provider_name VARCHAR(40) Y` · `model_name VARCHAR(120) Y` · `prompt_version VARCHAR(40) Y` · `started_at, finished_at Y` finished≥started · `error_code VARCHAR(80) Y` · `safe_error_message TEXT Y` · `input_tokens, output_tokens BIGINT Y ≥0` · `created_at, updated_at NN`

### agent_run_events
`id UUID NN PK` · `user_id, run_id UUID NN` composite FK · `sequence_no BIGINT NN UQ(run_id,sequence_no)` · `event_type VARCHAR(60) NN` closed set (SSE_CONTRACT.md) · `payload JSONB NN` redacted, versioned · `created_at NN` append-only

### tool_invocations
`id UUID NN PK` · `user_id, run_id UUID NN` composite FK · `tool_name VARCHAR(160) NN` · `tool_version VARCHAR(40) NN` · `execution_target VARCHAR(16) NN` backend/android · `status VARCHAR(28) NN` (STATE_MACHINES.md) · `risk_level VARCHAR(12) NN` low/medium/high/critical · `input_schema_version VARCHAR(40) NN` · `input_hash CHAR(64) NN` canonical-input hash · `input_payload JSONB Y` minimal/redacted · `output_schema_version VARCHAR(40) Y` · `output_payload JSONB Y` minimal/redacted · `idempotency_key VARCHAR(160) Y` unique-partial per user · `created_at, updated_at NN` · `started_at, finished_at Y` · `error_code VARCHAR(80) Y` · `device_action_expires_at TIMESTAMPTZ Y` device-action lease expiry · `delivery_claim_id VARCHAR(64) Y UQ` durable polling claim · `delivery_claimed_at, delivery_claim_expires_at, delivery_acknowledged_at Y` claim lease and acknowledgement

### tool_execution_attempts
`id UUID NN PK` · `user_id, invocation_id UUID NN` composite FK · `attempt_no SMALLINT NN >0` unique per invocation · `executor_id VARCHAR(120) Y` worker/device executor · `outcome VARCHAR(20) NN` started/succeeded/failed/timeout/cancelled · `started_at NN, finished_at Y` · `error_code VARCHAR(80) Y` · `safe_error TEXT Y` · `metadata JSONB Y` minimal

### pending_confirmations
`id UUID NN PK` · `user_id, invocation_id UUID NN` FK + invocation unique · `confirmation_token_hash TEXT NN UQ` raw token never stored · `status VARCHAR(16) NN` pending/approved/rejected/expired/cancelled · `requested_action_summary TEXT NN` user-visible · `bound_input_hash CHAR(64) NN` approval binds exact payload · `expires_at NN` · `responded_at Y` · `created_at NN`

### tool_grants
`id UUID NN PK` · `user_id UUID NN FK` · `device_id UUID Y` optional device scope · `tool_name VARCHAR(160) NN` · `tool_version_scope VARCHAR(40) Y` · `scope JSONB NN` validated limits · `status VARCHAR(16) NN` active/expired/revoked · `granted_at NN` · `expires_at, revoked_at, last_used_at Y`

## Memory, planner, calendar

### agent_memory_items
`id UUID NN PK` · `user_id UUID NN FK` · `memory_type VARCHAR(20) NN` fact/preference/goal/context/constraint · `content TEXT NN` · `structured_value JSONB Y` · `source_type VARCHAR(32) NN` explicit_user/conversation_inference/tool_result/user_correction · `source_message_id UUID Y` composite FK · `confidence NUMERIC(4,3) Y` 0..1 · `activation_mode VARCHAR(24) NN` explicit/inferred_low_risk · `confirmation_status VARCHAR(16) NN` confirmed/inferred/corrected/rejected · `sensitivity_level VARCHAR(16) NN` normal/sensitive/restricted (inferred activation forbidden for sensitive/restricted) · `status VARCHAR(16) NN` active/candidate/superseded/deleted · `valid_from, expires_at Y` · `supersedes_memory_id UUID Y` self composite FK · `created_at, updated_at NN`

### preference_observations
`id UUID NN PK` · `user_id UUID NN FK` · `memory_item_id, source_message_id UUID Y` composite FKs · `preference_key VARCHAR(120) NN` · `observed_value JSONB NN` · `confidence NUMERIC(4,3) Y` · `observed_at NN` · `evaluation_status VARCHAR(20) NN` pending/accepted/rejected/superseded · `created_at NN`

### planning_proposals
`id UUID NN PK` · `user_id UUID NN FK` · `agent_run_id, source_message_id UUID Y` composite FKs · `status VARCHAR(20) NN` draft/pending_approval/approved/rejected/expired/cancelled · `summary TEXT NN` · `version BIGINT NN >0` optimistic lock · `expires_at, approved_at, rejected_at Y` · `created_at, updated_at NN`
(Note: `conversation_id` and `title` from older §20 shape are not in canonical §47; conversation linkage is via `agent_run_id`/`source_message_id`. Proposals never create Tasks before approval.)

### planning_proposal_items
`id UUID NN PK` · `user_id, proposal_id UUID NN` composite FK · `item_type VARCHAR(16) NN` task/reminder · `payload JSONB NN` schema-versioned, not yet a real Task · `schema_version VARCHAR(40) NN` · `position INTEGER NN ≥0` · `validation_status VARCHAR(32) NN` valid/invalid/needs_clarification · `created_at NN`

### tasks
`id UUID NN PK` · `user_id UUID NN FK` · `title VARCHAR(240) NN` · `description TEXT Y` · `status VARCHAR(20) NN` pending/in_progress/completed/cancelled/archived · `priority SMALLINT NN` 1..5 default 3 · `start_at, due_at TIMESTAMPTZ Y` due≥start · `timezone VARCHAR(64) NN` IANA · `all_day BOOLEAN NN` · `source_type VARCHAR(24) NN` user/agent_proposal/calendar/import · `source_reference JSONB Y` versioned provenance, no fake polymorphic FK · `version BIGINT NN >0` server revision · `completed_at, deleted_at Y` · `created_at, updated_at NN`

### task_reminders
`id UUID NN PK` · `user_id, task_id UUID NN` composite FK · `remind_at TIMESTAMPTZ NN` absolute · `timezone VARCHAR(64) NN` · `status VARCHAR(16) NN` scheduled/delivered/dismissed/cancelled/failed · `delivery_channel VARCHAR(20) NN` android_local/push/in_app · `reminder_type VARCHAR(20) NN` before_due/at_start/custom · `created_by VARCHAR(16) NN` user/agent · `version BIGINT NN` · `delivered_at, dismissed_at Y` · `created_at, updated_at NN`

### task_recurrence_rules
`id UUID NN PK` · `user_id, task_id UUID NN` composite FK, `task_id` unique · `rrule VARCHAR(500) NN` RFC 5545 subset, must validate · `timezone VARCHAR(64) NN` IANA · `starts_at NN` · `ends_at Y` ≥start · `exceptions JSONB NN` default [], schema-versioned · `created_at, updated_at NN`
(Recurrence generation/DST expansion model beyond stored RRULE: **TBD, B-11**.)

### calendar_connections
`id UUID NN PK` · `user_id UUID NN FK` · `provider VARCHAR(24) NN` google (current) · `provider_account_id VARCHAR(255) Y` opaque · `account_email VARCHAR(320) Y` Google-verified email from OpenID userinfo (never client-entered hint) · `calendar_id VARCHAR(255) Y` selected-calendar pointer (architecture SS35.6); NULL until the user selects a calendar; the per-calendar sync cursor lives in calendar_sync_state.calendar_id · `status VARCHAR(16) NN` connected/expired/revoked/error · `access_token_ciphertext, refresh_token_ciphertext BYTEA Y` envelope-encrypted, key outside DB · `token_dek_ciphertext BYTEA Y` KEK-wrapped per-connection DEK of the envelope scheme (key material outside DB) · `token_key_version VARCHAR(40) Y` · `token_expires_at Y` · `granted_scopes TEXT[] NN` actually granted · `write_enabled BOOLEAN NN default false` explicit user opt-in; true only after opt-in AND Google grants the write scope · `connected_at, revoked_at Y` · `created_at, updated_at NN` · `UQ(user_id, id)` composite ownership (locked pattern).
Invariant: a selected `calendar_id` must have a corresponding `calendar_sync_state` row before synchronization begins.
(Google OAuth project/scopes/redirect: **TBD, B-06**.)

### calendar_sync_state
`id UUID NN PK` · `user_id, connection_id UUID NN` composite FK · `calendar_id VARCHAR(255) NN UQ(connection_id,calendar_id)` identifies the calendar this row's independent sync cursor belongs to (distinct from the selected-calendar pointer on the connection) · `sync_token_ciphertext BYTEA Y` encrypted · `last_synced_at Y` · `status VARCHAR(16) NN` idle/running/error/needs_full_sync · `last_error_code VARCHAR(80) Y` last sync failure code; NULL when healthy · `updated_at NN`

### calendar_sync_records
`id UUID NN PK` · `user_id, connection_id UUID NN` composite FK · `task_id UUID Y` composite FK · `remote_event_id VARCHAR(255) Y` unique-partial per connection · `UQ(connection_id, task_id)` partial WHERE `task_id IS NOT NULL` (one mapping per task per connection) · `direction VARCHAR(12) NN` to_google/from_google/bidirectional · `status VARCHAR(16) NN` pending/synced/conflict/failed/deleted · `last_synced_at Y` · `provider_version VARCHAR(255) Y` remote ETag/version · `local_version_at_sync BIGINT Y` task version at last successful sync (conflict base) · `error_code VARCHAR(80) Y` · `created_at, updated_at NN`

## Scanner, storage, sync, operations

### scanner_reports
`id UUID NN PK` · `user_id UUID NN FK` · `device_id UUID NN` composite FK (required: valid registered device) · `report_type VARCHAR(32) NN` inventory/permissions/storage/hygiene · `status VARCHAR(16) NN` queued/running/completed/partial/failed/cancelled (`partial` = degraded/incomplete scan, Appendix B.6 — never reported as completed) · `summary JSONB Y` schema-versioned · `started_at, completed_at Y` · `created_at NN`

### scanner_findings
`id UUID NN PK` · `user_id, report_id UUID NN` composite FK · `category VARCHAR(32) NN` · `severity VARCHAR(16) NN` info/low/medium/high/critical · `title VARCHAR(240) NN` · `description TEXT Y` · `evidence JSONB Y` minimal/redacted · `confidence NUMERIC(4,3) Y` · `recommendation JSONB Y` versioned suggested-action guidance (canonical name per Appendix B.6 ScannerFinding; execution requests are the separate ScannerActionRequest concept) · `status VARCHAR(16) NN` open/acknowledged/resolved/dismissed · `created_at, updated_at NN`

### storage_quotas
`user_id UUID NN PK FK→users` · `quota_bytes BIGINT Y` NULL = no per-user logical quota assigned (elastic) · `used_bytes BIGINT NN ≥0` default 0 · `reserved_bytes BIGINT NN ≥0` default 0 · `sum(used_bytes, reserved_bytes) ≤ quota_bytes IF quota_bytes IS NOT NULL` · `updated_at NN`

### storage_objects
`id UUID NN PK` · `user_id UUID NN FK` · `UQ(user_id,id)` ownership · `object_key VARCHAR(512) NN UQ` random/opaque globally unique · `original_name VARCHAR(255) Y` sanitized display name · `mime_type VARCHAR(160) Y` untrusted · `size_bytes BIGINT NN ≥0` · `checksum_sha256 CHAR(64) Y` · `status VARCHAR(20) NN` pending/active/pending_deletion/deleted/failed · `created_at, updated_at NN` · `deleted_at Y`

### storage_reservations
`id UUID NN PK` · `user_id UUID NN FK` · `expected_bytes BIGINT NN >0` · `status VARCHAR(16) NN` reserved/committed/released/expired · `expires_at NN` · `storage_object_id UUID Y` composite FK → storage_objects(user_id,id) · `created_at, updated_at NN`

### sync_operations (inbound, per device submission)
`id UUID NN PK` · `user_id, device_id UUID NN` · `operation_id UUID NN UQ(user_id,device_id,operation_id)` · `entity_type VARCHAR(40) NN` · `entity_id UUID NN` · `operation VARCHAR(16) NN` create/update/delete · `base_version BIGINT Y` version client edited · `payload JSONB NN` versioned command · `payload_schema_version VARCHAR(40) NN` · `status VARCHAR(16) NN` received/applied/conflict/rejected · `received_at NN` · `processed_at Y`

### sync_changes (outbound change log)
`id UUID NN PK` · `user_id UUID NN FK` · `change_seq BIGINT identity NN` monotonic per user, `UQ(user_id,change_seq)` · `entity_type VARCHAR(40) NN` · `entity_id UUID NN` · `entity_version BIGINT NN >0` · `operation VARCHAR(16) NN` upsert/delete · `payload JSONB Y` minimal snapshot/delta · `created_at NN`

### sync_conflicts
`id UUID NN PK` · `user_id UUID NN FK` · `device_id UUID Y` FK · `entity_type VARCHAR(40) NN` · `entity_id UUID NN` · `base_version BIGINT Y` · `server_version BIGINT NN` · `client_version BIGINT Y` · `conflicting_fields TEXT[] NN` · `server_snapshot, client_snapshot JSONB NN` safe snapshots · `status VARCHAR(16) NN` open/resolved/superseded/expired · `resolution VARCHAR(20) Y` keep_server/keep_client/manual_merge · `resolved_snapshot JSONB Y` · `resolved_at Y` · `created_at NN`

### idempotency_records
`id UUID NN PK` · `user_id UUID NN FK` · `operation_scope VARCHAR(120) NN` endpoint/command scope · `idempotency_key VARCHAR(160) NN` `UQ(user,scope,key)` · `request_hash CHAR(64) NN` canonical request hash · `status VARCHAR(16) NN` processing/completed/failed · `response_reference JSONB Y` safe reference only · `expires_at NN` · `created_at, updated_at NN`

### outbox_events (server-internal)
`id UUID NN PK` · `user_id UUID Y` null = system event · `aggregate_type VARCHAR(80) NN` · `aggregate_id UUID NN` · `event_type VARCHAR(100) NN` versioned name · `payload JSONB NN` minimal · `status VARCHAR(16) NN` pending/processing/published/failed · `attempts SMALLINT NN ≥0` · `available_at NN` · `locked_at, published_at Y` · `locked_by VARCHAR(120) Y` lease owner · `lease_expires_at TIMESTAMPTZ Y` · `last_error_code VARCHAR(80) Y` · `created_at NN`

### usage_events
`id UUID NN PK` · `user_id UUID NN FK` · `event_type VARCHAR(80) NN` · `resource VARCHAR(80) Y` · `quantity NUMERIC(20,6) Y ≥0` · `unit VARCHAR(32) Y` · `metadata JSONB Y` no sensitive content · `occurred_at, created_at NN`

### audit_events
`id UUID NN PK` · `user_id, actor_id, resource_id, request_id UUID Y` · `actor_type VARCHAR(20) NN` user/agent/system/worker · `action VARCHAR(120) NN` · `resource_type VARCHAR(80) Y` · `result VARCHAR(20) NN` success/denied/failure · `metadata JSONB Y` redacted · `occurred_at NN` append-only


## Phase 5 worker extension tables (documented additive extensions; not part of the 36 canonical section 47 tables)

These tables are owned by the background-worker infrastructure and implemented by migration `0009_worker_infrastructure`. They preserve the canonical 36-table count above and never replace `outbox_events` as the durable dispatch ledger.

#### periodic_schedules
- `name VARCHAR(100) NN PK` - `job_type VARCHAR(100) NN` - `interval_seconds INTEGER NN >0` - `timezone VARCHAR(64) NN default UTC` fixed-interval UTC schedules (no DST wall-clock ambiguity) - `payload JSONB NN` minimal static payload - `enabled BOOLEAN NN default true` - `overlap_policy VARCHAR(16) NN default skip` skip/allow - `next_run_at TIMESTAMPTZ NN` - `last_scheduled_at, last_run_at, last_completed_at TIMESTAMPTZ Y` - `last_job_id UUID Y` pointer to latest `background_jobs.id` - `last_status VARCHAR(24) Y` never/scheduled/queued/running/retry_wait/succeeded/dead_letter/cancelled/skipped_overlap - `lease_owner VARCHAR(120) Y` - `lease_expires_at TIMESTAMPTZ Y` - `created_at, updated_at NN`

#### background_jobs
- `id UUID NN PK` - `user_id UUID Y` FK to users ON DELETE SET NULL (NULL = system job) - `job_type VARCHAR(100) NN` - `queue VARCHAR(64) NN default default` - `payload JSONB NN` minimal, never secrets/tokens - `status VARCHAR(16) NN` pending/queued/running/retry_wait/succeeded/dead_letter/cancelled - `idempotency_key VARCHAR(200) Y` `UQ(job_type, idempotency_key)` preserving business-operation idempotency - `max_attempts SMALLINT NN >0` - `attempt_count SMALLINT NN >=0` - `available_at TIMESTAMPTZ NN` - `started_at, finished_at TIMESTAMPTZ Y` - `lease_owner VARCHAR(120) Y` - `lease_expires_at TIMESTAMPTZ Y` - `last_error_code VARCHAR(80) Y` - `last_error_message VARCHAR(500) Y` safe message only - `result JSONB Y` minimal safe result summary - `correlation_id VARCHAR(100) Y` - `schedule_name VARCHAR(100) Y` FK to periodic_schedules.name SET NULL - `scheduled_for TIMESTAMPTZ Y` - `created_at, updated_at NN`

#### job_attempts
- `id UUID NN PK` - `job_id UUID NN` FK to background_jobs.id ON DELETE CASCADE - `attempt_no SMALLINT NN >0` `UQ(job_id, attempt_no)` - `worker_id VARCHAR(120) Y` - `outcome VARCHAR(16) NN` started/succeeded/failed/timed_out/cancelled - `error_code VARCHAR(80) Y` - `error_message VARCHAR(500) Y` safe only - `started_at NN` - `finished_at TIMESTAMPTZ Y` - `created_at NN`

#### job_dead_letters
- `id UUID NN PK` - `job_id UUID NN` FK to background_jobs.id ON DELETE CASCADE - `job_type VARCHAR(100) NN` - `queue VARCHAR(64) NN` - `correlation_id VARCHAR(100) Y` - `outbox_event_id UUID Y` originating dispatch identity - `failure_code VARCHAR(80) NN` - `failure_message VARCHAR(500) Y` safe only - `attempts SMALLINT NN >=0` - `status VARCHAR(16) NN` open/reprocessed/discarded; one open record per job via partial unique index - `dead_lettered_at NN` - `reprocessed_at TIMESTAMPTZ Y` - `reprocessed_by VARCHAR(120) Y` - `reprocess_count SMALLINT NN` - `created_at NN`

## Phase 6 Gmail extension tables (documented additive extensions; not part of the 36 canonical section 47 tables)

These tables are owned by the Phase 6 Gmail integration and implemented by migration `0010_gmail_integration`. They preserve the canonical 36-table count above, never replace a canonical core table, and are validated separately by `test_schema_parity_postgres.py` (`PHASE6_EXTENSION_TABLES`). Unexpected undocumented tables still fail parity validation.

## Phase 7 SMS Intelligence extension tables (documented additive extensions; not part of the 36 canonical section 47 tables)

These tables are owned by the SMS Intelligence feature and implemented by migration `0011_sms_intelligence` (following migration `0010_gmail_integration`). Raw SMS bodies never reach the backend — there are no backend tables for raw SMS text. They store only the user-authored rule specification, per-rule match/execution history metadata (fingerprints/summaries, never bodies), and user feedback. The canonical 36-table count is preserved and they are validated separately by `test_schema_parity_postgres.py` (`PHASE7_EXTENSION_TABLES`). Unexpected undocumented tables still fail parity validation.

#### sms_monitoring_rules
- `id UUID NN PK` - `user_id UUID NN` FK→users(id) (`fk_sms_monitoring_rules_user`, ON DELETE CASCADE) - `UQ(user_id, id)` composite ownership (locked pattern) - `name VARCHAR(255) NN` - `status smsrulestatus NN` PostgreSQL enum (`proposed`, `approved`, `active`, `paused`, `failed`, `deleted`); `approved` means user-approved and waiting for device installation acknowledgement, never `active` before the device confirms - `spec_json TEXT NN` canonical camelCase rule spec (`SmsRuleCodec`): ruleId, name, status, senderCondition, contentConditions, schedule, actions, executionLocation, version; contains rule configuration only, no SMS bodies or OTPs - `version INTEGER NN` optimistic lock (incremented on every rule edit) - `last_execution_at TIMESTAMPTZ Y` - `match_count INTEGER NN` - `created_at, updated_at TIMESTAMPTZ NN` - indexes `ix_sms_monitoring_rules_user_id`, `ix_sms_monitoring_rules_user_status`

#### sms_monitoring_history
- `id UUID NN PK` - `user_id, rule_id UUID NN` composite FK→sms_monitoring_rules(user_id, id) (`fk_sms_monitoring_history_rule`, ON DELETE CASCADE) - `UQ(user_id, id)` - `message_fingerprint VARCHAR(64) NN` truncated SHA-256 fingerprint only (never a raw body) - `received_at TIMESTAMPTZ NN` - `outcome VARCHAR(50) NN` matched/not_matched/skipped_sensitive/error - `matched_at TIMESTAMPTZ Y` - `extraction_summary TEXT NN` safe structured summary (no bodies/OTPs) - `notification_sent BOOLEAN NN` - `proposal_created BOOLEAN NN` - `proposal_id UUID Y` - indexes `ix_sms_monitoring_history_user_id`, `ix_sms_monitoring_history_rule_id`, `ix_sms_monitoring_history_message_fingerprint`

#### sms_extraction_feedback
- `id UUID NN PK` - `user_id, match_id UUID NN` composite FK→sms_monitoring_history(user_id, id) (`fk_sms_extraction_feedback_match`, ON DELETE CASCADE) - `feedback_type VARCHAR(50) NN` useful/not_relevant/wrong_sender/wrong_classification/threshold_correction - `feedback_note TEXT Y` user note only (raw SMS must never be pasted here) - `created_at TIMESTAMPTZ NN` - indexes `ix_sms_extraction_feedback_user_id`, `ix_sms_extraction_feedback_match_id`

#### gmail_connections
- `id UUID NN PK` - `user_id UUID NN` FK→users(id) (`fk_gmail_connections_user`) - `UQ(user_id, id)` composite ownership (locked pattern) - `provider VARCHAR(24) NN default 'gmail'` - `provider_account_id VARCHAR(255) Y` opaque Google account identifier used for ownership uniqueness - `account_email VARCHAR(320) Y` Google-verified email from OpenID userinfo (never client-entered hint) - `status VARCHAR(16) NN default connected` connected/expired/revoked/error - `access_token_ciphertext BYTEA Y` AES-256-GCM envelope-encrypted, key material outside DB - `refresh_token_ciphertext BYTEA Y` AES-256-GCM envelope-encrypted - `token_dek_ciphertext BYTEA Y` KEK-wrapped per-connection DEK (same envelope scheme as `calendar_connections`) - `token_key_version VARCHAR(40) Y` - `token_expires_at TIMESTAMPTZ Y` - `granted_scopes TEXT[] NN default '{}'` actually granted by Google (JSON on SQLite test via `with_variant`) - `write_enabled BOOLEAN NN default false` explicit user opt-in; true only after opt-in AND Google grants the write scope - `connected_at TIMESTAMPTZ Y` - `revoked_at TIMESTAMPTZ Y` - `history_id VARCHAR(255) Y` last durably persisted Gmail History API checkpoint (advanced only after the associated batch is persisted) - `last_synced_at TIMESTAMPTZ Y` - `last_error_code VARCHAR(80) Y` - index `ix_gmail_connections_user_id`
- Index: `ix_gmail_connections_user_id` on `(user_id)`. Ownership: one Gmail connection per Google account per user (`provider_account_id`).

#### gmail_sync_state
- `id UUID NN PK` - `user_id, connection_id UUID NN` composite FK→gmail_connections(user_id, id) (`fk_gmail_sync_state_user`) - `calendar_id VARCHAR(255) NN` label identifying the independent sync cursor this row owns (schema parity with the calendar sync pattern) - `sync_token_ciphertext BYTEA Y` encrypted - `last_synced_at TIMESTAMPTZ Y` - `status VARCHAR(16) NN default idle` idle/running/error/needs_full_sync - `last_error_code VARCHAR(80) Y` last sync failure code; NULL when healthy - `updated_at TIMESTAMPTZ NN` - `UQ(connection_id, calendar_id)` - index `ix_gmail_sync_state_user_id`

(Google OAuth project/consent/scopes/redirect configuration: **TBD, B-06**. Local verification uses deterministic test doubles; no live Google OAuth/API call is claimed.)

## Phase L-13 phone-authentication extension table (documented additive extension; not part of the 36 canonical section 47 tables)

This table is owned by phone-number (OTP) authentication and implemented by migration `0013_otp_challenges` (descending from `0011_sms_intelligence`; a merge migration is required when `0012_research_engine` from the search branch is also merged). It preserves the canonical 36-table count and never replaces `users`, `devices`, or `sessions`. The raw OTP is never stored — only an HMAC-SHA-256 digest; the phone number is stored as a keyed HMAC fingerprint, and the canonical E.164 number lives in `users.phone_e164`. Because a user is created only after a successful verification, this table is intentionally not tenant-owned (no `user_id`).

#### otp_challenges
- `id UUID NN PK` - `phone_fingerprint VARCHAR(64) NN` keyed HMAC-SHA-256 of the canonical E.164 phone (never the plaintext number; not reversible without the server secret) - `otp_digest VARCHAR(64) NN` HMAC-SHA-256 of the raw OTP bound to the challenge id (raw OTP never stored) - `attempt_count SMALLINT NN default 0` `CHECK attempt_count >= 0 AND attempt_count <= max_attempts` - `max_attempts SMALLINT NN > 0` - `status VARCHAR(16) NN default pending` PostgreSQL enum `otpchallengestatus`: pending/sending/sent/verified/expired/failed/cancelled - `correlation_id UUID NN UQ` opaque public challenge reference returned to the client - `purpose VARCHAR(32) NN default login` - `created_at TIMESTAMPTZ NN` - `expires_at TIMESTAMPTZ NN` `CHECK expires_at > created_at` - `sent_at TIMESTAMPTZ Y` provider-accepted time - `resend_after TIMESTAMPTZ Y` earliest allowed resend - `verified_at TIMESTAMPTZ Y` single-use consumption time - `request_metadata TEXT Y` minimal anti-abuse metadata (e.g. client IP); never OTP/tokens - indexes `ix_otp_challenges_phone_fingerprint_status`, `ix_otp_challenges_created_at`

