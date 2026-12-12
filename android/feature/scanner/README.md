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
`InMemoryScannerLocalStore` is the Phase 7 reference implementation.
The Room-backed store in `:core:database` lands with B-08 build
validation (entities mirror these models).

**Architecture:** Appendix D §D.2 + B-08 decision: namespace/package `app.hamsafar.android`; versions in `gradle/libs.versions.toml`. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
