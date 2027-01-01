# Phase 5 Device Capabilities — Closure Report

**Repository:** `MohammadMahdi27127/Hamsafar`
**Branch:** `main`
**Checkpoint:** `3ceae1b76f005e8638a136bed268fc0b6a529ebf` (Phase 4, "add AGENT 15")
**Status:** `PHASE 5 CODE COMPLETE – OPERATIONAL VALIDATION BLOCKED`
**Changes:** uncommitted working-tree edits only; do not commit or push without explicit authorization.

This report closes the Phase 5 workstream for **device capability synchronization**
(Phases 5.1–5.4 audits and 5.5–5.11 remediation). It deliberately carries a
distinct filename from `PHASE5_FINAL_REPORT.md`, which belongs to the earlier
roadmap's Phase 5 (worker infrastructure).

---

## 1. Implemented fixes (uncommitted)

### 1.1 PostgreSQL JSONB canonicalization (5.5)

- `backend/app/db/models/agent.py` — `Device.capabilities` now follows the
  canonical cross-database convention `JSON().with_variant(JSONB(), "postgresql")`
  (same as every other JSON payload column; established by migration
  `0002_sync_identity_jsonb_checks`).
- `backend/migrations/versions/0019_device_capabilities_jsonb.py` (new) —
  forward migration after `0018`: on PostgreSQL
  `ALTER TABLE devices ALTER COLUMN capabilities TYPE JSONB USING capabilities::jsonb`
  (lossless, NULL-preserving); no-op on SQLite; downgrade converts back to
  `JSON` so rollback keeps stored data. `capabilities_observed_at` untouched.
- `docs/architecture/contracts/DATA_DICTIONARY.md` — `devices` now documents
  `` `capabilities JSONB Y` `` and `` `capabilities_observed_at Y` ``, which the
  PostgreSQL parity parser resolves exactly (`jsonb` / `timestamp with time zone`,
  both nullable).

### 1.2 Permission/capability denial conversational recovery (5.6)

- `backend/app/agent/run_state.py` — `policy_evaluation → processing_tool_result`
  is now a legal transition.
- `backend/app/agent/orchestrator.py` — the DENY branch distinguishes:
  - **recoverable** (all denial reasons are `capability_denied`,
    `capability_unsupported`, `missing_permission` or `permissions_unknown`):
    the invocation becomes terminal `denied` with a specific error code
    (`PERMISSION_DENIED` / `UNSUPPORTED_CAPABILITY` / `PERMISSION_REQUIRED`),
    nothing is dispatched, and the denial is fed back to the Central Agent as a
    failed tool result so it can explain the situation conversationally;
  - **hard deny** (any other reason, or a repeated call of a tool the run
    already answered): unchanged `POLICY_DENIED` terminal `blocked` behavior.
  - Re-attempt protection: an already-`denied` invocation (same tool + input)
    or any prior recoverable denial of the same tool in the run falls back to
    the hard-deny path; history lookup failures fail closed.

### 1.3 Dead SMS monitoring code removal (5.9)

- `android/feature/sms/.../SmsTools.kt` **deleted** (11 unreachable executors).
  Reference audit: no instantiation, no DI/Hilt/Koin registration, no
  reflection, no R8/ProGuard rules, no tests, no manifest/gradle references;
  the backend counterpart names are backend-executed and independent.
- `SmsRuleCodec.kt` — stale doc references to `SmsTools` updated.
- `SMS_INTELLIGENCE_ARCHITECTURE_PLAN.md` — file-list entry replaced with the
  active `SmsReadTools.kt`.

---

## 2. Verification

### Backend (exact commands)

```
python -m pytest tests/unit/test_agent_runtime.py tests/unit/test_device_action_e2e.py \
  tests/unit/test_device_capabilities.py tests/unit/test_policy_denial_recovery.py \
  tests/unit/test_pending_confirmation_recovery.py tests/unit/test_agent_run_idempotency.py \
  tests/unit/test_confirmation_atomic_decision.py tests/unit/test_scanner.py \
  tests/unit/test_sms_read_tools.py tests/integration/test_migrations.py \
  tests/contract/test_agent_device_contract.py tests/contract/test_openapi_drift_validator.py -q
-> 126 passed, 1 skipped (PostgreSQL fixture: HAMSAFAR_TEST_POSTGRES_URL not set)
python -m alembic heads -> 0019_device_capabilities_jsonb (head)
```

### Android (exact commands)

```
./gradlew :app:test :core:tool-runtime:test :feature:sms:test :feature:scanner:test \
  :app:compileDebugKotlin :app:assembleDebug --no-daemon
-> BUILD SUCCESSFUL (app 47, tool-runtime 13, sms 5x, scanner 54 tests; 0 failures)
```

### Database validation distinction

- SQLite migration chain (upgrade head / downgrade base / re-upgrade),
  including 0019: **verified** (`tests/integration/test_migrations.py`).
- PostgreSQL test-database parity/migration run: **BLOCKED: NO POSTGRESQL TEST
  DATABASE** (`HAMSAFAR_TEST_POSTGRES_URL` unavailable).
- Production database revision/schema: **BLOCKED: NO AUTHORIZED PRODUCTION
  DATABASE ACCESS** (no linked environment, no configured connection; nothing
  guessed, no credentials sought).

### Physical device validation

- **BLOCKED: NO CONNECTED ANDROID DEVICE** (`adb devices` empty). No
  device-validation claim is made. Automated Android tests are not substitutes
  for physical validation.

---

## 3. Deployment order (operator checklist — not executed here)

1. Confirm backup/rollback readiness.
2. Apply migrations through the authorized procedure: `alembic upgrade head`
   (`0018` then `0019`). Old backend + new migration is safe; **new backend
   without `0018` is not** (the model reads the new columns on every auth).
3. Verify schema: `SELECT version_num FROM alembic_version;` and
   `SELECT column_name, data_type, is_nullable FROM information_schema.columns
   WHERE table_name='devices' AND column_name LIKE 'capabilities%';`
   (expect `jsonb` / `timestamp with time zone`, `YES`).
4. Deploy the compatible backend; verify health and
   `POST /api/v1/devices/{id}/capabilities`.
5. Distribute the compatible Android build and confirm capability reports.
6. Rollback note: `downgrade 0019` converts back to `json` and preserves
   values; `downgrade 0018` **drops both columns and their stored values**
   (not lossless).

---

## 4. Remaining blockers

- No authorized production database access (operational verification pending).
- No connected Android device (physical validation pending).
- No PostgreSQL test environment for the parity gate (SQLite + static checks passed).
- Device clock skew: strict `observed_at` staleness comparison can reject valid
  reports after a device clock rollback; recommended (not yet implemented) fix
  is a persisted monotonic client timestamp (`max(now, last + 1ms)`).
