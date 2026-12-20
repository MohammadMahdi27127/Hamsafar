# Hamsafar — Cross-Contract Consistency Matrix (Phase 1)

Scope: one consistency review over all Phase-1 artifacts (per task §13). Canonical wins are decided solely by F.1 precedence; every place the precedence rule had to choose between two textual variants is listed in §3 for architect ratification — no silent invention.

## 1. Shared vocabularies — verified identical everywhere

| Dimension | Canonical value | Consistent across |
|---|---|---|
| IDs | UUID; same UUID device↔server (`id`, `*_id`); `installation_id` unique per (user, device) | DB, API, Room, Sync |
| Timestamps | `TIMESTAMPTZ` DB; RFC 3339+offset wire; UTC epoch/ISO in Room; IANA `timezone` column separate; naive instant rejected | all |
| Pagination | cursor + `limit` default 30/max 100; stable `(created_at,id)`/`(updated_at,id)`; page shape `{items,next_cursor}` | API, DB (change_seq), Room indexes |
| Error envelope | `{error:{code,message,details?,retryable,request_id}}`; codes: VALIDATION_ERROR, UNAUTHENTICATED, FORBIDDEN, NOT_FOUND, CONFLICT, PRECONDITION_FAILED, IDEMPOTENCY_KEY_REUSED, RATE_LIMITED, DEPENDENCY_UNAVAILABLE, RUN_NOT_RESUMABLE, CURSOR_EXPIRED, INTERNAL_ERROR (+ per-endpoint domain codes) | API ↔ SSE pre-stream errors ↔ sync results (`error_code`) |
| Error→HTTP | 400/401/403/404/409/412/422/429(+Retry-After)/5xx as in OPENAPI header | all REST |
| Versioning | `version`/`resource_version`/`ETag "<id>:<version>"`; `expected_version`/`If-Match`; `base_version` in sync; `entity_version` in change log; payload `schema_version`s | DB ↔ API ↔ Room (`server_version`) ↔ Sync |
| Idempotency | `Idempotency-Key` scoped `(user_id, operation_scope, key)` + canonical `request_hash`; same key+same hash→recorded response; same key+diff hash→409 IDEMPOTENCY_KEY_REUSED; sync additionally by `operation_id`; runs accept legacy `client_message_id` alias | API §4.1 ↔ DB `idempotency_records` ↔ Sync push ↔ runs (`Idempotency-Key` / legacy `client_message_id`) |
| Ownership | `user_id` from token only; composite FKs `(id,user_id)`; other-user resource → 404; device must own invocation/results | DB ↔ API ↔ Sync ↔ Android |
| Enums (strings, never ordinals) | Run (§58.1): queued/loading_context/calling_model/parsing_model_output/validating_tool_call/policy_evaluation/awaiting_confirmation/awaiting_device/executing_backend_tool/processing_tool_result/completed + terminal failed/cancelled/timed_out/rejected/blocked/needs_user_input. Invocation: queued/dispatched/accepted/running/awaiting_confirmation/succeeded/failed/denied/expired/cancelled. Confirmation: pending/approved/rejected/expired/cancelled. Proposal: draft/pending_approval/approved/rejected/expired/cancelled. Task: pending/in_progress/completed/cancelled/archived. Reminder: scheduled/delivered/dismissed/cancelled/failed. Sync op: received/applied/conflict/rejected; conflict res: keep_server/keep_client/manual_merge. Risk: low/medium/high/critical. Target: backend/android | DB §47 ↔ OPENAPI ↔ TOOL_JSON_SCHEMA ↔ STATE_MACHINES ↔ Room |
| SSE | wire envelope (§68.1) {event_id(opaque)=SSE id, run_id, sequence, type(§68.2 closed set), created_at, data} mapped to DB columns {id, run_id, sequence_no, event_type, created_at, payload}; Last-Event-ID=event_id or sequence cursor mapped to stored sequence; expired retention→replay_gap semantics (409 RUN_NOT_RESUMABLE) + snapshot | SSE_CONTRACT ↔ OPENAPI SseEvent ↔ DB agent_run_events ↔ Room local_agent_events |
| Timezone fields | `users.timezone`, `tasks.timezone`, `task_reminders.timezone`, `task_recurrence_rules.timezone`, `conversation_messages.event_timezone` — all IANA `VARCHAR(64)` | all |

## 2. Requirement traceability (Requirement → Contract → Module → Acceptance test)

IDs R-01..R-12 from `docs/architecture/CONTRACT_TRACEABILITY.md` (Phase 0).

| Req | Contract artifact | Module(s) | Acceptance test (defined at contract level; implementation in later phases) | Status |
|---|---|---|---|---|
| R-01 | DATABASE_CONTRACT, ERD, DATA_DICTIONARY (C-01) | DB design | schema validation vs §47 (36 tables, composite FKs, checks) | LOCKED |
| R-02 | OPENAPI.yaml (C-02) | API design | OpenAPI 3.1 parse + DTO/codegen check vs Backend/Android | PROVISIONAL (B-04 provider fields) |
| R-03 | TOOL_JSON_SCHEMA.json (C-03) | Tool registry | manifest validation, dispatch/schema-reject tests | LOCKED |
| R-04 | STATE_MACHINES §1,§7 (C-04) | Agent runtime | state-transition + recovery tests | LOCKED |
| R-05 | SSE_CONTRACT (C-05) | SSE layer | replay/gap/Last-Event-ID tests | LOCKED; heartbeat/replay-retention TBD |
| R-06 | ANDROID_DATA_CONTRACT, SYNC_CONTRACT (C-06) | Sync/Room | sync + conflict + offline tests | LOCKED |
| R-07 | STATE_MACHINES §3,§7 + TOOL confirmation_policy (C-07) | Policy/UX | policy enforcement, denial, hash-binding, expiry tests | LOCKED; grant allowlist TBD-B10 |
| R-08 | STATE_MACHINES §2,§4,§5 + DB planner tables (C-08) | Planner | approval-transaction, DST/timezone, conflict tests | LOCKED; recurrence expansion TBD-B11 |
| R-09 | Scanner parts of DB/API/Android (C-09) | Scanner | capability matrix vs API level; permission-denied≠healthy tests | PROVISIONAL (B.14 open items) |
| R-10 | Auth parts of OPENAPI/DB (C-10) | Auth | token rotation/reuse/device-binding tests | LOCKED shape; strategy TBD-B12 |
| R-11 | Storage parts (C-11) | Storage | quota/reservation tests — **cannot be written until provider config known** | BLOCKED (B-01/B-03) |
| R-12 | (no artifact; deployment TBD) (C-12) | Infrastructure | restore test — **not yet traceable** | BLOCKED (B-01..B-09) |

Not yet traceable to acceptance tests: R-11, R-12 (blocked by infrastructure decisions); sub-items: SSE heartbeat/replay-retention values (C-05), sync retry ceilings + cursor retention (C-06 operational values), proposal expiry duration (C-08 product value), scanner retention/thresholds (C-09/B.14), storage upload flows beyond wildcard (C-11). Each is marked TBD at its point of use rather than guessed.

## 3. Conflicts found in source texts and canonical resolutions (F.1 precedence)

New Phase-1 findings (append to ARCH-CONFLICT-01..05; all need architect ratification, none blocks other contracts):

| ID (proposed) | Conflict | Canonical choice here | Basis |
|---|---|---|---|
| ARCH-CONFLICT-06 | Tool result path: `POST /agent/tool-invocations/{id}/result` (§5.3/App A) vs `POST /agent/devices/{device_id}/results` (§69 table); §69 prose also mentions the former form | §69 table form (device-scoped) in OPENAPI; former form listed as superseded alias | F.1 rank 4 > 5 |
| ARCH-CONFLICT-07 | Confirmation path: `POST /agent/confirmations/{id}/decision` (§5/App A) vs `POST /agent/invocations/{id}/confirm|reject` (§69) | §69 forms; confirmation row resolved via invocation (unique FK) | rank 4 > 5 |
| ARCH-CONFLICT-08 | SSE envelope + event names: §5.2 (`event_type/sequence_no/payload`, `agent.*`) vs §68.1–68.2 (`type/sequence/data`, closed set `run.accepted…run.heartbeat`) | §68.1/68.2 wire envelope+names; DB column names retained via explicit mapping; §5.2 forms listed as superseded aliases | rank 4 > 5 |
| ARCH-CONFLICT-09 | Enum drift in older §20: proposal `awaiting_approval`, task `todo`, reminder `proposed/fired/snoozed` vs §47 sets | §47 sets everywhere | rank 3 > 8 |
| ARCH-CONFLICT-10 | Agent run paths §5.1 (`/runs/{id}`) vs §69 (`/agent/runs/{id}`) | `/agent/runs/...` (§69) | rank 4 > 5 |
| ARCH-CONFLICT-11 | `planning_proposals.conversation_id/title` (§20) absent in §47; `planning_proposal_items.created_task_id` (§20) vs `tasks.source_reference` (§47) | §47 shape; conversation via run/message linkage | rank 3 > 8 |
| ARCH-CONFLICT-12 | Run clarification handling: §58.1 canonical states end at `needs_user_input` (terminal alternative, §58.2 immutable) vs §65 proposal to keep run in `waiting_for_user` and resume, and §69 `POST /agent/runs/{id}/messages` | Interim: §58.1 governs — `needs_user_input` terminal, answer starts new correlated Run; messages endpoint for follow-up turns on non-terminal runs. `run.waiting_for_user` remains an SSE event name only | Intra-rank (both rank 4) — §58.1 is the explicitly canonical enumeration; architect must ratify |
| ARCH-CONFLICT-13 | Run status set: §50 short set (queued/running/waiting_*) vs §58.1 pipeline states | §58.1 pipeline states (all fit §47 `VARCHAR(24)`) | rank 4 > 8 |
| ARCH-CONFLICT-14 | `conversations` versioning: §69 PATCH "with version" implies a version column; §47 `conversations` has none | API keeps `expected_version`/`resource_version` (§69); DB column absence flagged — architect to add `version` to §47 shape or drop versioning for conversations | rank 4 (API) vs rank 3 (DB dictionary) — unresolved, flagged not invented |

## 4. Blocker → contract-field dependency map (nothing fabricated)

| Blocker | Fields/endpoints left TBD |
|---|---|
| B-01 PostgreSQL plan | C-11 storage behaviour, pool/limits (C-12) — no table changes |
| B-02 Redis plan | C-12 worker/queue topology only; durable async semantics already DB-backed |
| B-03 Object storage config | storage object upload/flow endpoints beyond `/storage/*` wildcard; `object_key` generation ops |
| B-04 Arvan model/protocol | `agent_runs.model_name/provider_name` values, token limits; tool-calling compatibility check — manifest schema unaffected |
| B-05 Darkube resources | C-12 deployment fields |
| B-06 Google OAuth | calendar oauth start/callback payloads, scopes, redirect URI |
| B-07 SMS provider | OTP request/verify operational values (cooldown, length, limits) |
| B-08 Android identity | namespace/applicationId, `min_app_version` values, `app_version/os_version` formats |
| B-09 RPO/RTO | backup/retention numbers (C-12) |
| B-10 Permanent grants | which tools/scopes may hold `tool_grants`; ceilings |
| B-11 Recurrence model | RRULE generation/expansion/DST rules beyond stored validated RRULE |
| B-12 Token strategy | JWT-vs-opaque, TTLs, hash params, rate thresholds (shape in C-10 is fixed) |

## 5. Consistency review result

All 10 artifacts cross-checked once after drafting: shared vocabularies (§1) match token-for-token; every OPENAPI path traces to App-A/§69/B.10; every $ref resolves (validated by YAML/JSON parse + ref scan); every DB status enum equals its OPENAPI/STATE_MACHINES enum; no product code, migration, or config was created. Remaining risk is concentrated in §3 ratifications and §4 blockers — both explicitly handed to the architect.
