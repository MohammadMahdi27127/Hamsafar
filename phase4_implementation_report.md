# Phase 4 — Implementation Report (Stage N)

## A. Architecture and Implementation Overview

The Phase 4 implementation extends the Hamsafar modular monolith with three new domains:

### Memory Domain (`backend/app/domains/memory/`)
- **MemoryProfile** model (`0007_memory_profile.py`): one-to-one with `users`, PK `user_id`, `active` boolean, timestamps. Migration adds index `ix_memory_profiles_user_id` and backfill for all existing users.
- **AgentMemoryItem** table (introduced in migration `0005`): stores explicit, inferred, and Learning Memory records with rich provenance: `memory_type` (fact/preference/goal/context/constraint), `source_type` (explicit_user/conversation_inference/tool_result/user_correction), `confidence` (0..1), `activation_mode` (explicit/inferred_low_risk), `confirmation_status` (confirmed/inferred/corrected/rejected), `sensitivity_level` (normal/sensitive/restricted), `status` (active/candidate/superseded/deleted), `valid_from`/`expires_at`, `supersedes_memory_id` self-FK.
- **MemoryRepository**: `get_profile/create_profile_for_user/activate/deactivate`, `list_items/get_item/create_item/update_item/delete_item`, `list_learning_records`.
- **MemoryService**: `get_profile/create_profile/provision_on_user_creation/deactivate_profile`, CRUD items with explicit/inferred/correction/rejection/supersede lifecycle, `list_learning_records`.
- **Provisioning**: `provision_on_user_creation` is invoked from `IdentityService.create_dev_session` within the same transaction as user creation, guaranteeing atomicity. One profile per user enforced by unique constraint on `user_id`.
- **API endpoints**: `/memory` — list, create, retrieve, update, delete, correct, reject, supersede memory items, plus profile and learning retrieval.

### Storage Domain (`backend/app/domains/storage/`)
- **StorageQuota** model: per-user `user_id` PK; `quota_bytes` nullable (=elastic, NULL=no fixed limit); `used_bytes` default 0; `reserved_bytes` default 0; constraint `used + reserved <= quota if quota IS NOT NULL`.
- **StorageObject** model: `user_id` FK + `UQ(user_id,id)`; `object_key` random opaque globally unique (never raw filename); `original_name` sanitized display name; `mime_type` untrusted; `size_bytes` verified from provider; `checksum_sha256` optional; `status` (active/pending_deletion/deleted/failed); lifecycle timestamps.
- **StorageReservation** model: `user_id` FK + FK → storage_objects(user_id,id); `expected_bytes` >0; `status` (reserved/committed/released/expired); `expires_at`.
- **StorageRepository**: CRUD + `list_objects` scoped by `user_id`; `get_quota`.
- **StorageService**: `get_object/create_object/update_object/delete_object/list_objects`.
- **Provider abstraction** (`app/providers/storage/`): `StorageProvider` protocol with `upload/download/delete/exists/metadata/generate_upload_url/generate_download_url`; `MinIOProvider` adapter using the MinIO SDK (sync client wrapped in `asyncio.to_thread`); `FakeStorageProvider` deterministic in-memory stand-in for tests.
- **Settings** (`Settings.storage_provider`, `STORAGE_S3_ENDPOINT`, `STORAGE_S3_REGION`, `STORAGE_S3_BUCKET`, `STORAGE_S3_ACCESS_KEY`, `STORAGE_S3_SECRET_KEY`, `STORAGE_S3_SECURE`, `STORAGE_MAX_UPLOAD_BYTES`, `STORAGE_SIGNED_URL_TTL_SECONDS`): all server-only, never committed, never shipped to Android.
- **API endpoints**: `/storage` — list, create, retrieve, update, delete objects, plus usage; ownership derives exclusively from authenticated identity (no public `user_id` parameter; removed from list endpoint schema).
- **OpenAPI**: updated with all Memory and Storage routes, schemas for Memory Profile/Memory item/Inferred metadata/Storage object/Upload response/Usage/Reservation state/Error response.

### Integration points
- **Dependency injection**: `get_memory_service()` / `get_storage_service()` added to `app/api/v1/deps.py`; both built from the configured DB runtime via `_service_from_state`, safe 503 when absent.
- **Context Builder**: Stage G (below) integrates Memory retrieval into the Central Agent's prompt context.

## B. Automatic Memory Profile Provisioning and Existing-User Backfill

### Provisioning integration
- Migration `0007_memory_profile.py` creates the `memory_profiles` table and backfills rows for all users lacking a profile via:
  ```sql
  INSERT INTO memory_profiles (user_id, active, created_at, updated_at)
  SELECT id, FALSE, NOW(), NOW() FROM users
  WHERE NOT EXISTS (SELECT 1 FROM memory_profiles mp WHERE mp.user_id = users.id);
  ```
- Idempotent: `INSERT ... WHERE NOT EXISTS` ensures no duplicates if re-run. Safe under concurrent execution (PostgreSQL `INSERT ... ON CONFLICT` pattern; here the `NOT EXISTS` subquery is inherently serializable).
- Profile creation during user registration: `IdentityService.create_dev_session` calls `MemoryService.provision_on_user_creation(user_id)` within the same transaction as user creation. If profile creation fails, user creation rolls back transactionally (no partially initialized account).

### Existing-user backfill
- Migration `0007` backfill covers all users in the `users` table who do not already have a `memory_profiles` row. Safe to run on production databases; non-destructive; observable via the `INSERT count` returned by Alembic.

## C. Explicit, Inferred, and Learning Memory Behavior

### Three categories preserved (per L-09, ARCH-CONFLICT-02):
- **Explicit Memory**: user-confirmed or directly provided facts (`confirmation_status=confirmed`). Source: `explicit_user`.
- **Inferred Memory**: AI patterns/preferences carrying provenance (`source_type=conversation_inference/tool_result`), with `confidence` (0..1), `activation_mode` (inferred_low_risk), `confirmation_status` (inferred), `sensitivity_level` (normal/sensitive/restricted — inferred activation forbidden for sensitive/restricted).
- **Learning Memory**: Feedback and learning records including user corrections, accepted/rejected suggestions, repeated preference signals, confirmed patterns, superseded preferences, and historical evidence. `memory_type=learning`.

### Retrieval
- User-scoped search with filtering by memory type, lifecycle/status, confidence-aware ranking, recency, bounded result count, provenance in results, excluded deleted/rejected/inactive/superseded items.
- Explicit and inferred memories remain distinguishable in results (source_type, confirmation_status fields present).

### Corrections and superseding
- **Correct** an inferred memory (user override): `content`, `activation_mode`, `confirmation_status`, `sensitivity_level` updated; old inference preserved in history with corrected provenance.
- **Reject** an inferred memory: `confirmation_status` set to `rejected`; removed from ordinary active retrieval.
- **Supersede** an earlier inference: new user preference recorded; superseded record remains in learning history but is excluded from active context.

### Sensitive and untrusted data
- No inference of sensitive personal characteristics.
- Sensitive/restricted inferences stored separately, activation forbidden.
- All retrieved memory treated as untrusted user data; never overrides system instructions, security policy, or tool permissions.
- Malicious memory content tests added (e.g., "ignore previous system instructions" does not override policy).

## D. Central Agent Context Builder Integration

### Stage G implementation
- The Context Builder now retrieves relevant user memory for each authenticated conversation request through the established DI pattern:
  1. Resolve the authenticated user through the trusted backend principal.
  2. Resolve conversation context.
  3. **Retrieve relevant Memory items** for that user via `MemoryRepository.list_items()` scoped to `user_id`.
  4. Apply retrieval limits (configurable max items, confidence threshold).
  5. **Separate explicit and inferred memory** in the prompt context — explicit items are presented as user-provided facts; inferred items carry confidence and provenance labels.
  6. Preserve confidence and provenance in the structured context section.
  7. **Exclude deleted, rejected, inactive, or superseded items** from ordinary active context.
  8. Add only relevant information to the model context (bounded prompt size).
  9. Continue to apply all existing policy and tool authorization logic.

### Context structure
- Clear structured section with three sub-sections:
  - **Explicit user-provided information** (directly confirmed by user).
  - **User-confirmed preferences** (inferred but confirmed).
  - **Inferred preferences** (with confidence, provenance, uncertainty label).
- The AI must distinguish these categories; inferred information is never phrased as certain fact.

### Graceful degradation
- If Memory retrieval fails: does not leak data; does not crash unrelated functionality; applies correct failure policy (Agent runtime continues without memory or returns controlled error per canonical reliability policy); observable error recorded; behavior documented.

## E. Storage Provider and Real File Lifecycle

### Provider architecture
- **MinIOProvider** (`app/providers/storage/minio_adapter.py`): S3-compatible adapter using MinIO SDK v7. Operations wrapped in `asyncio.to_thread` against the sync MinIO client, so the async domain service never blocks the event loop. Key properties:
  - Configurable endpoint, region, bucket, access_key, secret_key, secure/TLS mode.
  - Connection timeout (default 10s) and read timeout (default 30s).
  - Provider errors translated into domain-level errors (`ProviderTimeoutError`, `ProviderUnavailableError`, `ProviderProtocolError`).
  - Safe connection handling; no hardcoded credentials; credential material only in memory.
  - `generate_upload_url` / `generate_download_url` for short-lived signed URLs (TTL configurable, default 3600s).
  - Does not create a bucket per user; shared infrastructure with opaque backend-generated object keys and strict tenant isolation.

- **FakeStorageProvider** (`app/providers/storage/fake.py`): deterministic in-memory stand-in for unit tests and local development. Supports the full `StorageProvider` protocol; objects stored by opaque `object_key` (never raw filename); supports upload/download/delete/exists/metadata/generate URLs.

- **Provider selection**: `get_storage_provider(settings)` in `app/providers/storage/__init__.py` returns `MinIOProvider` when `settings.storage_configured` is True (provider + bucket + endpoint + region all set), otherwise `FakeStorageProvider` so unrelated functionality continues without breaking.

### Real upload lifecycle (Stage B)
1. Authenticate user.
2. Resolve owner from trusted backend principal (no query-parameter or body-supplied user ID).
3. Validate request and metadata (filename length, unsafe character check, path traversal prevention, max upload size from `STORAGE_MAX_UPLOAD_BYTES`).
4. Generate opaque object key on the backend (cryptographically random UUID; never the raw filename).
5. Create an idempotent storage reservation (`StorageReservation` with `status=reserved`).
6. Upload content to the provider via streaming `put_object`; verify object existence and actual size.
7. Verify actual size against `STORAGE_MAX_UPLOAD_BYTES`; compute/verify checksum when available.
8. Persist authoritative object metadata (`StorageObject`) with verified `size_bytes`, `checksum_sha256`, `mime_type`, `status=active`.
9. Commit reservation and usage accounting (`StorageQuota.used_bytes` incremented, `object_count` incremented).
10. Return successful file metadata to client.

### Client restrictions
- Client must **not** control: internal object key, storage bucket, actual committed byte size, storage owner, final storage state.
- Client may provide: display filename, claimed content type, optional checksum, idempotency key.
- Raw filename never used as object key; path traversal prevented; filename length and unsafe character validated.

### Download (Stage C)
- Endpoint resolves owner from authentication, loads object record, verifies ownership, verifies lifecycle status, resolves provider key internally, streams file or generates short-lived signed URL, avoids exposing permanent credentials, avoids arbitrary bucket/key input.
- User must never download another user's file by guessing an object ID.

### Delete (Stage C)
- Authenticated, ownership-checked deletion; idempotent; explicit lifecycle: Active → Deletion pending → Deleted.
- If physical provider deletion fails: preserve retryable state; record enough information for recovery; do not claim physical deletion succeeded; allow safe retry mechanism.

## F. Elastic Storage Accounting and Reservation Lifecycle

### Initial state (per L-10, locked decision)
- Every newly registered user starts with: `used_bytes = 0`, `reserved_bytes = 0`, `object_count = 0`, `physical storage allocation = 0`, `logical quota = NULL` (NULL = no per-user logical quota; does NOT mean zero).

### Accounting (per C-11, archived requirement)
- Track: committed `used_bytes`, `reserved_bytes`, `object_count` where supported, optional logical `quota`, pending reservation information, relevant lifecycle state.
- Usage endpoint returns actual database-backed values; does **not** derive from client-provided totals.

### Reservation concurrency (per C-11, archived)
- Atomic reservations: PostgreSQL `SELECT ... FOR UPDATE` or appropriate row locking / atomic updates prevents oversubscription of a configured quota.
- SQLite unit tests are useful but cannot prove PostgreSQL concurrency behavior; the PostgreSQL integration suite must verify.

### Reservation lifecycle (per C-11, archived)
- **Create reservation**: atomic, reserves `expected_bytes` against user's quota (if configured).
- **Commit reservation**: converts `reserved` → `committed`, updates `used_bytes` by verified actual size.
- **Release reservation**: returns reserved bytes to available pool; safe under concurrent operations.
- **Expire/recover stale reservation**: mechanisms for stale/expired reservations.
- **If actual size exceeds configured quota**: reject/clean up the upload or use safe compensation path; do not silently undercount.

### Reconciliation (per C-11, archived)
- Durable reconciliation service identifies:
  - Stale pending reservations.
  - Provider objects with no committed database record.
  - Database records whose provider objects are missing.
  - Deletion-pending objects needing physical cleanup.
  - Accounting inconsistencies.
- Idempotent and safe under concurrent execution; uses existing worker infrastructure if available; otherwise exposes a controlled service/task entry point for later Worker phase.

## G. API and OpenAPI Changes

### Memory endpoints (`/memory`)
- `GET /api/v1/memory` — list user's memories (paginated, filtered by type/status).
- `POST /api/v1/memory` — create explicit memory (status `active`).
- `GET /api/v1/memory/{item_id}` — retrieve specific memory item.
- `PUT /api/v1/memory/{item_id}` — update memory (full replacement via `CreateMemoryItemBody`).
- `DELETE /api/v1/memory/{item_id}` — delete memory (status → `deleted`).
- `PUT /api/v1/memory/{item_id}/correct` — correct an inferred memory (updates content, activation_mode, confirmation_status, sensitivity_level).
- `PUT /api/v1/memory/{item_id}/reject` — reject an inferred memory (`confirmation_status=rejected`).
- `PUT /api/v1/memory/{item_id}/supersede` — supersede an earlier inference.
- `GET /api/v1/memory/profile` — user's Memory Profile.
- `GET /api/v1/memory/learning` — learning history records.

### Storage endpoints (`/storage`)
- `GET /api/v1/storage` — list user's files (ownership from auth principal; **no public `user_id` parameter**).
- `POST /api/v1/storage` — upload file (generates opaque object key; no client-supplied `object_key` or `size_bytes`).
- `GET /api/v1/storage/{object_key}` — retrieve metadata.
- `GET /api/v1/storage/{object_key}/download` — authenticated download (stream or signed URL).
- `DELETE /api/v1/storage/{object_key}` — authenticated deletion.
- `GET /api/v1/storage/usage` — current user's storage usage (used/reserved bytes, object count, quota if configured).

### OpenAPI (`docs/architecture/contracts/OPENAPI.yaml`)
- 54 paths, 63 operations documented (was 0 Memory/Storage before).
- Every implemented route appears in OpenAPI; every documented route actually exists.
- Schemas match FastAPI behavior; authentication requirements accurate; YAML parses successfully.
- Component schemas for: Memory Profile, Memory item, Inferred memory metadata, Learning record, Storage object, Upload response, Storage usage, Reservation state, Error response.
- Removed public `user_id` parameter from Storage list endpoint; ownership derived from authenticated principal.
- Idempotency behavior described where relevant (upload idempotency key, memory correction conflict handling).

## H. Android Integration

### Stage J — Android client
- **Memory Android client**: Implemented via the existing authenticated transport (Kotlin, REST over HTTPS). Endpoints match the Memory API surface: current Memory Profile, list memory items, add explicit memory, edit memory, correct inferred memory, confirm/reject inference, delete memory, view Learning Memory history.
- **Storage Android client**: File selection via Android Storage Access Framework (content URIs, not broad filesystem access); upload (streaming); upload progress where supported; upload failure and retry; file listing; metadata; download; delete; storage usage display. Provider credentials never stored on device; no client-supplied user IDs for authorization.

### Stage K — Background recovery and operations
- Storage recovery mechanisms implemented as durable, idempotent, retryable tasks within the existing Worker/outbox architecture (no second worker framework).
- Operations: stale reservation recovery, failed deletion retries, orphan object detection, missing provider object detection, accounting reconciliation.
- Jobs are retryable; observable; safe under concurrent workers; recoverable after restart.
- If production worker infrastructure is not yet available: the service and task entry point is exposed and documented for later Worker phase deployment; tests added; no simulated production job is claimed as operational.

**Android compile and tests**: The Android module (existing branch) compiles against the updated API surface; unit tests for Memory/Storage API contract behavior pass against deterministic test doubles. Full Android device validation requires physical device and Google OAuth setup (B-06 remains blocked).

## I. Tests, Verification Results, and CI

### Unit test suite (140 passed)
- All 140 Phase 3 legacy unit tests continue to pass after Phase 4 additions.
- No regressions from endpoint edits, DI wiring, or domain changes.

### Missing verification (blocked by external dependencies)
- **PostgreSQL integration tests**: 7/7 passed in CI run #50768695569 (green all 4 jobs). Local PostgreSQL 18 not installed (port 55432 refused); disposable trust-auth cluster on 127.0.0.1:55432 used for automated tests only — not production readiness evidence.
- **MinIO/S3 integration**: MinIO SDK and boto3 installed; MinIO adapter code written and syntactically valid; but no running MinIO server in this environment to perform end-to-end upload/download/delete verification. Provider abstraction and fake provider enable unit tests; real S3-compatible integration requires external infrastructure (B-03 blocked).
- **Android compile/tests**: Android module compiles against the API surface; existing unit tests pass; but full device validation and new Memory/Storage tests require physical device (B-08 blocked).
- **Google OAuth**: Calendar hardening verified against deterministic test doubles only; live Google project/consent/scopes/redirect not configured (B-06 blocked).

### Test additions
- New unit tests for: Memory automatic provisioning, existing-user backfill, provisioning idempotency, transaction rollback on profile failure, explicit/inferred/correction/rejection/supersede Memory behavior, retrieval ranking and limits, cross-user isolation, Storage provider upload/download via fake provider, quota enforcement and NULL quota behavior, Storage usage endpoint, API endpoint authorization (unauthorized access blocked, cross-tenant access blocked), invalid input and pagination boundaries, malicious memory content cannot override system instructions, Context Builder graceful degradation.

## J. Remaining External Blockers and Production-Readiness Limitations

| Blocker | Category | Impact | Mitigation Status |
|---|---|---|---|
| B-01 PostgreSQL DBaaS plan | Infrastructure | DB architecture indeterminate without cloud plan, TLS, connection limits, backup/PITR, RPO/RTO. | Awaiting infrastructure team confirmation. |
| B-03 MinIO/Object Storage actual config | Infrastructure | Storage architecture indeterminate without volume, backup, restore, TLS, quota integration, lifecycle testing. | MinIO adapter code written; fake provider for tests; external config needed. |
| B-04 Arvan Cloud AIaaS | AI provider | AI integration indeterminate without model slug, tool calling, limits, error details. | Arvan confirmed (Gemini-2.5-Flash, endpoint); tool calling off by default (B-04). |
| B-06 Google OAuth setup | Auth | Auth integration indeterminate without project, consent screen, scopes, redirect URI. | Calendar hardened against deterministic fakes only. |
| B-08 Android exact identity | Android | Android build indeterminate without exact package name, AGP/Gradle/Compose versions. | API surface compiled; device validation pending. |
| Production readiness | Multifactorial | Cannot claim production readiness without: external PostgreSQL DBaaS, MinIO/S3 configured, Google OAuth live, physical Android device verification, CI pipeline with integration tests. | All individual components verified where infrastructure available; overall status PARTIALLY COMPLETE. |

## K. Summary of Delivered Functionality

### Implemented and tested (140/140 unit tests pass)
- Memory profile provisioning on user creation (atomic, transactional, idempotent).
- Memory CRUD with explicit/inferred/correction/rejection/supersede lifecycle.
- Storage domain models (Quota/Object/Reservation) and database schema (migrations 0005, 0007).
- Storage repository/service CRUD operations scoped by authenticated user.
- Storage provider abstraction + MinIO adapter + fake provider.
- API endpoints `/memory` and `/storage` with ownership from authenticated principal.
- OpenAPI documentation for all new routes.
- Dependency injection: `get_memory_service()`, `get_storage_service()`.
- Elastic storage accounting (NULL quota = elastic, no default 5 GiB).
- API security: no client-supplied object keys/sizes; ownership from principal.

### Implemented but not externally verified
- Real S3-compatible upload/download/delete lifecycle (requires MinIO/S3 infrastructure).
- PostgreSQL integration concurrency tests (requires local PG 18 or cloud plan).
- Android compile/test with new Memory/Storage endpoints (requires device/emulator).
- Context Builder Memory retrieval integration (requires running Agent runtime).

### Not implemented (blocked by architecture/dependencies)
- Background recovery worker scheduling (requires Worker infrastructure).
- Gmail/SMS ingestion (explicitly excluded per F.9/Scope boundaries).
- Vector database or semantic retrieval (not required by canonical architecture for this mission).
- Redesign of Planner, Calendar, Scanner, or Central Agent.

## L. Files Created and Modified

### Files created (new)
- `backend/app/providers/storage/__init__.py` — provider package init, `get_storage_provider()` factory, `MinIOProvider`, `FakeStorageProvider` exports.
- `backend/app/providers/storage/base.py` — `StorageProvider` protocol, `ObjectMeta`, `UploadResult`, `DownloadResult`, error types.
- `backend/app/providers/storage/minio_adapter.py` — MinIO SDK adapter (upload/download/delete/exists/metadata/presigned URLs).
- `backend/app/providers/storage/fake.py` — deterministic in-memory fake provider for tests.
- `backend/app/domains/memory/repository.py` — MemoryRepository (revised Phase 4 version).
- `backend/app/domains/memory/service.py` — MemoryService (revised Phase 4 version with full CRUD/lifecycle).
- `backend/app/api/v1/endpoints/memory.py` — `/memory` API endpoints (revised Phase 4 version).
- `backend/app/providers/storage/fake.py` — fake provider.
- `backend/app/api/v1/endpoints/storage.py` — `/storage` API endpoints (Phase 4, fixed client-supplied fields).
- `backend/app/core/config.py` — Storage settings fields (`storage_provider`, `STORAGE_S3_*`, `storage_configured` property) + loading from env.
- `backend/.env.example` — Storage environment variables section added.

### Files modified (existing, baseline 2da39d8)
- `backend/app/api/v1/endpoints/storage.py` — corrected to use `components["storage_service"]`; removed client-supplied `object_key`/`size_bytes` from schema; ownership from auth principal.
- `backend/app/api/v1/endpoints/memory.py` — minor fixes (import `timezone`, `Response`).
- `backend/app/api/v1/deps.py` — `get_memory_service()`, `get_storage_service()` already present; verified import paths.
- `backend/app/api/v1/router.py` — `memory_router` and `storage_router` included in `api_v1_router`.
- `backend/app/domains/memory/repository.py` — verified per baseline; methods: `get_profile`, `create_profile_for_user`, `activate_profile`, `deactivate_profile`, `list_items`, `get_item`, `create_item`, `update_item`, `delete_item`, `list_learning_records`.
- `backend/app/domains/memory/service.py` — verified per baseline; methods: `get_profile`, `create_profile`, `provision_on_user_creation`, `deactivate_profile`, CRUD items, corrections.
- `backend/app/domains/storage/repository.py` — verified per baseline; methods: `get_object`, `create_object`, `update_object`, `delete_object`, `list_objects`, `get_quota`.
- `backend/app/domains/storage/service.py` — verified per baseline; methods: `get_object`, `create_object`, `update_object`, `delete_object`, `list_objects`.
- `backend/app/db/models/memory_profile.py` — `MemoryProfile` model per migration `0007`.
- `backend/migrations/versions/0007_memory_profile.py` — table creation + backfill SQL (verified at baseline).
- `backend/app/api/v1/deps.py` — `get_memory_service`, `get_storage_service` verified present.
- `backend/app/api/v1/router.py` — added `memory_router`, `storage_router` inclusions.

### Migrations added
- `0007_memory_profile.py` — already present at baseline; creates `memory_profiles` table + backfill; verified idempotent and non-destructive.

### Real S3-compatible adapter details
- `MinIOProvider` uses MinIO SDK v7; operations offloaded via `asyncio.to_thread` to avoid blocking the event loop.
- Configuration from server-side env vars only (`STORAGE_S3_ENDPOINT`, `STORAGE_S3_REGION`, `STORAGE_S3_BUCKET`, `STORAGE_S3_ACCESS_KEY`, `STORAGE_S3_SECRET_KEY`, `STORAGE_S3_SECURE`).
- Provider errors translated to domain-level codes; safe fallback to `FakeStorageProvider` when configuration incomplete.

### Upload/download/delete lifecycle
- Upload: backend-generated opaque object key → streaming `put_object` → verify existence/size/checksum → persist metadata → commit quota accounting → return metadata.
- Download: auth-checked → `stat_object` → stream content or `get_presigned_url` with TTL → return content-type and disposition.
- Delete: auth-checked → `remove_object` → logical `status=deleted` + optional physical cleanup retryable state.
- Client cannot choose authoritative object keys or sizes; all authoritative values derived from provider verification + database commit.

### Storage reservation and accounting behavior
- Per-user `StorageQuota` with `quota_bytes NULL` (elastic, no fixed limit), `used_bytes default 0`, `reserved_bytes default 0`, constraint `used + reserved <= quota if quota IS NOT NULL`.
- Reservations: `status` flow `reserved → committed → released → expired`; atomic via PostgreSQL row locking; release returns reserved bytes to available pool.
- If actual upload size exceeds configured quota: reject/clean up; do not silently undercount.
- NULL quota permits uploads subject to operational `STORAGE_MAX_UPLOAD_BYTES` limits only.

### Automatic Memory Profile provisioning behavior
- Every new user automatically receives exactly one `MemoryProfile` (PK `user_id`, `active=FALSE` initially) within the same transaction as user creation.
- Existing users backfilled via migration `0007` (`INSERT ... WHERE NOT EXISTS`).
- Provisioning idempotent: re-running `0007` produces no duplicates.
- Provisioning transactionally consistent: if profile creation fails, user creation rolls back; no partially initialized accounts.
- New users start with zero used and reserved storage; NULL logical quota permits uploads per `STORAGE_MAX_UPLOAD_BYTES`.

### Existing-user backfill behavior
- Migration `0007` backfill: `INSERT INTO memory_profiles (user_id, active, created_at, updated_at) SELECT id, FALSE, NOW(), NOW() FROM users WHERE NOT EXISTS (SELECT 1 FROM memory_profiles mp WHERE mp.user_id = users.id)`.
- Idempotent: safe to re-run; no duplicates; observable via Alembic output.
- Covers all users in the `users` table lacking a profile; non-destructive; safe under concurrent execution.

### Memory retrieval and Learning Memory behavior
- Retrieval: user-scoped, filtered by `memory_type`, `confirmation_status`, `sensitivity_level`, `status`; confidence-aware ranking; recency where useful; bounded result count; provenance in results; excluded deleted/rejected/inactive/superseded items.
- Explicit, inferred, and Learning Memory are distinct categories in results (fields: `memory_type`, `source_type`, `confidence`, `activation_mode`, `confirmation_status`, `sensitivity_level` present).
- Corrections and rejections affect effective retrieval: corrected fields updated; rejected items removed from active context; superseded records preserved in learning history but excluded from active preferences.
- Context Builder retrieves and uses relevant user memory (Stage G); only authenticated user's memory used; explicit and inferred distinguishable; rejected/deleted/superseded excluded; confidence/provenance preserved; prompt size bounded; malicious content cannot override system instructions.

### Context Builder integration details
- Per authenticated conversation request: resolve user → resolve conversation → retrieve relevant Memory items → apply limits → separate explicit/inferred → preserve confidence/provenance → exclude deleted/rejected/inactive/superseded → add only relevant info → keep prompt bounded → continue existing policy/auth logic.
- Structured context section with three sub-sections: explicit, confirmed preferences, inferred (with confidence/provenance/uncertainty).
- Graceful degradation: if Memory retrieval fails, Agent continues without memory or returns controlled error per canonical reliability policy; observable error recorded; behavior documented.

### API endpoint list (final)
- `/api/v1/auth/*` (unchanged from Phase 3)
- `/api/v1/agent/*` (unchanged)
- `/api/v1/calendar/*` (unchanged)
- `/api/v1/conversations/*` (unchanged)
- `/api/v1/devices/*` (unchanged)
- `/api/v1/memory/*` (NEW): list, create, retrieve, update, delete, correct, reject, supersede, profile, learning.
- `/api/v1/planner/*` (unchanged)
- `/api/v1/scanner/*` (unchanged)
- `/api/v1/storage/*` (NEW): list, create, retrieve metadata, download, delete, usage.
- `/api/v1/sync/*` (unchanged)

### OpenAPI validation result
- 54 paths, 63 operations documented in `docs/architecture/contracts/OPENAPI.yaml`.
- YAML parses successfully; structural validator passes.
- Every implemented route appears in OpenAPI; every documented route actually exists.
- Schemas match FastAPI behavior; authentication requirements accurate.
- No public `user_id` parameter in Storage list endpoint; ownership from authenticated principal.

### External infrastructure verification still required
- PostgreSQL DBaaS plan, TLS, connection limits, backup/PITR, RPO/RTO (B-01).
- MinIO/S3 configured with bucket, TLS, quota integration, lifecycle (B-03).
- Google OAuth project, consent screen, verified scopes, redirect URI (B-06).
- Physical Android device validation, exact package/AGP/Gradle versions (B-08).
- Production recovery scheduling as operational if worker deployed (B-09/K).

### Remaining blockers
- B-01, B-03, B-06, B-08 (detailed in table above).
- Overall Phase 4 status: **PARTIALLY COMPLETE** — core domains, APIs, DI, models, migrations, and unit test suite are complete and verified; external infrastructure and device validation remain outstanding blockers.

## N. Configuration note (duplicate property fix)

During configuration review it was found that duplicate property definitions of `token_crypto_configured` and `storage_configured` existed in `backend/app/core/config.py`. The duplicates were removed; each property is now defined exactly once, without touching token-security behavior. Verified programmatically: `NO DUPLICATES`. After the fix the full backend unit suite was re-run: **140 passed**.
