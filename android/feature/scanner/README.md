# :feature/scanner

Scanner feature (Phase 7, Appendix B): device-local inspection
collectors, finding rules, offline-first local store + sync, and the
Android `LocalToolExecutor`s behind the Central Agent's `scanner.*`
tools. Scanner is a capability of the Central Agent — there is no
Scanner agent, and the backend never inspects the device.

**Status:** Phase 7 MVP sources implemented (no Gradle build run —
architect performs build validation).

| File | Role |
|---|---|
| `ScannerModels.kt` | Report/finding/coverage models; local-only vs synced tiers |
| `ScannerCollectors.kt` | Collector interfaces (one Android surface each) |
| `AndroidScannerCollectors.kt` | Build/ActivityManager/StatFs/PackageManager/UsageStats/MediaStore impls |
| `ScannerFindingFactory.kt` | Pure, conservative finding rules (aggregates only) |
| `ScannerRepository.kt` | Scan lifecycle (queue/run/cancel), local store, sync outbox |
| `ScannerJson.kt` | Sync payloads (synced fields only — no local-only leakage) |
| `ScannerLocalTools.kt` | `scanner.*` LocalToolExecutors for `:core:tool-runtime` |

**Permissions (honest states, B.4/B.11):** device/memory/storage/app
inventory need no special permission (package list is
platform-visibility-filtered). Usage stats need the user-enabled
Usage Access app-op → otherwise `permission_required`. File
discovery uses MediaStore within the permitted scope only —
**All-Files-Access is never requested in Phase 7**. Unavailable data
is reported as unknown/unavailable, never as zero/clean.

**Safety:** read-only. No uninstall/delete tool is registered in
Phase 7 (destructive remediation stays disabled until per-item
confirmation + local re-validation exist and are verified).

**Persistence note:** `ScannerLocalStore` is the boundary;
`InMemoryScannerLocalStore` is the test/reference implementation.
The production store is `RoomScannerLocalStore` in this module,
backed by the Scanner entities/DAO and the v1→v2 migration
(`MIGRATION_1_2_SCANNER`) in `:core:database` (`ScannerRoom.kt`).
It persists sessions, jobs, findings, permission states, the
local-only UI snapshot and the durable sync outbox, all
owner-key-scoped (account isolation). No destructive fallback.

**Phase 7 completion additions:**
- **Canonical `recommendation` field** (Appendix B.6): the former
  `remediation` name was a synonym for the same versioned
  suggested-action guidance; execution requests remain the separate
  `ScannerActionRequest` concept. Renamed consistently in backend,
  DATA_DICTIONARY, OPENAPI, Android models and migration 0004.
- **`partial` status** is canonical for degraded scans (never
  reported as `completed`).
- **Required `device_id`**: the backend requires a valid registered
  device. Scans may run before registration; results stay local and
  sync is deferred via `enqueueDeferredSyncs()` — null/fabricated
  ids are never sent.
- **WorkManager** (`ScannerWork.kt`): one unique scan job per
  session + one sync-flush job; persisted job state/progress,
  cooperative cancellation (`isStopped`), exponential-backoff
  retry, resume of interrupted (process-death) sessions with
  deterministic finding/outbox ids (idempotent, no duplicates).
  Register `ScannerWorkerFactory` in the composition root
  (`Configuration.Provider`, deferred DI).
- **Compose UI** (`ScannerUi.kt` + `ScannerUiModels.kt`): B.12
  sections Overview/Device/Apps/Permissions/Storage/Findings/
  Access Management, each distinguishing Loading/Empty/Success/
  Partial/Permission Required/Unsupported/Error. No security
  score; no destructive actions. Hosted via `:app`
  TopLevelNavigator when the deferred NavHost lands.
- **Permission honesty:** collectors re-check the real OS
  permission/app-op on every execution; persisted permission
  states are observation records only, never trusted as cache.

**Architecture:** Appendix D §D.2 + B-08 decision: namespace/package `app.hamsafar.android`; versions in `gradle/libs.versions.toml`. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
