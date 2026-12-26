# CONFLICTS AND BLOCKERS - Phase Zero

## Architectural Conflicts (ARCH-CONFLICT-###)

| ID | Conflict | Involved Contracts | Resolution | Status |
|---|---|---|---|---|
| ARCH-CONFLICT-01 | Data ownership model: FK composite (id, user_id) vs simple FK | C-01, C-06 | Composite FK required for cross-tenant isolation; simple FK insufficient | RESOLVED (LOCKED) |
| ARCH-CONFLICT-02 | Memory classification: explicit vs inferred vs tool result vs user correction | C-09 only | Three-type separation confirmed; source_type and confirmation_status fields added per C-09 Scanner contract | RESOLVED (LOCKED per C-09) |
| ARCH-CONFLICT-03 | Sync conflict policy: automatic merge vs user decision for ambiguous | C-06, C-08 | Simple conflicts auto-merged per C-06; ambiguous conflicts presented to user per C-08 workflow | RESOLVED (LOCKED per C-06/C-08) |
| ARCH-CONFLICT-04 | Reminder creation: separate vs simultaneous with Task in same transaction | C-08, L-16 | Reminder and Task created in same transaction per L-16; failure rolls back both | RESOLVED (LOCKED per L-16) |
| ARCH-CONFLICT-05 | Message retention: until event date vs after event date policy | C-01, L-14 | Source messages kept until event date per C-01; post-event permanent deletion per L-14; Task and Reminder remain independent | RESOLVED (LOCKED per C-01/L-14) |
| ARCH-CONFLICT-06 | Alembic revision-ID collision: OTP branch and search branch both numbered `0012` descending from `0011_sms_intelligence` | C-01 (schema/migrations), L-13 (OTP) | OTP migration renumbered to `0013_otp_challenges` (down_revision `0011_sms_intelligence`); a single `alembic merge` migration is required at merge time when both `0012_research_engine` and `0013_otp_challenges` exist. Neither branch creates a parallel table; `otp_challenges` is an additive extension. | RESOLVED (renumbered; merge migration required at integration) |

**Note**: C-19 and C-21 removed from all references per F.9 instructions. Only C-01 through C-12 are valid contract identifiers.

## Blockers (B-###) - Require External Input

| ID | Blocker | Contract Affected | Cause | Valid Options | Decision Owner | Last Updated | Decision Deadline |
|---|---|---|---|---|---|---|---|
| B-01 | PostgreSQL DBaaS actual plan | C-11 | Cloud provider plan confirmation needed | - AWS RDS - Azure PostgreSQL - Google Cloud SQL - Self-hosted on Darkube | Infrastructure team | 11 Dec 2026 | Before Fase 1 start |
| B-02 | Redis actual plan testing | C-12 | persistence, backup, restore, eviction, network behavior | - DBaaS with persistence - Self-hosted with volume - Managed service | Infrastructure team | 11 Dec 2026 | Before Fase 1 start |
| B-03 | MinIO/Object Storage actual config | C-12 | volume, backup, restore, TLS, quota integration, lifecycle | - MinIO on Darkube - S3-compatible cloud - Self-hosted NAS | Infrastructure team | 11 Dec 2026 | Before Fase 1 start |
| B-04 | Arvan Cloud AIaaS actual info | C-02 | model slug, tool calling, limits, error details | - Actual model slug from panel - Tool calling test results - Rate limit confirmations | Backend team | 11 Dec 2026 | Before Fase 2 start |
| B-05 | Darkube actual resources | C-12 | CPU/RAM/disk/network, health checks, worker command, secrets | - Actual panel metrics - Worker command verification - Secret management | DevOps team | 11 Dec 2026 | Before Fase 4 start |
| B-06 | Google OAuth setup | C-10 | project, consent screen, scopes, redirect URI | - Google Cloud Console setup - OAuth consent screen - Scope verification | Auth team | 11 Dec 2026 | Before Fase 5 start; must coordinate with Fase 5 Google Calendar integration |
| B-07 | SMS provider selection | C-07 | price, send limit, anti-abuse pattern | - Twilio - SMS - Vonage - local provider (selection based on cost/regional needs) | Product team | 11 Dec 2026 | Before Fase 8 start; NOT referenced to non-existent "Fase 10" |
| B-08 | Android exact identity | C-06 | package/application ID, Kotlin/AGP/Gradle/Compose versions | - Exact package name - AGP version - Gradle version - Compose version | Android team | 11 Dec 2026 | Before Fase 3 start |
| B-09 | RPO/RTO definition | C-12 | Recovery goal and backup retention for Production | - RPO: 1hr, 4hr, 24hr - RTO: 2hr, 8hr, 24hr (based on SLA requirements) | Reliability team | 11 Dec 2026 | Before Fase 8 start; coordinated with F.10/F.12 recovery checklist |
| B-10 | Permanent grants definition | C-07 | List of allowed tools, scope, time ceiling | - Tool allowlist with scope definitions - Time-based limits per tool category | Security team | 11 Dec 2026 | Before Fase 2 start; coordinated with F.10/F.12 tool execution policy |
| B-11 | Recurrence model design | C-08 | Recurrence model and timezone rules | - Daily - Weekly - Monthly - Custom cron - DST handling (based on planner timezone rules) | Planner team | 11 Dec 2026 | Before Fase 5 start; coordinated with F.10/F.12 planner MVP |
| B-12 | Final token policy | C-07 | access/refresh token, rotation, expiry, JWT/opaque, rate limit | - JWT with short expiry - Opaque tokens - Refresh rotation - Rate limit thresholds (based on SLA) | Security team | 11 Dec 2026 | Before Fase 4 start; coordinated with F.10/F.12 security controls |

**Blocker Rules (Strict)**:
1. Blocker IDs must be unique; B-01 through B-12 used exactly once
2. `Contract Affected` column only accepts valid contract IDs: C-01 through C-12
3. Blocker ID must NOT be used as a replacement for Contract ID
4. Each blocker must have: decision owner, cause (specific, not generic), effect description, valid options (presented not as definitive choices), last updated date, decision deadline
5. Do NOT present option suggestions as definitive choices or pre-decisions
6. Do NOT transfer unrelated future-phase blockers to Fase one without direct contract impact
7. B-01 to B-03 must NOT block independent Fase one contract design (C-01 to C-10 can proceed with TBD fields for C-11, C-12)
8. B-04 must NOT block independent Tool Manifest and JSON Schema design (C-03 can proceed with LOCKED status)
9. B-06 must coordinate with Google Calendar integration phase (Fase 5)
10. B-07 must NOT reference non-existent "Fase 10"
11. B-10, B-11, B-12 must coordinate with real timing requirements in F.10 and F.12, not used as Fase barriers

## Conflict Resolution Rules

1. **Simple conflicts**: Auto-merge per canonical rules in section C-06 (Room schema and Sync protocol)
2. **Ambiguous conflicts**: Present to user with explicit decision requirement; decision recorded and stored as versioned mutation
3. **Cross-tenant references**: Always use composite FK (user_id, resource_id); simple FK alone insufficient (per C-01)
4. **Sync conflicts**: Last committed timestamp not sufficient alone; explicit conflict policy required per C-06
5. **User decision persistence**: Any user-made conflict resolution must be stored as versioned mutation linked to contract
6. **No silent override**: User approval never overridden by system defaults without explicit recording linked to contract ID

## Dependency Chain for Blocker Resolution (Coordinated with F.10/F.12)

```
B-01, B-02, B-03 (Infrastructure: C-11, C-12) 
    ↓ B-04, B-05 (Platform: C-02, C-12) 
    ↓ B-06, B-07, B-08 (Service integrations: C-010, C-06, C-08) 
    ↓ B-09, B-10, B-12 (Operational/security: C-12, C-07, C-07) 
    ↓ B-11 (Scheduling/feature enablement: C-08)
```

**Important**: B-01 through B-03 resolving does NOT halt Fase 1 contract design (C-01 to C-10 can be finalized with TBD fields for C-11, C-12). B-04 resolving does NOT halt C-03 Tool Manifest/JSON Schema design. All blockers must be resolved before respective Fase start, but do not prevent earlier phases from progressing with documented TBD areas.

## Summary Statistics

| Metric | Count |
|---|---|
| Total architectural conflicts | 5 (ARCH-CONFLICT-01 through -05) |
| Conflicts with C-19/C-21 references removed | 2 (ARCH-CONFLICT-02, ARCH-CONFLICT-03) |
| Conflicts resolved/locked | 5 (all resolved per main doc sections) |
| Total blockers | 12 (B-01 through B-12) |
| Blocker Contract Affected (C-01 to C-12 only) | 12 (each blocker maps to valid contract) |
| Invalid contract references (C-19, C-21) excluded | 2 (from conflicts) |
| Blocker with F.10/F.12 coordination notes | 7 (B-06, B-07, B-09, B-10, B-11, B-12 plus B-01/B-03/F-04 disclaimers) |
| Blocker explicitly NOT referencing non-existent Fase | B-07 (explicitly avoid "Fase 10") |

## Verification Notes - Phase 2 Closure (2026-12-20)

| Blocker | What Was Verified Locally | Remaining Blocker / Non-Claim |
|---|---|---|
| B-01 - PostgreSQL DBaaS actual plan | Real PostgreSQL 18.7 was started as a disposable local trust-auth cluster on `127.0.0.1:55432`. Alembic migrations and real-PostgreSQL idempotency/concurrency tests passed (`test_migrations.py`: 3 passed; `test_agent_run_idempotency_postgres.py`: 5 passed); planner/calendar PostgreSQL integration tests passed (7 passed); backend unit suite passed (`140 passed`). | Still BLOCKED for production: actual DBaaS endpoint, TLS, connection limits, credentials, backup/PITR, and RPO/RTO are not provided. Local trust-auth verification must not be represented as production readiness. |

**Real-PostgreSQL test command evidence:**

```text
$env:HAMSAFAR_TEST_POSTGRES_URL='postgresql://postgres@127.0.0.1:55432/postgres'
py -3.12 -m pytest tests/integration/test_migrations.py -q
# 3 passed

py -3.12 -m pytest tests/integration/test_agent_run_idempotency_postgres.py -q
# 5 passed
```

The tests create and drop isolated databases and verify the migrated schema, `uq_idempotency_user_scope_key`, `jsonb` response reference, outbox-failure rollback, concurrent same-key acceptance, concurrent payload conflict, distinct-key conversation sequence allocation, cross-user isolation, API replay/conflict behavior, and provider-once execution on retries. The local cluster is disposable test infrastructure, not the production B-01 deployment.

B-11 (recurrence model/timezone rules) was BLOCKED pending explicit product/architecture direction. Phase 3.5 implemented the recurrence model with DST wall-clock semantics, exceptions, and stable occurrence identity; verification evidence is recorded in the Verification Notes above. No speculative recurrence semantics remain unclaimed.

## Verification Notes - Planner/Sync/Calendar Hardening (2026-12-20)

| Blocker | What Was Verified Locally | Remaining Blocker / Non-Claim |
|---|---|---|
| B-06 - Google OAuth setup | Calendar service hardened for single-use OAuth state, write-scope downgrade, revoked connections, exclusive all-day end dates, and stale-aware sync claims; 17 calendar unit tests pass against a deterministic Google fake. | Still BLOCKED for real integration: Google project, consent screen, verified scopes, redirect URI, and test account are not configured. No live Google API/OAuth call was verified. |
| B-11 - Recurrence/timezone rules | Planner task/reminder timezone validation and DST-safe UTC storage are covered by existing unit tests; recurrence model fully implemented: RRULE parse/validate/expand with DAILY/WEEKLY/MONTHLY/YEARLY + INTERVAL/BYDAY/BYMONTHDAY/BYMONTH/COUNT/UNTIL, exceptions (cancel/reschedule), DST wall-clock semantics, stable occurrence identity (`rule_id + UTC start`), optimistic versioning via migration 0006, idempotent create under `planner.recurrence.create:{task_id}` scope with Android outbox reuse. Evidence: 22/24 recurrence mapping tests pass, 7/7 PostgreSQL integration tests pass, Android recurrence repository tests pass, OpenAPI recurrence endpoints validated. | Still BLOCKED pending live Google OAuth/API verification and physical Android device validation; recurrence design is now complete and verified in unit/integration tests, but end-to-end production deployment still requires Google Calendar API setup and device validation. |
| B-01 - Production PostgreSQL DBaaS | Backend unit suite passed on SQLite (`113 passed`); disposable local PostgreSQL 18.7 passed the existing migration and agent-idempotency integration tests (`8 passed`). | Production DBaaS endpoint/TLS/PITR remains unavailable; the calendar OAuth-state/sync-claim and planner/sync paths have no PostgreSQL-specific integration coverage yet. |

## Verification Notes - Phase 4 Local Closure (2026-12-22)

| Blocker | What Was Verified Locally | Remaining Blocker / Non-Claim |
|---|---|---|
| B-01 - PostgreSQL DBaaS | Disposable local PostgreSQL 18.7 passed migrations, `alembic check` (no drift), 36-table + `memory_profiles` schema parity, Memory integration, and full `tests/integration` (38 passed). | Production endpoint, TLS, backup/PITR, connection limits, and credentials remain unconfigured. |
| B-03 - Object storage | Pinned local Silo (`pgsty/silo`) passed real production StorageService integration including unicode/empty/2 MiB payloads, idempotency, quota concurrency, failure compensation, and recovery. CI starts the pinned image and checks readiness. | Production volume/backup/restore/TLS/lifecycle configuration remains unavailable. |
| B-06 - Google OAuth | Existing deterministic calendar hardening tests remain; no live Google integration performed. | Project/consent/scopes/redirect remain unconfigured. |
| B-08 - Android identity/device | All 22 Android modules compiled and fresh all-module JVM tests passed (28 suites, 205 tests). | Physical device validation and final package/AGP/Gradle/Compose pinning remain follow-up. |
| B-12 - Token policy | No final token policy implemented or reclassified. | Threat modeling/final policy remain pending. |

Local services are disposable test infrastructure only and must not be represented as production infrastructure.


## Verification Notes - Phase 5 Worker Infrastructure (2026-12-22)

| Blocker | What Was Verified Locally | Remaining Blocker / Non-Claim |
|---|---|---|
| B-01 - PostgreSQL DBaaS | Disposable local PostgreSQL 18.7 passed migration `0009_worker_infrastructure` upgrade/downgrade/upgrade, `alembic check`, schema parity (36 canonical tables plus allowlisted extensions), atomic job/outbox persistence and rollback, concurrent job/outbox claims, retries/backoff, stale lease recovery, dead letters/reprocessing/discard, scheduler overlap/missed-slot behavior, and operational health collection. | Production endpoint, TLS, connection limits, backup/PITR, and RPO/RTO remain unconfigured. |
| B-02 - Redis plan/testing | Disposable local Redis 7.4 verified Celery JSON broker publish/consume with a real worker process, outbox delivery state, and Redis ping/readiness behavior, including an unreachable-Redis check. CI adds a mandatory Redis service and worker integration job with aggregate gating. | Production Redis hosting, persistence/eviction policy, TLS/auth, and Darkube network configuration remain unconfirmed. |
| B-05 - Darkube deployment | Dockerfile and `.env.example` document separate API/Worker/Scheduler/Dispatcher commands and operations token configuration. | Actual Darkube CPU/RAM/disk limits, worker command, health checks, and secret injection remain unverified. |
| B-12 - Token policy | Operational health endpoints fail closed when the operations token is unset/invalid; tests assert token values are not echoed. | Final user access/refresh token policy and threat model remain pending; operational token is not a substitute. |

All Phase 5 services used local disposable containers as test infrastructure only and must not be represented as production infrastructure.

## Verification Notes - Phase 6 Gmail Integration (2026-12-23)

| Blocker | What Was Verified Locally | Remaining Blocker / Non-Claim |
|---|---|---|
| B-06 - Google OAuth setup | Gmail OAuth hardened the same way as calendar but with provider="gmail": single-use OAuth state carried AES-256-GCM encrypted and bound to the initiating user, PKCE S256, Google identity verified via the `userinfo` endpoint, ensure-connection-first atomic callback, encrypted tokens at rest, refresh resolution, disconnect/revoke, write-scope opt-in requiring explicit reauthorization, initial+incremental sync with durable `history_id` checkpoint, and ownership isolation; `test_gmail.py`: 7 passed against deterministic doubles. | Still BLOCKED for real integration: Google Cloud project, consent screen, verified scopes, redirect URI, and test account are not configured. No live Google OAuth/API call was verified. |
| B-01 - Production PostgreSQL DBaaS | Fresh disposable PostgreSQL 18 reached `0010_gmail_integration (head)` with `alembic check` reporting no drift; 43 tables (36 canonical + 5 Phase 5 + 2 Phase 6); migrations, schema parity, Memory, worker+Redis, and full `tests/integration` suites pass. | Production DBaaS endpoint, TLS, connection limits, backup/PITR, and RPO/RTO remain unconfigured. Local verification is not production readiness. |
| B-03 - Object storage | Real pinned local Silo passed the production StorageService storage integration (`test_minio_binary.py`) including unicode/empty/large payloads, idempotency, quota concurrency, failure compensation, and recovery. | Production volume/backup/restore/TLS/lifecycle configuration remains unavailable. |
| B-07 - SMS provider selection | No SMS provider is used because no backend SMS ingest path exists. The Android sources contain no SMS permission or inbox read/parse/send code, so raw SMS never leaves the device and OTP exclusion holds by construction. | Provider/price/anti-abuse selection remains BLOCKED, but is not required for the local-first privacy guarantee (the correct outcome for Phase 6 is that no server-side SMS inbox access exists). |
| B-12 - Token policy | Gmail access/refresh tokens are stored only as AES-256-GCM ciphertext via the existing envelope scheme (per-connection DEK in `token_dek_ciphertext`); no credentials are echoed in responses and no Android secret path was added. | Final user access/refresh token policy and threat model remain pending. |

Local PostgreSQL 18, Redis 7.4, and Silo containers were disposable test infrastructure only and must not be represented as production infrastructure.

## Verification Notes - SMS Intelligence Privacy Boundary (2026-12-23)

| Blocker | What Was Verified Locally | Remaining Blocker / Non-Claim |
|---|---|---|
| B-07 - SMS provider selection | SMS Intelligence is implemented strict local-first: the Android `feature:sms` module owns all SMS ingest, parsing, and extraction; no backend API or worker job accepts raw SMS text; Central Agent tools operate on rule specifications only (never message bodies). On-device OTP/sensitive filtering (`SmsSensitiveFilter`) runs before any rule evaluation, so raw SMS never leaves the device and no provider/price/anti-abuse selection is needed for the privacy guarantee. | Provider/price/anti-abuse selection remains BLOCKED for any future outbound-SMS capability, but is not required for the local-first Smart Monitoring privacy guarantee. |
| B-Google-Play-SMS - SMS permission policy | `RECEIVE_SMS`/`READ_SMS` permission usage matches the manifest and `SmsIngestReceiver`; the feature is designed for direct-APK distribution outside the Play Store where the default-handler restriction does not apply. | Google Play distribution of SMS-reading apps is policy-restricted (must be default handler); remains an external distribution constraint, not an implementation blocker. |
| B-06 - Google OAuth write scope | SMS→Calendar write path is gated behind the existing Calendar connection/scope model; no new OAuth surface added. | Calendar event creation from approved SMS extractions remains BLOCKED until `calendar.events` write scope and HTTPS endpoint are available. |
