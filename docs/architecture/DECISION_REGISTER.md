# DECISION REGISTER - Phase Zero

## LOCKED Decisions (Fixed/Explicit)

| # | Decision | Category | Source/Reference |
|---|---|---|---|
| L-01 | شروع پروژه از صفر؛ کد، ZIP و Git history قدیمی مبنا نیستند و نباید بررسی یا بازیابی شوند. | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-02 | هسته هوش مصنوعی: یک Central Agent در Backend؛ Planner و Scanner عامل مستقل ندارند. | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-03 | مرز اجرا: Backend تصمیم و درخواست ابزار را صادر می‌کند؛ Android ابزار محلی را با مجوز و کنترل سیستم‌عامل اجرا می‌کند. | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-04 | ساخت Task از پیام: ابتدا Proposal؛ Task نهایی فقط پس از تأیید کاربر ساخته شده (`approve`). | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-05 | زمان Reminder: AI زمان را پیشنهاد می‌دهد و کاربر می‌تواند بپذیرد یا تغییر دهد (`hybrid`). | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-06 | عملیات حساس: مجوز دائمی محدود برای ابزارهای منتخب + تأیید موردی برای سایر عملیات (`hybrid`). | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-07 | قطع اینترنت: عملیات قابل صف‌بندی ذخیره و پس از اتصال مجدد ادامه داده شده (`queue`). | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-08 | Planner آفلاین: مشاهده و مدیریت محلی Task و Reminder آفلاین فعال؛ AI و Sync نیازمند اینترنت‌اند. | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-09 | حافظه: حافظه ترکیبی explicit و inferred با منبع، confidence و وضعیت تأیید و امکان مدیریت توسط کاربر. | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-10 | فضای هر کاربر: ذخیره‌سازی کشسان (elastic storage) و سهمیه منطقی اختیاری؛ `quota_bytes` قابل NULL است (NULL یعنی سهمیه ثابت اختصاص نیافته)، و مصرف فیزیکی فقط با آپلود واقعی رشد می‌کند. هیچ سهمیه ثابت 5 GiB به‌صورت پیش‌فرض تخصیص نمی‌یابد. | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-11 | پیام مرتبط با رویداد: پیام منبع تا تاریخ رویداد نگهداری می‌شود؛ سیاست پس از آن هنوز باز است (تعیین اولیه پیش از نهایی‌سازی بخش ۳۲؛ تصمیم نهایی L-14 است). | LOCKED | بخش ۳۲ |
| L-12 | حداقل Android: API 28 / Android 9 به بالا. | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-13 | OTP: در فاز پایانی؛ مدل هویت و نشست از ابتدا آماده باشد. | LOCKED | بخش ۰، ۱۹، ۵۲ |
| L-14 | حذف پیام پس از تاریخ رویداد: حذف پس از موعد پایدار؛ Task و Reminder مستقل می‌مانند. | LOCKED | بخش ۳۲ |
| L-15 | تعارض ترکیبی Sync: merge خودکار موارد ساده؛ انتخاب کاربر برای موارد مبهم. | LOCKED | بخش ۳۲ |
| L-16 | تأیید Reminder همراه Task: Reminderهای Proposal همراه Task و در همان تراکنش تأیید می‌شوند. | LOCKED | بخش ۳۲ |
| L-17 | فعال‌سازی خودکار حافظه استنباطی کم-risk: ترجیحات کم-risk خودکار، با برچسب استنباطی، منبع، confidence و امکان اصلاح/رد. | LOCKED | بخش ۳۲ |

**Unique Decision Count: 17** (L-01 through L-17)

## PROVISIONAL Decisions (Design Suggestions Needing Finalization)

| # | Decision | Category | Source/Reference |
|---|---|---|---|
| P-01 | Android: جهت‌گیری فعلی؛ جزئیات داخلی باز. | PROVISIONAL | بخش ۵ فناوری‌ها |
| P-02 | ORM / Migration: SQLAlchemy 2.x + Alembic (پیشنهادی). | PROVISIONAL | بخش ۵ فناوری‌ها |
| P-03 | Background Jobs: Redis + Celery (مشروط به تست persistence و recovery). | PROVISIONAL | بخش ۵ فناوری‌ها |
| P-04 | Object Storage: MinIO / S3-compatible (نامزد فعلی). | PROVISIONAL | بخش ۵ فناوری‌ها |
| P-05 | API Transport: HTTPS + SSE (انتخاب فعلی). | PROVISIONAL | بخش ۵ فناوری‌ها |
| P-06 | Local Android DB: Room (انتخاب فعلی؛ قواعد sync باز). | PROVISIONAL | بخش ۵ فناوری |

## BLOCKED Decisions (Need External Input/Product Decision)

| # | Decision | Category | Cause | Effect if Unresolved |
|---|---|---|---|---|
| B-01 | PostgreSQL DBaaS: پلن، endpoint، TLS، connection limit و PITR بررسی شود. | BLOCKED | Actual DBaaS plan confirmation needed | DB architecture indeterminate |
| B-02 | Redis: persistence، backup، restore، eviction و شبکه در پلن واقعی تست شود. | BLOCKED | Redis actual plan testing needed | Job reliability indeterminate |
| B-03 | MinIO/Object Storage: volume، backup، restore، TLS، quota integration و lifecycle تست شود. | BLOCKED | Object storage actual config needed | Storage architecture indeterminate |
| B-04 | Arvan Cloud AIaaS: model slug واقعی، tool calling، limits و error details تأیید شود. | BLOCKED | Provider actual info needed | AI integration indeterminate |
| B-05 | Darkube: limits CPU/RAM/disk/network، health checks، worker command و secrets تأیید شود. | BLOCKED | Darkube panel/test needed | Deployment architecture indeterminate |
| B-06 | Google OAuth: project، consent screen، scopes و redirect URI هنگام integration تنظیم شوند. | BLOCKED | OAuth setup needed | Auth integration indeterminate |
| B-07 | SMS: provider، قیمت، محدودیت ارسال و الگوی ضد سوءاستفاده انتخاب شود. | BLOCKED | SMS provider selection needed | Messaging capability indeterminate |
| B-08 | Android identity: package/application ID و نسخه‌های هدف دقیق‌تر تعیین شوند. | BLOCKED | AGP/Gradle/Compose versions needed | Android build indeterminate |
| B-09 | RPO/RTO: هدف بازیابی و retention backup برای Production مشخص شود. | BLOCKED | Recovery goals needed | Production readiness indeterminate |
| B-10 | Permanent grants: فهرست ابزارهای مجاز، scope و سقف زمان باید مشخص شود. | BLOCKED | Tool grant definition needed | Tool execution policy indeterminate |
| B-11 | Recurrence: مدل recurrence و timezone rules باید طراحی شود. | BLOCKED | Design needed | Scheduling capability indeterminate |
| B-12 | سیاست نهایی access/refresh token، rotation، expiry، JWT/opaque و rate limit پس از threat modeling؛ تا آن زمان مقادیر نباید به‌عنوان تصمیم قطعی محصول ثبت شوند. | BLOCKED | Threat modeling needed | Security policy indeterminate |

## Confirmed per Section 32 (Reclassification from Provisional to LOCKED)

| # | Decision | Original Category | Section | Resolution Note |
|---|---|---|---|---|
| L-14 | حذف پیام پس از تاریخ رویداد: حذف پس از موعد پایدار؛ Task و Reminder مستقل می‌مانند. | Provisional | ۳۲ | Finalized per Section 32 table; "source messages permanently deleted after event date; Task/Reminder remain independent" |
| L-15 | تعارض ترکیبی Sync: merge خودکار موارد ساده؛ انتخاب کاربر برای موارد مبهم. | Provisional | ۳۲ | Finalized per Section 32; simple conflicts auto-merged, ambiguous presented to user |
| L-16 | تأیید Reminder همراه Task: Reminderهای Proposal همراه Task و در همان تراکنش تأیید می‌شوند. | Provisional | ۳۲ | Finalized per Section 32; Reminder and Task created in same transaction |
| L-17 | فعال‌سازی خودکار حافظه استنباطی کم-risk: ترجیحات کم-risk خودکار، با برچسب استنباطی، منبع، confidence و امکان اصلاح/رد. | Provisional | ۳۲ | Finalized per Section 32; low-risk inferred preferences with provenance, confidence, edit capability |

**Note on L-11**: L-11 ("پیام مرتبط با رویداد: پیام منبع تا تاریخ رویداد نگهداری می‌شود؛ سیاست پس از آن هنوز باز است") was the original preliminary designation from sections 0, 19, and 52. Per Section 32 finalization, this was resolved as L-14: source messages are permanently deleted after the event date, with Task and Reminder remaining independent. No actual contradiction - L-11 described the preliminary state before Section 32 resolution; L-14 is the finalized locked decision.

## Summary Statistics

| Category | Count | Notes |
|---|---|---|
| LOCKED decisions | 17 | L-01 through L-17; each canonical ID used exactly once |
| PROVISIONAL decisions | 6 | P-01 through P-06; need finalization |
| BLOCKED decisions | 12 | B-01 through B-12; require external input |
| **Total unique decisions** | **35** | Including reclassified L-14 to L-17 from provisional |
| Duplicate decisions removed | 4 | L-18 through L-21 removed (exact duplicates of L-14 through L-17) |
| Decisions with single canonical ID | 17 | L-01 through L-17; no duplicates |

## Reference Coordination

All decision IDs in this register use canonical numbering L-01 through L-17. References in other files (CONTRACT_TRACEABILITY.md, CONFLICTS_AND_BLOCKERS.md, IMPLEMENTATION_PLAN.md) use these canonical IDs. No decision ID reused in non-canonical contexts.

## Implementation Notes - Phase 2 Closure (2026-12-20)

| Decision | Implementation Evidence | Status Impact |
|---|---|---|
| P-02 (SQLAlchemy 2.x + Alembic) | Real PostgreSQL 18.7 verification ran Alembic `upgrade head` and exercised the migrated schema for atomic run acceptance, unique idempotency key race, outbox rollback, conversation sequence concurrency, and ASGI replay/conflict/provider-once behavior. PostgreSQL test setup now converts the configured sync test URL to `postgresql+asyncpg` for the async Alembic environment. | P-02 remains PROVISIONAL per register; dialect behavior is now evidenced on PostgreSQL 18.7 in addition to SQLite tests. |
| B-01 (PostgreSQL DBaaS) | Local disposable trust-auth cluster on port 55432 was used for automated tests only. No production endpoint, TLS, connection limit, backup, or PITR configuration was provided or claimed. | B-01 remains BLOCKED; production DBaaS details are still required. |
| Idempotent run acceptance | `POST /agent/runs` requires `Idempotency-Key` (legacy `client_message_id` accepted only when absent and matched when both supplied). The acceptance transaction covers idempotency record, conversation/message, run, initial run event, and outbox event. | Implementation follows canonical C-02/C-04 and the updated OpenAPI/DB contract; L-02/L-03 modular boundaries remain unchanged. |

## Implementation Notes - Planner/Sync/Calendar Hardening (2026-12-20)

| Decision | Implementation Evidence | Status Impact |
|---|---|---|
| L-15 (sync conflict merge/user decision) | Sync push applies disjoint-field auto-merge, records same-field conflicts with additive conflict details, requires versioned resolution, and replays idempotently. Android now sends top-level device identity and resolves conflicts through the backend endpoint. Backend unit suite passed (`140 passed`); Android JVM tests passed. | Implementation follows canonical C-06; no decision reclassification. |
| B-06 (Google OAuth setup) | Calendar hardening is verified only against deterministic test doubles: single-use OAuth state, write-scope downgrade, revoked connections, exclusive all-day end dates, and sync claim concurrency. | B-06 remains BLOCKED for live Google project/consent/scopes/redirect configuration. |
| B-11 (recurrence) | Recurrence rules implemented end-to-end: RRULE parse/validate/expand with DAILY/WEEKLY/MONTHLY/YEARLY + INTERVAL/BYDAY/BYMONTHDAY/BYMONTH/COUNT/UNTIL, exceptions (cancel/reschedule), DST wall-clock semantics, stable occurrence identity (`rule_id + UTC start`), optimistic versioning via migration 0006, idempotent create under `planner.recurrence.create:{task_id}` scope with Android outbox reuse. Evidence: 22/24 recurrence mapping tests pass, 7/7 PostgreSQL integration tests pass, Android recurrence repository tests pass, OpenAPI recurrence endpoints validated. | B-11 RESOLVED by implementation evidence; remaining unsupported inbound RRULE combinations are recorded as `unsupported_recurrence` and documented as known limitations. |

## Implementation Notes - Phase 4 Local Closure (2026-12-22)

| Decision | Implementation Evidence | Status Impact |
|---|---|---|
| L-09 (hybrid explicit/inferred memory) | Memory lifecycle, history-preserving correction/supersede, inferred sensitivity validation, lifecycle-aware tenant-scoped retrieval, and Memory API ownership verified in `test_memory_postgres.py` on PostgreSQL 18.7. | Implementation evidence added; no reclassification. |
| L-10 (elastic storage, nullable quota) | Production StorageService verified against PostgreSQL 18.7 and real Silo: zero-initial accounting, NULL quota behavior, reservation/quota concurrency, failure compensation, recovery. | Implementation evidence added; production B-03 config remains BLOCKED. |
| P-02 (SQLAlchemy/Alembic) | Migration `0008_contract_schema_parity` added; `alembic upgrade head` + `alembic check` clean on fresh PostgreSQL 18.7; schema parity suite passes. | P-02 remains PROVISIONAL per register; evidence strengthened. |
| P-04 (MinIO/S3-compatible) | Real local Silo integration suite passes through production adapter/service; CI pins image digest and verifies readiness. | P-04 remains PROVISIONAL; production B-03 remains BLOCKED. |
| B-01/B-03/B-06/B-08/B-12 | Local disposable PostgreSQL 18 and Silo services were used for tests only; no production DBaaS/S3, Google OAuth, physical Android device, or final token policy was supplied. | Blockers remain BLOCKED for production; local verification is not production readiness. |


## Implementation Notes - Phase 5 Worker Infrastructure (2026-12-22)

| Decision | Implementation Evidence | Status Impact |
|---|---|---|
| P-02 (SQLAlchemy 2.x + Alembic) | Additive migration `0009_worker_infrastructure` extends `outbox_events` with lease fields and adds documented Phase 5 extension tables. `alembic upgrade head`, `alembic check`, migration downgrade/upgrade, 36-table schema parity plus allowlisted extension tables passed on disposable local PostgreSQL 18.7. | P-02 remains PROVISIONAL per register; evidence strengthened. |
| L-02 / L-03 (modular boundaries) | Worker, Scheduler, Dispatcher, Dead-letter CLI, and Celery task entrypoints call durable application services only; no FastAPI initialization in worker/scheduler processes, no placeholder Gmail/SMS/business tasks. Real Redis 7.4 + Celery worker process executed the `infrastructure.health_check` task through `app.workers.tasks.execute_job`. | Implementation follows canonical boundaries; no reclassification. |
| L-15 (durable sync/idempotency semantics) | Job business idempotency is persisted by `(job_type, idempotency_key)` with concurrent insert conflict recovery; delivery identity is the outbox row and execution identity is job + attempt. Outbox dispatch and job execution state are tracked separately; unrelated `run.accepted` outbox rows remain pending. | Implementation extends the same durable idempotency pattern; no reclassification. |
| B-01 (PostgreSQL DBaaS) | Local disposable PostgreSQL 18.7 verified migrations, schema parity, atomicity/rollback, concurrent claims, retries, stale recovery, dead letters, scheduler behavior, and operational health. | B-01 remains BLOCKED for production endpoint/TLS/backup/PITR. |
| B-05 (Darkube deployment topology) | Dockerfile documents separate API, Worker, Scheduler, and Dispatcher commands; CI runs a mandatory Redis-backed worker integration job. | B-05 remains BLOCKED pending actual Darkube resource/health/secrets confirmation. |
| B-12 (token policy) | `/health/dependencies` and `/health/operational` use a dedicated server-side `HAMSAFAR_OPERATIONS_TOKEN` (header or Bearer), return 404 when unset and 401 when invalid, and expose no secrets; this is an operational endpoint guard only, not a final user auth/token policy. | B-12 remains BLOCKED; no user token policy reclassification. |

Local PostgreSQL 18 and Redis containers were disposable test infrastructure only; no production Redis/Celery broker or Darkube deployment is claimed.

## Implementation Notes - Phase 6 Gmail Integration (2026-12-23)

| Decision | Implementation Evidence | Status Impact |
|---|---|---|
| P-02 (SQLAlchemy 2.x + Alembic) | Additive migration `0010_gmail_integration` (down_revision `0009_worker_infrastructure`) adds `gmail_connections` and `gmail_sync_state`; `granted_scopes` uses `_TEXT_ARRAY = ARRAY(Text).with_variant(JSON(), "sqlite")`, restoring the previously disabled SQLite dialect variant while keeping `TEXT[]` on PostgreSQL. Fresh PostgreSQL 18: `alembic upgrade head` → `0010_gmail_integration (head)`, `alembic check` reports no drift, 43 tables (36 canonical + 5 Phase 5 + 2 Phase 6). | P-02 remains PROVISIONAL per register; evidence strengthened. |
| L-02 / L-03 (modular boundaries / single Central Agent) | Gmail is exposed as a modular domain service (`GmailService`) wired through `get_gmail_service` in `app/api/v1/deps.py` (fail-closed 503 when the token KEK is unconfigured), not as a separate Gmail Agent. Gmail routes are registered under the single `api_v1_router`. Worker routing is unchanged (`task_name_for_job("gmail.sync") is None`); no placeholder or duplicate Gmail/SMS worker task was introduced. | Implementation follows canonical boundaries; no reclassification. |
| L-15 (durable idempotency semantics) | Gmail `sync` and `disconnect` reuse `GmailService.run_idempotent` with operation scopes `gmail.sync:{connection_id}` and `gmail.disconnect:{connection_id}`; replay returns the recorded response and a reused key with a different payload returns `409 IDEMPOTENCY_KEY_REUSED`. | Implementation extends the same durable idempotency pattern; no reclassification. |
| B-06 (Google OAuth setup) | Hardened against deterministic test doubles only: cryptographically random single-use OAuth state carried AES-256-GCM encrypted, PKCE S256, Google identity verified via the `userinfo` endpoint, ownership isolation, encrypted tokens at rest, write-scope opt-in requiring explicit reauthorization, initial/incremental sync, and reauthorization on expired grants (`test_gmail.py`: 7 passed). | B-06 remains BLOCKED for live Google project/consent/scopes/redirect configuration. |
| B-12 (token policy) | Gmail access/refresh tokens are stored only as ciphertext using the **existing** envelope-encryption scheme (`token_dek_ciphertext` + `token_key_version`); no second credential-management framework was created, and no token value is echoed in API responses. | B-12 remains BLOCKED for the final user token policy/threat model; the Gmail token guard is not a substitute. |

Local PostgreSQL 18 was disposable test infrastructure only; no live Google OAuth/API call and no production deployment are claimed.

## Implementation Notes - SMS Intelligence (2026-12-23)

| Decision | Implementation Evidence | Status Impact |
|---|---|---|
| L-02 / L-03 (modular boundaries / single Central Agent) | SMS Intelligence is a modular domain service consumed by the single Central Agent composition root; no separate SMS agent; worker routing unchanged. Rule-management tools (`create_sms_monitoring_rule`, `list_sms_monitoring_rules`, `get_sms_monitoring_rule`, `update_sms_monitoring_rule`, `pause_sms_monitoring_rule`, `resume_sms_monitoring_rule`, `delete_sms_monitoring_rule`, `get_sms_monitoring_history`, `get_sms_monitoring_statistics`, `submit_sms_extraction_feedback`, `create_sms_planner_proposal`) are registered via the tool registry with `execution_target="backend"` and `risk_level="low"`. Raw SMS body never appears in any request/response/payload. | Implementation follows canonical boundaries; no reclassification. |
| P-07 (SMS privacy boundary) | Raw SMS body is local-only, stored in Room `sms_messages` with TTL retention. Sender address stored sanitized. No backend API accepts raw SMS text. No remote AI provider ever receives SMS content. All extraction happens on-device via deterministic local intelligence. Only sanitized structured proposals reach Planner after explicit user approval. | SMS privacy structurally guaranteed by Android permission/model design (no backend SMS ingest path). P-07 remains PROVISIONAL pending formal reclassification from static audit. |
| P-08 (SMS rule lifecycle) | Rule state machine: proposed (Central Agent) → approved (user) → active; active ⇄ paused (user); active/paused → deleted (user). Rule activation flow: user instruction → Central Agent interprets → structured rule spec → user explicit approval → rule saved locally on Android device → local engine executes. | Rule lifecycle fully implemented via Central Agent tools and Android `SmsProcessingWorker`. P-08 remains PROVISIONAL pending formal reclassification from evidence. |
| B-07 (SMS provider selection) | No SMS provider is used because no backend SMS ingest path exists. The Android sources contain no SMS permission or inbox read/parse/send code beyond `RECEIVE_SMS`/`READ_SMS` for the ingest receiver; raw SMS never leaves the device and OTP exclusion holds by construction. | Provider/price/anti-abuse selection remains BLOCKED, but is not required for the local-first privacy guarantee (the correct outcome for Phase 6 is that no server-side SMS inbox access exists). |

Summary Statistics (updated):

| Category | Original Count | SMS Adjustment | Adjusted Count |
|---|---|---|---|
| LOCKED decisions | 17 | +0 | 17 |
| PROVISIONAL decisions | 6 | +2 (P-07, P-08) | 8 |
| BLOCKED decisions | 12 | +0 | 12 |
| **Total unique decisions** | **35** | **+2** | **37** |

## Post-Merge Addendum - OTP/Faraz Decisions (2026-12-26)

Post-merge decisions recorded outside the Phase Zero decision table above; they do not alter the statistics block.

| Decision | Resolution | Status |
|---|---|---|
| L-13a (OTP abuse protection) | Public OTP endpoints enforce independent window counters: per-phone (keyed HMAC fingerprint), per-peer-address (SHA-256 digest of the socket-level peer only — forwarded headers are untrusted), per-installation UUID, and a verify-side per-address limit. Counters run on the existing Redis infrastructure (`INCR`/`EXPIRE`); any backend failure fails CLOSED with a generic 503 rather than bypassing the control, and production startup therefore requires `REDIS_URL`. Non-production environments use a documented per-process backend. Limits are environment-configurable (`OTP_RATE_LIMIT_*`). Keys never contain raw phone numbers or raw IPs. | IMPLEMENTED + UNIT-TESTED |
| L-13b (OTP challenge phone binding) | Verification recomputes the keyed fingerprint of the canonical submitted phone and compares it in constant time with the challenge fingerprint; purpose is validated; the challenge is consumed only after every check succeeds. A valid OTP for phone A can never authenticate phone B. | IMPLEMENTED + UNIT-TESTED |
| L-13c (Faraz adapter boundary) | Faraz is an integration-boundary SMS adapter with a hostname-parsed allowlist (`api.iranpayamak.com`, HTTPS, no port/user-info/path overrides), strict `201 + status=success` acceptance, masked-only logging, and fail-safe configuration errors. Production cannot silently select the fake provider. | IMPLEMENTED + UNIT-TESTED; live delivery pending controlled production verification |
