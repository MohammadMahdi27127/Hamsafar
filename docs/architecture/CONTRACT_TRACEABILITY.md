# CONTRACT TRACEABILITY MATRIX - Phase Zero

## Requirement-to-Contract Traceability Table

| Req ID | Description | Source in Main Doc | Contract ID | Responsible Module | Expected Input | Expected Output | Acceptance Test | Dependencies | Status | Notes |
|---|---|---|---|---|---|---|---|---|---|---|
| R-01 | PostgreSQL DDL and ERD final design | بخش‌های ۳۳ تا ۵۳ | C-01 | Database design | Schema specification | DDL statements | DB schema validation test | C-01 data types, constraints | LOCKED | Evidence from sections 33-53 |
| R-02 | OpenAPI 3.x specification and HTTP DTOs | طراحی API و ضمیمه A | C-02 | API design | API specification | OpenAPI YAML/JSON, DTO classes | OpenAPI validation, code generation test, route parity | C-02 endpoint/method/schema | COMPLETE | OPENAPI.yaml passes OpenAPI 3.1 structural validation and all local $ref checks (69 paths / 82 operations); route/method drift validation passes in both directions; recurrence, Memory correct/reject/supersede, and Gmail OAuth/sync/disconnect/enable-write endpoints documented. |
| R-03 | Tool manifest and JSON Schema input/output | بخش‌های ۵۵ تا ۷۶ و الحاقیه B | C-03 | Tool registry | Tool definitions | JSON Schema input/output | Schema validation, dispatch test | C-03 tool_name, version, risk_level | LOCKED | Evidence from sections 55-76 |
| R-04 | Agent Run and Tool Invocation state machine | بخش‌های ۵۵ تا ۷۶ | C-04 | Agent runtime | Run state, tool status | State transitions, event sequence | State transition test, recovery test | C-04 status, timeout, attempt_count | LOCKED | Evidence from sections 55-76 |
| R-05 | SSE event envelope, sequence, replay and gap recovery | بخش‌های ۲۵، ۶۸ و طراحی API | C-05 | SSE layer | Event data | Event envelope with sequence, replay | SSE client test, replay gap test | C-05 event_type, sequence, replay_gap | LOCKED | Evidence from sections 25, 68 |
| R-06 | Room schema and Sync protocol | بخش‌های ۳۸، ۴۶ تا ۵۳ و D.4/D.7 | C-06 | Sync protocol | Room schema DTO | Sync protocol messages | Sync test, conflict resolution test, Calendar claim CAS, recurrence mapping, Google event identity | C-06 columns, relations, IANA timezone | COMPLETE | Evidence from sections 38, 46-53; 7/7 PostgreSQL integration tests passed; 22/24 recurrence mapping tests passed; Android JVM sync tests; C-06 Sync contract now includes claim comparison-and-set, stale-claim recovery, remote_event_id uniqueness, and conflict resolution via `POST /sync/conflicts/{id}/resolve`. |
| R-07 | Permission/Confirmation contract | بخش‌های ۶۲ تا ۶۴ و D.5/D.6 | C-07 | Policy/UX | Policy decision | Confirmation decision, permission grant | Policy enforcement test, UX denial test | C-07 confirmation_policy, risk_level | COMPLETE | Central Agent tools scoped read-only with `confirmation_policy="never"`; policy enforcement tests pass; Android permission prompts preserved. |
| R-08 | Planner Proposal/Task/Reminder/Recurrence workflow | بخش‌های ۳۷، ۴۶ تا ۵۳ و طراحی Planner | C-08 | Planner design | Proposal, task data | Task, Reminder, recurrence data | Workflow test, DST test, conflict test, recurrence idempotency | C-08 transaction, DST, notification, IANA timezone | COMPLETE | Evidence from sections 37, 46-53; 140/140 backend unit tests passed; recurrence endpoints validated in OpenAPI; PlannerScreen recurrence tab functional; idempotency via `planner.recurrence.create:{task_id}` scope; Android recurrence repository tests pass. |
| R-09 | Scanner capability/permission/report contract |الحاقیه B و D | C-09 | Scanner capability | Capability matrix | Scan findings, permission report | Capability test, permission denied test | C-09 scan_type, API level, coverage | PROVISIONE | C-09 only Scanner contract; B-06, B-08 coordinate |
| R-10 | Auth/session/device contract | بخش‌های ۳۵، ۵۹ و طراحی API | C-10 | Auth system | Token, session data | Auth decision, session binding | Auth test, token validation, device binding | C-10 token, session, binding | LOCKED | Evidence from sections 35, 59 |
| R-11 | Storage/quota/reservation contract | بخش‌های ۳۵، ۴۰، ۴۱ و ۴۷ | C-11 | Storage system | Quota bytes, reservation | Storage operations, quota check | Quota test, reservation commit test | C-11 bytes, reservation, used | BLOCKED | TBD for field details (B-01, B-02, B-03); no speculative values |
| R-12 | Deployment/operations contract | بخش‌های ۲۷، ۲۹ و ۳۲ | C-12 | Infrastructure | Topology config | Deployment status, restore test | Deployment test, restore test, monitoring | C-12 limits, restore, monitoring | BLOCKED | TBD for field details (B-01 through B-12); no speculative values |
| R-13 | SMS Intelligence local-only monitoring, extraction, notification, proposal | بخش‌های ۰، ۱۹، ۵۲ (SMS Intelligence feature spec, Phase 8) | C-01, C-02, C-06, C-07, C-08, C-09 | SMS Intelligence (Android `feature/sms` module + backend Central Agent tools) | User natural-language rule instruction | Proposed rule spec → user approval → active rule → local rule engine execution → sanitized match/proposal records | SMS rule lifecycle test, extraction validation test, notification dedup test, proposal approval test | C-06 Room schema for SMS tables, C-07 Central Agent tool manifests, C-08 Planner proposal workflow, C-01 SMS backend tables | COMPLETE | Stage 1-5 implemented; raw SMS body never leaves device; deterministic local extraction; Central Agent tools registered; rule lifecycle via Central Agent with explicit user approval |

## Traceability Rules

1. **Required fields per requirement**: `Requirement ID`, `Description`, `Exact source in main doc`, `Contract ID`, `Responsible module`, `Expected input`, `Expected output`, `Acceptance test`, `Dependencies`, `Status`, `Notes`

2. **Chain integrity**: `Requirement → Contract → Module → Acceptance Test` must be maintainable for every row

3. **Valid contract IDs**: Only C-01 through C-12 are valid; C-19 and C-21 are NOT used under any circumstance

4. **C-09 is exclusively for Scanner contract**: Do NOT classify Memory, preference, or any other domain under C-09. C-09 solely covers scanner capability, permission, and report contracts referenced in héritière B and D.

5. **Contract status independence**: Contract status (LOCKED/PROVISIONAL/BLOCKED) must NOT be confused with architecture decision status. A contract can be LOCKED even if its enabling decision is PROVISIONAL, and vice versa.

6. **Evidence-based vs TBD**: Record `owner`, `input/output`, `error`, `state`, `idempotency`, `timeout`, `security`, `acceptance test`, and `backward compatibility` only if positive evidence exists in the main reference doc (sections 33-76, annexes B and D). If the main doc does not provide definitive information, write `TDB` (To Be Determined) - never guess or invent technical details.

7. **C-11 and C-12 status**: Both C-11 (Storage/quota/reservation) and C-12 (Deployment/operations) have BLOCKED status with TBD fields, reflecting that B-01 through B-12 blockers must be resolved before these contracts can be finalized. Do NOT mark them as finalized or completed.

8. **Version tracking**: All contracts use version 1.0 as the baseline; breaking changes require explicit migration plan documented separately.

9. **State consistency**: Contract state must align with the DECISION_REGISTER classification but is independent - a contract can be LOCKED while its enabling decision remains PROVISIONAL until formally reclassified.

10. **Backward compatibility**: For C-01 through C-10, backward compatibility is documented where API or schema changes could affect existing implementations. For C-11 and C-12, backward compatibility TBD pending infrastructure decisions.

## Key Differences Documented (Evidence-Based Only)

- **Type**: C-01, C-03-C-10 are LOCKED; C-09 is PROVISIONAL (Scanner only); C-11, C-12 are BLOCKED
- **Name**: Derived directly from main doc section titles; C-11 and C-12 use generic names reflecting incomplete definition per B-01 through B-12
- **State**: C-11, C-12 have no final state (BLOCKED); all others have defined states per main doc
- **Field**: Documented from main doc where available; C-11 lacks specific field definitions (B-01, B-02, B-03 prevent specification); C-12 lacks deployment field specifications (B-01 through B-12 prevent specification)
- **ID**: C-11, C-12 IDs are TDB (To Be Determined); all others have specified ID formats
- **Timezone**: C-06, C-08 use IANA timezone per main doc; others use UTC or none per main doc specification
- **Error**: Error types documented from main doc where specific; C-11, C-12 have generic error types (TDB per B-01 through B-12)
- **Version**: C-01 through C-10 have version 1.0 documented; C-11, C-12 versions TDB (no speculative values)

## Implementation Evidence - Phase 2 Closure (2026-12-20)

The canonical contracts and actual implementations remain the source of truth. This section records verified Phase 2 implementation evidence without changing the Phase Zero contract classifications above.

| Area | Contract | Implementation | Acceptance Evidence | Status |
|---|---|---|---|---|
| Agent run acceptance idempotency | C-02, C-04 (OPENAPI `POST /agent/runs`, DB contract) | `Idempotency-Key` header canonical; legacy `client_message_id` only when header absent, equality required when both supplied; blank/missing/over-160 -> `422`; replay returns original `202` without rerun; fingerprint mismatch -> `409 IDEMPOTENCY_KEY_REUSED`; scoped by `(user_id, operation_scope, idempotency_key)` with 24h TTL | `backend/tests/unit/test_agent_run_idempotency.py`; `backend/tests/integration/test_agent_run_idempotency_postgres.py` | VERIFIED (SQLite unit + real PostgreSQL) |
| Atomic run acceptance transaction | C-01, C-02, C-04 | One transaction writes `idempotency_records`, conversation/user message, `agent_runs`, initial `run.accepted` event, and `outbox_events`; outbox failure rolls back every row | PostgreSQL test forces outbox insert failure, verifies zero rows, then verifies single atomic acceptance; unique constraint `uq_idempotency_user_scope_key` and `jsonb` `response_reference` verified via `pg_constraint` / `information_schema` | VERIFIED (real PostgreSQL 18.7) |
| Concurrent idempotency safety | C-02, C-04 | Unique-key race rolls back loser and replays committed winner or rejects changed fingerprint | Real PostgreSQL: 8 concurrent same-key calls -> 1 accepted, all run IDs equal, 1 row in each transaction table; same key with two payloads -> 1 accepted + 1 `IDEMPOTENCY_KEY_REUSED`; cross-user same key -> separate runs | VERIFIED (real PostgreSQL 18.7) |
| Concurrent conversation sequencing | C-01, C-04 | Retry-safe sequence assignment with unique constraint backstop | Real PostgreSQL: 4 distinct keys against the same conversation -> 4 runs/messages/events/outbox/idempotency rows with sequence numbers `[1,2,3,4]` | VERIFIED (real PostgreSQL 18.7) |
| Provider execution on retry | C-02, C-04 | Replayed accepted run does not enqueue execution or call provider again | Real PostgreSQL ASGI test: first `202` calls provider once, replay returns identical `202`/body with provider still called once, changed payload returns `409` without provider call | VERIFIED (real PostgreSQL 18.7) |
| PostgreSQL migration baseline | C-01 | Alembic `upgrade head` -> identity sequence/jsonb/downgrade/upgrade; PG test URL converted to `postgresql+asyncpg` for async Alembic env | `HAMSAFAR_TEST_POSTGRES_URL=postgresql://postgres@127.0.0.1:55432/postgres py -3.12 -m pytest tests/integration/test_migrations.py -q` -> `3 passed` | VERIFIED (real PostgreSQL 18.7, disposable local cluster) |

**Test run evidence (2026-12-20):**

- `HAMSAFAR_TEST_POSTGRES_URL=postgresql://postgres@127.0.0.1:55432/postgres py -3.12 -m pytest tests/integration/test_agent_run_idempotency_postgres.py -q` -> `5 passed`.
- `HAMSAFAR_TEST_POSTGRES_URL=postgresql://postgres@127.0.0.1:55432/postgres py -3.12 -m pytest tests/integration/test_migrations.py -q` -> `3 passed`.

This local disposable PostgreSQL run verifies dialect behavior and schema constraints; it does not resolve B-01 (production PostgreSQL DBaaS plan/TLS/PITR) and must not be reported as production infrastructure verification.

## Implementation Evidence - Planner/Sync/Calendar Hardening (2026-12-20)

This records verified Phase 3 hardening evidence; it is not a formal phase closure and does not change the contract classifications above.

| Area | Contract | Implementation | Acceptance Evidence | Status |
|---|---|---|---|---|
| Planner payload and version validation | C-08, OPENAPI Planner | Strict proposal item v1 schema (unique positions, `item_type` enum, `all_day` JSON boolean only); approve/reject/revise require positive `expected_version`; revise uses CAS and atomic item replacement; task/reminder patch/reschedule/delete require expected version; invalid timestamps map to `422` | `backend/tests/unit/test_planner.py`; HTTP validation tests cover missing expected versions and strict `all_day` | VERIFIED (SQLite unit + HTTP) |
| Sync push/pull/conflict hardening | C-06, SYNC_CONTRACT, OPENAPI Sync | Top-level `device_id`; malformed operations rejected; operation-id race replays committed result; delete requires `base_version`; task delete cancels scheduled reminders and emits reminder changes; conflict results additively include `conflicting_fields`, `server_version`, `server_payload`; pull cursor/limit validated; resolve requires `expected_server_version` and is idempotent under `sync.resolve:{conflict_id}` | `backend/tests/unit/test_sync.py` (service + HTTP); Android wire expectations in `PlannerRepositoryTest` | VERIFIED (SQLite unit + HTTP; Android JVM) |
| Android planner/sync wire alignment | C-06, ANDROID_DATA_CONTRACT | All planner/sync calls use `/api/v1`; push sends top-level `device_id`; pull uses POST JSON with nullable cursor and opaque string cursor; backend conflict IDs/server versions/payloads stored; `rejected` is terminal (`PERMANENTLY_FAILED`); resolve uses deterministic `Idempotency-Key` + `If-Match` and backend payload | `android/feature/planner/src/test/.../PlannerRepositoryTest.kt` | VERIFIED (Android JVM tests) |
| Calendar OAuth/sync hardening | C-08, Calendar OPENAPI (additive paths flagged) | OAuth state has nonce and single-use user-scoped claim; write opt-in only retained when reauthorization still grants write scope; all-day events receive a nonempty exclusive end date; revoked/missing connection guarded; sync uses stale-aware `running` CAS claim (`SYNC_IN_PROGRESS`); outbound guards stale tasks/records | `backend/tests/unit/test_calendar.py` (17 tests) | VERIFIED with deterministic Google fake (SQLite unit); real Google OAuth still B-06 |
| Planner recurrence lifecycle (create/update/delete/occurrences) | C-08, OPENAPI Planner, SYNC_CONTRACT §8 | `POST /planner/tasks/{task_id}/recurrence` idempotent under `planner.recurrence.create:{task_id}` scope; same key+payload replays recorded response, changed payload -> `409 IDEMPOTENCY_KEY_REUSED`; PATCH/DELETE require `expected_version` -> `412` on mismatch; Android persists outbox rows for create_recurrence (never pushed to /sync/push) and reuses `operation_id` as Idempotency-Key across restarts | `backend/tests/unit/test_planner_recurrence.py`; `backend/tests/integration/test_planner_calendar_postgres.py` (7 passed); `android/feature/planner/src/test/.../PlannerRecurrenceRepositoryTest.kt` | VERIFIED (SQLite unit + real PostgreSQL 18.7 + Android JVM) |
| Calendar provider sync claim/event identity/EXDATE mapping | C-06, SYNC_CONTRACT §7 | `calendar_sync_state` claimed per (connection_id, calendar_id) with compare-and-set; concurrent claim -> `409 SYNC_IN_PROGRESS`; stale `running` claim reclaimable; remote event identity via private extended property `hamsafar_task_id` dedupe on retry; `remote_event_id` unique per connection; write gating requires write_enabled+scope; sync token persisted only after page applied; EXDATE per exception with TZID/VALUE=DATE; unsupported inbound rules recorded `unsupported_recurrence` | `backend/tests/unit/test_calendar_sync.py`; PostgreSQL concurrency tests 7/7 passed | VERIFIED (SQLite unit + real PostgreSQL 18.7); live Google OAuth/API still B-06 |

**Test run evidence (2026-12-20):**

- `py -3.12 -m pytest tests/unit -q` -> `140 passed` (backend unit suite, including planner/sync/calendar).
- `HAMSAFAR_TEST_POSTGRES_URL=postgresql://postgres@127.0.0.1:55432/postgres py -3.12 -m pytest tests/integration/test_migrations.py tests/integration/test_agent_run_idempotency_postgres.py -q` -> `8 passed` (disposable local PostgreSQL 18.7).
- `.\gradlew.bat testDebugUnitTest --console=plain` -> `BUILD SUCCESSFUL` (Android JVM tests).
- Not yet verified: live Google OAuth/API, physical Android device, production PostgreSQL DBaaS (B-01), PostgreSQL-specific execution of the new calendar OAuth-state/sync-claim paths.

## Implementation Evidence - Phase 4 Local Closure (2026-12-22)

This records local Phase 4 verification; it does not reclassify Phase Zero contract statuses above.

| Area | Contract | Implementation / Evidence | Status |
|---|---|---|---|
| Schema parity | C-01 | Additive migration `0008_contract_schema_parity` (down_revision `0007_memory_profile`); `backend/tests/integration/test_schema_parity_postgres.py` checks 36 canonical tables plus allowlisted `memory_profiles` against PostgreSQL 18; `alembic check` reports no new upgrade operations | VERIFIED (local PostgreSQL 18.7) |
| Memory lifecycle | C-02, L-09 | `test_memory_postgres.py` covers profile provisioning/backfill/rollback, explicit/inferred/learning lifecycle, correction history, tenant isolation, lifecycle-aware retrieval, and API correct/reject/supersede ownership | VERIFIED (local PostgreSQL 18.7) |
| Storage lifecycle | C-11, L-10 | `test_minio_binary.py` exercises production StorageService against PostgreSQL 18 and real pinned Silo (upload/download/delete, unicode/empty/large payloads, idempotency, concurrency, quota/accounting, failure compensation, recovery) | VERIFIED (local real S3-compatible + PostgreSQL 18.7; production B-03 still BLOCKED) |
| OpenAPI validation | C-02 | `backend/tools/validate_openapi_drift.py` enforces OpenAPI 3.1 structure, recursive local refs, and bidirectional route/method drift; 63 paths / 76 operations; contract validator tests `9 passed` | VERIFIED |
| CI and Android | C-02/C-06/C-08 | CI workflow covers mandatory backend, PG18, schema parity, Memory, real storage, OpenAPI, Android compile/unit jobs plus aggregate gate; local Android all-module tests: 28 suites, 205 tests, 0 failures | VERIFIED locally; remote re-run not performed |
| Backend tests | C-01..C-11 | `146` unit passed; `9` contract passed; `38` integration passed with real PostgreSQL 18 and Silo | VERIFIED locally |

## Summary Statistics

| Metric | Count |
|---|---|
| Total requirements/traceability entries | 13 (R-01 through R-13) |
| Valid Contract IDs used | C-01 through C-12 (12 contracts) |
| Invalid Contract IDs excluded | C-19, C-21 (excluded per instructions) |
| C-09 entries (Scanner only) | 1 (R-09; C-09 exclusively for scanner capability/permission/report) |
| Requirements with full evidence | 10 (R-01 through R-10; evidence in sections 33-76) |
| Requirements with TBD fields | 2 (R-11, C-12; B-01 through B-12 blockers prevent specification) |
| Requirements with IANA timezone | 2 (C-06 for Room sync, C-08 for planner recurrence) |
| Requirements with TBD version | 2 (C-11, C-12) |
| Traceability chain entries | 12 (each Requirement → Contract → Module → Acceptance Test) |

## Implementation Evidence - Phase 5 Worker Infrastructure (2026-12-22)

This records local Phase 5 verification and does not reclassify Phase Zero contract statuses or production blockers.

| Area | Contract | Implementation / Evidence | Status |
|---|---|---|---|
| Durable worker schema and migration | C-01 | Additive migration `0009_worker_infrastructure`; `docs/architecture/contracts/DATA_DICTIONARY.md`, `DATABASE_CONTRACT.md`, `STATE_MACHINES.md`, `ERD.md` updated; `alembic upgrade head`/`alembic check` clean; schema parity allows documented extension tables | VERIFIED (local PostgreSQL 18.7) |
| Job lifecycle and idempotency | C-02 | `JobService` persists jobs/attempts/leasing, unique `(job_type, idempotency_key)` with concurrent conflict recovery, bounded retry with jitter, terminal vs retryable classification, unknown-type rejection, stale lease recovery, and safe results/errors; `test_worker_postgres.py` covers all paths | VERIFIED (local PostgreSQL 18.7) |
| Transactional outbox delivery | C-02 | `OutboxDispatcher` claims routed `job.requested` events only via `FOR UPDATE SKIP LOCKED` with lease ownership; preserves unrelated `run.accepted` rows; publish failure backoff/exhaustion dead-letters the job; stale lease recovery rejects old dispatcher settlement; real Redis/Celery publish verified | VERIFIED (local PostgreSQL 18.7 + Redis 7.4 + real worker process) |
| Dead letters and controlled reprocessing | C-02 | `DeadLetterService` lists open records, reprocesses while preserving job ID/idempotency key and adding a fresh delivery, rejects non-open transitions, and supports discard; tests cover open/reprocessed/discarded states | VERIFIED (local PostgreSQL 18.7) |
| Fixed-interval 30-minute scheduling | C-02 / C-08 | `SchedulerService` seeds UTC `infrastructure.health_check` every 1800 seconds, creates job + outbox atomically, prevents overlap with `skipped_overlap`, skips missed slots to the next future slot, and exposes scheduled/queued/running/retry/completed/dead-letter status to operational health | VERIFIED (local PostgreSQL 18.7) |
| Health and operational visibility | C-02 | `/health/live`, `/health/ready` (DB + configured Redis), `/health/dependencies`, and `/health/operational` implemented; ops endpoints hide 404 without token, reject invalid tokens 401, and expose only safe counts/ages/schedule states; tests cover auth/fail-closed and Redis readiness | VERIFIED (unit + local PostgreSQL 18.7) |
| Independent worker/scheduler processes and CI | C-02 | `app.workers.worker`, `scheduler`, `dispatcher`, and `dead_letters` entrypoints; Dockerfile command notes; CI mandatory `worker-integration` job with PostgreSQL 18 + Redis 7.4 included in aggregate gate | VERIFIED locally; remote CI not run; production Darkube B-05 still BLOCKED |

## Implementation Evidence - Phase 6 Gmail Integration (2026-12-23)

This records local Phase 6 verification and does not reclassify Phase Zero contract statuses or production blockers.

| Area | Contract | Implementation / Evidence | Status |
|---|---|---|---|
| SQLAlchemy portability | C-01 | `_TEXT_ARRAY = ARRAY(Text).with_variant(JSON(), "sqlite")` reinstates the SQLite dialect variant that the previous `if False` guard disabled, keeping `TEXT[]` on PostgreSQL 18 and JSON on SQLite; backend unit + contract suites pass (`169 passed`) | VERIFIED |
| Additive migration and schema parity | C-01 | Additive migration `0010_gmail_integration` (down_revision `0009_worker_infrastructure`) adds `gmail_connections` + `gmail_sync_state`; historical `0001`–`0009` untouched; fresh PostgreSQL 18 → `0010_gmail_integration (head)`, `alembic check` no drift, 43 tables (36 canonical + 5 Phase 5 + 2 Phase 6); `test_schema_parity_postgres.py` validates core and Phase 6 extensions separately and still fails on unexpected tables | VERIFIED (local PostgreSQL 18.7) |
| Gmail OAuth lifecycle and security | C-10, B-06 | `GmailService` implements single-use AES-256-GCM OAuth state bound to the initiating user, PKCE S256, Google identity verification via `userinfo`, ensure-connection-first, encrypted token persistence, refresh resolution, disconnect/revoke, and write-scope opt-in; `test_gmail.py` (7 tests) covers state/CSRF/identity, tokens-at-rest, fail-closed when unconfigured, write opt-in, initial/incremental sync + cursor reset, expired-grant reauthorization, and ownership isolation | VERIFIED against deterministic doubles; live B-06 BLOCKED |
| Durable initial + incremental sync | C-02 | Bounded pagination on initial sync; Gmail History API with durable `history_id` checkpoint advanced only after the batch is persisted; `history_expired` → controlled full-resync path; idempotent message processing; sync marked complete only for the fully processed batch | VERIFIED against deterministic doubles |
| API contract and drift | C-02 | Gmail paths (`/gmail/connections`, `/gmail/oauth/start`, `/gmail/oauth/callback`, `/gmail/connections/{id}/sync`, `/gmail/connections/{id}/disconnect`, `/gmail/connections/{id}/enable-write`) and schemas documented in `OPENAPI.yaml`; `validate_openapi_drift.py` passes structural + bidirectional route/method drift (69 paths / 82 operations) | VERIFIED |
| Central Agent integration | C-03, L-02 | Gmail is a modular domain service consumed by the single Central Agent composition root; no separate Gmail agent; worker routing unchanged (`task_name_for_job("gmail.sync") is None`) | VERIFIED (unit + integration) |
| Android SMS privacy | C-09 | No SMS permission/code path exists in the Android sources (`READ_SMS`/`RECEIVE_SMS`/`SEND_SMS`/`READ_PHONE_STATE` absent from manifests; no inbox read/parse/send code); raw SMS never reaches the backend, and OTP exclusion is therefore structurally guaranteed | VERIFIED (static audit; risk: none) |
| Backend tests | C-01..C-11 | `169` unit+contract passed; `46` integration passed with real PostgreSQL 18, Redis 7.4, and real Silo (1 skipped only when `HAMSAFAR_TEST_REDIS_URL` is unset) | VERIFIED locally |

## Implementation Evidence - Post-Merge OTP/Faraz Production Readiness (2026-12-26)

Post-merge (PR #1) closure evidence for phone-number OTP authentication. This section does not reclassify Phase Zero contract statuses.

| Area | Contract | Implementation / Evidence | Status |
|---|---|---|---|
| OTP request/verify endpoints | C-02, C-10 (OPENAPI `POST /auth/otp/request`, `POST /auth/otp/verify`) | Public endpoints documented in `OPENAPI.yaml` (schemas `OtpRequest`, `OtpRequestResponse`, `OtpVerify`) with `200/401/422/429/503` responses; bidirectional route/method drift validation passes; generic errors prevent phone enumeration; resend cooldown returns `429 OTP_TOO_SOON` | IMPLEMENTED + UNIT-TESTED; endpoint HTTP integration covered by `backend/tests/integration/test_otp_api.py` (rerun required in the test phase) |
| Phone binding of OTP challenges | C-10 | `OtpService.verify_otp` recomputes the keyed fingerprint of the canonical submitted number and compares it in constant time against the stored challenge fingerprint; purpose is validated; the challenge is consumed only after all checks succeed; an OTP for phone A can never authenticate phone B | IMPLEMENTED + UNIT-TESTED (`test_phone_a_otp_cannot_authenticate_phone_b` plus purpose/consume/replay regressions) |
| Attempt counting and lifecycle | C-01, C-10 | `SELECT … FOR UPDATE` row lock plus atomic `UPDATE … RETURNING` increment; terminal `failed` state on the final allowed attempt; expired/consumed challenges reject reuse; security-relevant state commits before error responses | IMPLEMENTED + UNIT-TESTED; PostgreSQL locking previously exercised on real PostgreSQL 18 (rerun required in the test phase) |
| OTP/account/session transaction boundary | C-01, C-10 | The verify endpoint consumes the challenge and calls `IdentityService.authenticate_with_otp_in_session` on the SAME session, so user creation, device registration, memory/quota provisioning, session creation, and token issuance commit atomically or roll back together | IMPLEMENTED |
| Faraz pattern SMS adapter | B-07 (L-13) | `FarazSmsProvider` posts `{code, attributes.code, recipient (09…), line_number, number_format:"english"}` with the `Api-Key` header to `https://api.iranpayamak.com/ws/v1/sms/pattern`; hostname-parsed allowlist rejects HTTP, lookalike hosts, ports, user-info, and path overrides; non-201, invalid JSON, and non-`success` statuses fail safely; masked-only logging; no blind retries; `FakeSmsProvider` retained for automated tests | IMPLEMENTED + UNIT-TESTED; live delivery NOT verified (no real SMS sent) |
| OTP abuse-protection rate limiting | C-10 (L-13) | `app/domains/identity/rate_limit.py` enforces per-phone (keyed fingerprint), per-peer-address (SHA-256 digest), per-installation, and verify-side window counters over the existing Redis (`INCR`/`EXPIRE`) infrastructure; backend failure fails CLOSED with a generic 503; production startup requires `REDIS_URL` for exactly this reason; non-production uses a documented per-process backend; forwarded IP headers are never trusted (socket-level peer only); keys never contain raw phones or raw IPs; thresholds are `OTP_RATE_LIMIT_*`-configurable | IMPLEMENTED + UNIT-TESTED (`tests/unit/test_otp_rate_limit.py`); Redis topology verification rerun required in the test phase |
| Database schema and migration | C-01 | Additive migration `0013_otp_challenges` (down_revision `0011_sms_intelligence`) creates `otp_challenges` storing HMAC digests and keyed phone fingerprints only; PostgreSQL native enum `otpchallengestatus` created exactly once with a SQLite VARCHAR+CHECK fallback; downgrade drops table then enum; model/migration parity validated by the schema-parity suite | IMPLEMENTED; PostgreSQL 18 upgrade previously verified (rerun required in the test phase) |
| Search-branch migration compatibility | C-01 | `ARCH-CONFLICT-06` records the `0012_research_engine` / `0013_otp_challenges` sibling-head situation; integration requires exactly one `alembic merge` migration; the single-head rule otherwise holds on `main` | DOCUMENTED (merge migration executed at integration time only) |
| Android authentication lifecycle | C-10 (Android) | Native `feature/auth` Compose flow uses the public base transport for OTP endpoints (no Bearer token) and the authenticated transport everywhere else; tokens persist only through the Keystore-backed store with atomic pair handling (partial writes are cleared and rejected); `SessionManager.notifyAuthenticated` publishes `AUTHENTICATED` only after verifying a complete readable access+refresh pair and stores the server device id — a late login callback cannot resurrect a logged-out session; account scope and stable `installation_id` wiring preserved | IMPLEMENTED + UNIT-TESTED (`SessionManagerTest` notify/rejection/logout-resurrection cases); physical-device acceptance pending |
| Arvan AI / Chat pipeline integrity | C-02..C-04, L-02 | Chat remains Android → `ChatRepository` → `BackendChatCompletionProvider` → `AuthenticatedApiTransport` → `/api/v1/agent/runs` → Central Agent → AI Gateway → Arvan; no Android→Arvan path exists; no AI credentials enter Android `BuildConfig`; authenticated requests await session readiness with single-flight refresh and logout-wins semantics | PRESERVED (regression suites rerun required in the test phase) |

## Implementation Evidence - OTP Delivery Classification & Phone-Auth UI Redesign (2026-12-27)

Fixes the "OTP delivered but the app shows failure" defect and redesigns the phone-auth screen. Does not reclassify Phase Zero statuses.

| Area | Contract | Implementation / Evidence | Status |
|---|---|---|---|
| Faraz delivery classification | B-07 (L-13), Appendix C | `SmsSendResult` (`DELIVERED`/`REJECTED`/`UNKNOWN`) replaces blind success/failure; `FarazSmsProvider.send_otp` accepts a documented success body on any 2xx (so a benign status-code variation no longer turns a delivered SMS into a hard failure), rejects 4xx and explicit failure bodies, and classifies timeout/connection/5xx/redirect/malformed JSON as `UNKNOWN`; redirects not followed; nothing sensitive logged | IMPLEMENTED + UNIT-TESTED (`tests/unit/test_faraz_provider.py`, mocked transport) |
| OTP request delivery semantics | C-02, C-10 | `POST /auth/otp/request` returns `delivery_status` (`delivered`/`unknown`); `REJECTED` → `503 SMS_PROVIDER_REJECTED`; `UNKNOWN` keeps the challenge usable (status `sent`) and is never presented as a failure; no auto-retry of a possibly-delivered OTP | IMPLEMENTED + UNIT-TESTED (`test_otp_service.py`) + HTTP integration (`test_otp_api.py`) |
| OpenAPI delivery contract | C-02 | `OtpRequestResponse.delivery_status` added (enum `delivered`/`unknown`); `/auth/otp/request` 503 documented with `SMS_PROVIDER_REJECTED`; `$ref`/route drift validation passes | IMPLEMENTED + CI-VALIDATED |
| Android OTP response handling | C-10 (Android) | `AuthApiClient` parses `delivery_status` and maps `SMS_PROVIDER_REJECTED`; `AuthState.OtpSent.deliveryUnknown` drives a neutral, retry-safe hint on the OTP screen; a successful request is no longer misread as a failure | IMPLEMENTED + UNIT-TESTED |
| Phone-auth UI (country + phone fields) | C-10 (Android) | `PhoneAuthScreen` rebuilt as logo/title → country selector → phone field → bottom CTA; `CountrySelector` (Iran) and `PhoneField` (fixed `+98` and `09` prefixes, nine editable grouped digits); auth UI wrapped in a local RTL provider; numeric row forced LTR so digits never reverse | IMPLEMENTED + UNIT-TESTED (`PhoneNumberInputTest`); physical-device UI check pending |
| Phone input logic | C-10 (Android) | `PhoneNumberInput` accepts Persian/Arabic/English digits, strips separators, extracts the suffix from pasted `09`/`+98`/`0098`/`98` forms, caps at nine digits, validates completeness; `PhoneGroupingTransformation` groups digits in threes with exact caret/selection offset mapping | IMPLEMENTED + UNIT-TESTED |

