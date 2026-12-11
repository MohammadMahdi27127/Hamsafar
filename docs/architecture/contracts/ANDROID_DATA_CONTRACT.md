# Hamsafar — Android Data Contract (C-06, C-07, C-09)

Sources: Appendix D.4/D.7 (local schema + sync), §47 (server), OPENAPI DTOs. Design-only: no Room code exists yet; package identity/versions TBD (B-08).

## 1. Identity model

- Syncable entities use the **same UUID end-to-end**, generated on device (enables offline create). No separate local-id namespace: `local_tasks.task_id == tasks.id`.
- Every local row carries `account_id` (the owning user). After logout/account switch, previous account data must never leak into the next account (D.4.1); account-scoped purge/retention on switch is a sync-engine responsibility, exact UX TBD.
- Server-only concepts (sessions, token history, quotas, server outbox/audit/usage) have no Room mirror. Tokens live only in Keystore-backed storage, never in Room.

## 2. Room entity mapping (D.4.2 → PostgreSQL/API)

| Room table | PostgreSQL source | Sync fields (extra local cols) | Notes |
|---|---|---|---|
| `local_account_state` | devices/sessions (derived) | account_id, active_device_id, auth_state, last_sync_at | no raw token |
| `local_conversations` | conversations | server_version, local_revision, sync_state, deleted_at | |
| `local_messages` | conversation_messages | server_version (per §47 messages have no `version`; sync uses change_seq payload), delivery_state, expires_at≡retention_until | raw content purged per retention; structured copy must not resurrect purged raw text |
| `local_agent_runs` | agent_runs | last_event_id (SSE resume), started/completed | status mirrors server enum |
| `local_agent_events` | agent_run_events | received_at; unique(run_id, sequence) | redacted payload only; retention bounded (value TBD, C-05) |
| `local_tasks` | tasks | server_version≡version, sync_state, tombstone | offline source of truth until server accepts |
| `local_reminders` | task_reminders | notification_id (device-local), server_version≡version | delivery dedupe by (id, version) |
| `local_planning_proposals` | planning_proposals (+items) | server_version≡version | proposal ≠ task locally either |
| `local_scanner_sessions` | scanner_reports | sync_state | raw local data stays local by default (B.11) |
| `local_scanner_findings` | scanner_findings | sync_state; evidence_minimal | full paths/raw lists never leave device |
| `local_tool_invocations` | tool_invocations | result_redacted, expires_at (confirmation) | lifecycle per STATE_MACHINES §7 |
| `local_pending_confirmations` | pending_confirmations | payload_hash≡bound_input_hash, target_fingerprint, decision | decision binds hash shown to user |
| `local_tool_grants` | tool_grants | — | never substitutes OS permission check |
| `sync_outbox` | sync_operations (inbound) | see SYNC_CONTRACT.md §2 | entity+outbox in one Room transaction |
| `sync_cursors` | sync_changes.change_seq | stream_name, cursor, updated_at | one cursor per stream |
| `processed_server_events` | (dedupe marker) | unique(event_id) | written in same transaction as applying change |
| `local_preferences` | user_preferences (non-sensitive only) | — | sensitive prefs stay server/Keystore policy TBD |
| `local_access_snapshot` | none (device capability matrix) | capability, status, checked_at, explanation_code | snapshot only; re-checked at execution time |

## 3. Local storage conventions

- Times: UTC epoch millis or normalized ISO-8601 in DB; IANA timezone stored in its own column. Naive local time is never stored as an instant (D.4.1).
- Enums stored as stable strings/versioned codes, never ordinals.
- Tombstone first: syncable delete creates tombstone; physical delete only after sync acknowledgement + retention. No `fallbackToDestructiveMigration` in release; versioned migrations with migration tests (D.4.4).
- Indexes (D.4.3): `local_messages(conversation_id, created_at)`, `local_tasks(account_id, status, due_at)`, `local_reminders(status, trigger_at)`, `local_scanner_findings(session_id, severity, detected_at)`, `local_tool_invocations(status, created_at)`, `sync_outbox(state, created_at)`, unique `processed_server_events(event_id)`, unique `local_agent_events(run_id, sequence)`.
- Multi-table dependent writes run in Room transactions. Cleanup via periodic batched Worker, coordinated with active sync (D.4.4).

## 4. DTO mapping rules

- Wire DTO field names = PostgreSQL column names (snake_case in JSON per OPENAPI.yaml). Kotlin mapping is a mechanical rename; no semantic field invention.
- `version` (server revision) ↔ Room `server_version`; `local_revision` is device-only optimistic counter, never sent as authority.
- Timestamps: RFC 3339 strings on wire ↔ epoch/ISO in Room + separate IANA column.
- Passwords/tokens/OTPs: never in DTOs beyond auth endpoints, never in Room, never logged.
- Unknown enum values from server: surfaced as unsupported state in UI, never crash-coerced to a default success (Scanner UI states pattern, B.12/D).

## 5. Offline behaviour

Room is the UI source of truth offline. Mutations append to `sync_outbox` in the same transaction. Scanner local execution does not require live backend connection (tool `supports_offline` in manifest). Reminders fire locally and reconcile with server state idempotently. 401 → single-flight refresh → retry once; refresh failure → re-login flow, outbox retained (states in SYNC_CONTRACT.md).
