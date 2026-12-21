# Hamsafar — Sync Contract (C-06)

Sources: §§38, 46–53, Appendix D.7, §47 sync tables. Endpoints: `POST /sync/bootstrap`, `POST /sync/push`, `POST /sync/pull`, `POST /sync/conflicts/{conflict_id}/resolve` (OPENAPI.yaml).

## 1. Model

One shared Sync Engine; features only append domain changes to the outbox (D.7.1). Server change log: `sync_changes` (per-user monotonic `change_seq`). Inbound submissions: `sync_operations` (unique `(user_id, device_id, operation_id)`).

## 2. Outbox operation structure (canonical union of §47 + D.7.2)

`operation_id (UUID, fixed at creation, never regenerated on retry)`, `account_id` (=server `user_id` resolved from token, never client-asserted for authorization), `device_id`, `entity_type`, `entity_id`, `operation` ∈ create/update/delete, `payload`, `payload_schema_version`, `base_version` (server version the client edited; null only for create of new UUID), `created_at`, `attempt_count`, `next_attempt_at`, `state`.

Android states: `pending`, `in_flight`, `retry_wait`, `blocked_auth`, `blocked_conflict`, `completed`, `permanently_failed`, `cancelled`. Server states: `received`, `applied`, `conflict`, `rejected` (terminal for that operation_id).

Rules: entity write + outbox insert in one Room transaction; push uses `Idempotency-Key` semantics via `operation_id`; server checks payload hash — same key + different payload → `409 IDEMPOTENCY_KEY_REUSED`; retry of a recorded operation returns its recorded outcome without re-applying.

## 3. Push

`POST /sync/push {device_id, operations[]}` → per-operation results `{operation_id, status: applied|conflict|rejected, entity_version?, conflict_id?, error_code?}`. Batch is NOT all-or-nothing: each operation applies in its own server transaction (entity + `sync_changes` + version bump + operation record). A poison operation fails alone and is recorded; it must not block other entities. Auth: device must belong to caller; operations for other users' entities → `rejected` (and ownership violations audited), never applied.
No Last-Write-Wins: stale `base_version` vs current server `version` → conflict path (§5), except the auto-mergeable cases in §5.

## 4. Pull and cursor

`POST /sync/pull {cursor?, limit}` → `{changes[], next_cursor, has_more}` where a change = `{change_seq, entity_type, entity_id, entity_version, operation: upsert|delete, payload}`.
- Cursor is opaque to clients; internally it encodes the last committed `change_seq` for that user (plus schema/stream tagging). Format is server-owned; clients must not parse it.
- Client commits a page to Room **and** advances `sync_cursors` only after the whole page transaction succeeds (processed markers in same transaction, D.7.3). Re-delivered changes dedupe by (entity_id, entity_version)/event_id.
- Server deletes (tombstones) arrive as `operation: delete` changes; local physical removal follows retention rules, so a later pull cannot resurrect deleted data.
- Expired/invalid cursor → `409 CURSOR_EXPIRED`; client re-bootstraps (`/sync/bootstrap` + snapshot pull from beginning) **without** wiping local data: pending outbox operations are preserved and re-checked against fresh server versions (D.7.3). Cursor retention window length: **TBD** (operational, C-12).

## 5. Conflicts

Representation: `sync_conflicts` row {entity_type, entity_id, base_version, server_version, client_version, conflicting_fields[], server_snapshot, client_snapshot, status, resolution?, resolved_snapshot?}. Presented to client in push result (`conflict_id`) and via pull/list read models.
Auto-mergeable (no user choice): disjoint-field edits, independent preferences, additions with distinct UUIDs.
User-decision required: same-field time/date changes, recurrence/timezone changes, delete-vs-edit, conflicting completion/cancel, reminder time/meaning changes (D.7.4, ARCH-CONFLICT-03).
Resolution: `POST /sync/conflicts/{id}/resolve {resolution: keep_server|keep_client|manual_merge, merged_payload?, expected_server_version}` writes a **new versioned mutation** (never edits history) and a normal `sync_changes` entry. Resolving a non-open conflict → `409`.

## 6. Retry/offline/auth behaviour

- Network errors, 5xx, timeouts: exponential backoff + jitter with attempt/time ceiling (**values TBD**, operational policy — not invented here).
- 429: honour `Retry-After`. 401: single-flight token refresh, then retry; refresh failure → re-login, outbox kept (`blocked_auth`).
- 4xx validation/forbidden: recorded, surfaced, not blindly retried (`permanently_failed` after recording).
- Scheduling respects connectivity/foreground/battery (SyncScheduler, D.7.1); SyncCoordinator serializes push/pull per device so they cannot race.

## 7. Calendar provider synchronization (implemented)

- Claiming: `calendar_sync_state` is claimed per `(connection_id, calendar_id)` with a compare-and-set `UPDATE ... WHERE status = <observed>`. A concurrent claim loses the CAS and returns `409 SYNC_IN_PROGRESS`; two syncs for the same calendar never run in parallel.
- Stale claim recovery: a `running` claim older than the claim-stale window is reclaimable; the CAS is retried against the stale row. Completion releases the claim to `idle` (or `error` with `last_error_code`).
- Provider event identity: each pushed Task stores `calendar_sync_records.remote_event_id`, `provider_version` (ETag) and `local_version_at_sync`. Before creating, the backend searches Google events by the private extended property `hamsafar_task_id=<task id>` and adopts an existing event, so retries and partial failures never duplicate events. `remote_event_id` is unique per connection (partial index).
- Write gating: outbound writes require both `write_enabled` and the write scope; otherwise the record fails/`write_blocked` and no Google write occurs. The backend enforces this on every write.
- Cursor persistence: the Google sync token is stored in `calendar_sync_state.sync_token_ciphertext` only after the whole page is applied and the session commits. A failure rolls the page back, so the next sync re-fetches instead of skipping changes.
- External deletions set the record to `deleted` with `error_code=external_deleted`; the local Task is preserved until the user decides.
- Conflicts: an ETag mismatch marks the record `conflict`. The user resolves through `POST /calendar/connections/{id}/records/{record_id}/resolve` with `keep_local|keep_remote|delete_local|keep_deleted`; `keep_local` requires write enablement. Nothing is overwritten silently.
- Recurrence mapping: the Hamsafar RRULE is written as `RRULE:<canonical>` plus one `EXDATE` per exception (`TZID` for timed events, `VALUE=DATE` for all-day). Rescheduled occurrences are excluded and the detached-instance limitation is recorded in the `hamsafar_reschedules` private extended property. Unsupported inbound rules are recorded as `unsupported_recurrence`, never silently simplified.

## 8. Recurrence operations and direct-server identity (implemented)

- Recurrence rules are server-owned (`task_recurrence_rule` changes arrive through pull). Android creates/updates/deletes them through the dedicated recurrence endpoints, not `/sync/push`.
- `POST /planner/tasks/{task_id}/recurrence` requires `Idempotency-Key`. The backend scopes idempotency to `planner.recurrence.create:{task_id}`: same key + same payload replays the recorded response; same key + changed payload returns `409`.
- Android persists each logical create as an outbox row (`entity_type=task_recurrence_rule`, `operation=create_recurrence`, canonical payload fingerprint in the payload) before the HTTP call. A retry, including after process restart, reuses that row's `operation_id` as the key; a 2xx marks it `completed`; a changed payload allocates a new row/key. These rows are never pushed to `/sync/push`.
- `PATCH`/`DELETE` recurrence require `expected_version` (body/query); mismatch returns `412 PRECONDITION_FAILED`. Migration `0006_recurrence_version` supplies the rule `version`/`updated_at` used for this check.
