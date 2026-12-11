# Hamsafar — Canonical State Machines (C-04, C-07, C-08)

Sources: §§55–76 (rank 4) + §47 status sets (rank 3) prevail over older §5/§20 shapes (F.1). Terminal = no outgoing transitions except supersede/archive bookkeeping noted. Any transition not listed is invalid → `409 CONFLICT` (domain) and must be audited; never silently coerced.

## 1. Agent Run (`agent_runs.status`) — canonical §58.1

Pipeline states (§58.1, rank 4 — prevail over the shorter §50 set): `queued` → `loading_context` → `calling_model` → `parsing_model_output` → `validating_tool_call` → `policy_evaluation` → (`awaiting_confirmation` | `awaiting_device` | `executing_backend_tool`) → `processing_tool_result` → `calling_model` (bounded follow-up) → `completed`.
Terminal alternatives: `failed`, `cancelled`, `timed_out`, `rejected`, `blocked`, `needs_user_input` (plus `completed`). All names fit the §47 `VARCHAR(24)` column.
Rules (§58.2): every transition goes through one service with compare-and-set/row lock; invalid transitions are rejected (e.g. `completed -> running`); every important transition writes an `agent_run_event` with increasing sequence; terminal state is immutable — re-execution creates a **new Run correlated to the previous one**.
Clarification vs confirmation (§58 note): `awaiting_confirmation` (run state) authorizes one specific action and is distinct from a clarification question; a clarification must never be recorded as a Tool Invocation confirmation. A clarification need ends the run in `needs_user_input`; the user's answer starts a new correlated Run (§58.2) — the §69 `POST /agent/runs/{run_id}/messages` endpoint applies to follow-up turns on non-terminal runs. (Intra-rank tension with the §65 "keep waiting_for_user" proposal is logged as ARCH-CONFLICT-12 in the matrix.)
Cancel: `POST /agent/runs/{id}/cancel` from any non-terminal state → `cancelled`, `finished_at` set, `run.cancelled` event; in-flight invocation asked to cancel; late tool results recorded as attempts only.
Retry: no in-place retry of terminal runs; recovery = DB-persisted state + SSE replay (SSE_CONTRACT.md); expired/unresumable → snapshot via `GET /agent/runs/{id}`.
Note: run-level `awaiting_confirmation` ≠ invocation-level `awaiting_confirmation` (§7) — same word, different machines.

## 2. Proposal (`planning_proposals.status`)

States (§47): `draft`, `pending_approval`, `expired`, `approved`, `rejected`, `cancelled`.

| From | To | Trigger |
|---|---|---|
| draft | pending_approval | proposal presented to user |
| pending_approval | approved | user approves (version-checked) → atomic Task+Reminder creation (§6 tx 2) |
| pending_approval | rejected | user rejects |
| draft/pending_approval | expired | `expires_at` passed (lazy check on read + sweep) |
| draft/pending_approval | cancelled | user/system cancels before decision |

Terminal: `approved`, `rejected`, `expired`, `cancelled`. Invalid: deciding an expired/terminal proposal; approving with stale `version` → `412`. Expiry duration: TBD (product policy, not invented).

## 3. Confirmation (`pending_confirmations.status`)

States: `pending`, `approved`, `rejected`, `expired`, `cancelled`.

- `pending → approved|rejected` only via decision endpoint, only while `now < expires_at`, only if `bound_input_hash == tool_invocations.input_hash`, only by the owning user/device context. Decision is one-time; second decision → `409`.
- `pending → expired` on expiry. `pending → cancelled` when run cancelled or invocation superseded.
- Terminal: all except `pending`. Retry: none — a fresh invocation (new confirmation) is required after reject/expire.

## 4. Task (`tasks.status`)

States (§47): `pending`, `in_progress`, `completed`, `cancelled`, `archived`. (Older §20 `todo` is superseded.)

| From | To |
|---|---|
| pending | in_progress, completed, cancelled |
| in_progress | completed, cancelled, pending (reopen, versioned mutation) |
| completed | archived |
| cancelled | archived |
| any non-terminal | archived only via completed/cancelled (no direct pending→archived) |

Terminal: `archived` (completed/cancelled are domain-terminal but archivable). Delete = tombstone + `deleted_at`, propagates via sync; delete-vs-edit conflict → user decision (SYNC_CONTRACT.md). All transitions are version-checked mutations.

## 5. Reminder (`task_reminders.status`)

States (§47): `scheduled`, `delivered`, `dismissed`, `cancelled`, `failed`. (Older §20 proposed/fired/snoozed shapes superseded; snooze = new `remind_at` mutation + version bump, not a status.)

| From | To | Trigger |
|---|---|---|
| scheduled | delivered | delivered exactly-once per (reminder_id, version) — device dedupes by id+version |
| scheduled | dismissed | user dismisses (local-first, syncs) |
| scheduled | cancelled | task cancelled/deleted or reminder deleted |
| scheduled | failed | delivery attempt exhausted retries (channel-specific) |
| delivered | dismissed | user dismisses after delivery |

Terminal: `dismissed`, `cancelled`, `failed` (failed may be re-scheduled only by explicit user/system mutation creating a new scheduled version). Retry: delivery retry must be idempotent — duplicate notification for same (id, version) is suppressed on device.

## 6. Sync operation (`sync_operations.status`, `sync_conflicts.status`, Room outbox)

Server operation states: `received → applied | conflict | rejected`. `received` is transient within the push transaction; `applied/conflict/rejected` are terminal for that `operation_id` (a corrected resend uses a new operation with `base_version` refreshed — retry of the same operation_id returns the recorded outcome, never re-applies).
Conflict states: `open → resolved | superseded | expired`; resolution ∈ keep_server/keep_client/manual_merge, recorded as a versioned mutation.
Android outbox states (D.7.2): `pending`, `in_flight`, `retry_wait`, `blocked_auth`, `blocked_conflict`, `completed`, `permanently_failed`, `cancelled`. Retry: network/5xx/429 → backoff with jitter + `Retry-After`; 4xx validation/forbidden → `permanently_failed` after recording, never blind retry; one poison operation must not block other entities.

## 7. Tool execution (`tool_invocations.status` + attempts)

Invocation states (§69, canonical): `queued`, `dispatched`, `accepted`, `running`, `awaiting_confirmation`, `succeeded`, `failed`, `denied`, `expired`, `cancelled`.

| From | To | Meaning |
|---|---|---|
| queued | dispatched | dispatcher routed to backend worker or device |
| dispatched | accepted | executor (worker/device) acknowledged |
| accepted | running | execution started (attempt row opened) |
| queued/dispatched/accepted | awaiting_confirmation | Policy requires confirmation before execution |
| awaiting_confirmation | queued | approved (valid, unexpired, hash-bound) → re-queued for dispatch |
| awaiting_confirmation | denied | rejected by user or Policy |
| awaiting_confirmation | expired | confirmation TTL passed |
| running | succeeded | output validated against output schema |
| running | failed / denied | execution error / policy or permission denied mid-flight |
| queued…running | cancelled | run cancelled |
| running | expired | timeout exceeded (attempt outcome=timeout) |

Terminal: `succeeded`, `failed`, `denied`, `expired`, `cancelled`.
Attempts (`tool_execution_attempts.outcome`: started/succeeded/failed/timeout/cancelled) are the retry ledger: retry = new attempt on same invocation only where the tool manifest declares idempotent/retryable; non-idempotent tools never auto-retry after `running` uncertainty — result must be reconciled via device result submission or marked failed. Recovery: on restart, `dispatched/accepted` backend invocations are re-driven from DB state; device invocations await result or expire by timeout.
Invalid: any transition by a non-owning device/user; result submission against terminal invocation → recorded as rejected attempt, state unchanged.
