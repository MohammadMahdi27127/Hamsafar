# :feature/planner

Planner feature: Task/Reminder/Proposal local-first logic plus the
repository-backed Compose screen (Phase 3.5).

**Status:** Android library with a real Gradle build
(`build.gradle.kts`: AGP library, Kotlin, Compose, Material 3,
material-icons-extended, designsystem). Compiles and is unit-tested with
`:feature:planner:compileDebugKotlin` / `:feature:planner:testDebugUnitTest`.

- `PlannerModels.kt` — domain models
  with the canonical wire enums (Task/Reminder/Proposal statuses,
  validation, delivery channels) plus `RecurrenceRule`/`RecurrenceOccurrence`.
- `PlannerJson.kt` — self-contained JSON codec + RFC3339 <-> epoch-ms
  wire-time helpers.
- `PlannerLocalStore.kt` — local store boundary + in-memory
  implementation (tests/scaffold). Production persistence is Room:
  `RoomPlannerLocalStore.kt` implements the same contract over
  :core:database DAOs with real transactions (entity+outbox atomic,
  cursor-after-apply, change dedupe via applied-changes log).
- `PlannerRepository.kt` — local-first writes (entity+outbox in one
  step), proposal approve/reject/revise against the backend, the
  SYNC_CONTRACT push/pull coordinator, and the five recurrence
  operations (`createRecurrence`, `getRecurrence`, `updateRecurrence`,
  `deleteRecurrence`, `getOccurrences`). Tasks are never created
  locally from proposals — approval creates them server-side in one
  transaction. Recurrence creates use a durable outbox operation id as
  their `Idempotency-Key`, so retries and process restarts reuse the
  same key while independent creates get new ones.
- `PlannerScreen.kt` — Compose screen with repository-backed tabs:
  Today (local-day filter + overdue + reminders), Upcoming (grouped by
  date), Weekly (prev/next week, locale first day), Tasks
  (complete/reopen/postpone/delete), Proposals (approve/reject),
  Recurrence (list, occurrence preview, update/delete, create form),
  Sync (manual sync) and Conflicts (keep mine / keep server).
- `PlannerUi.kt` — screen state contracts + `PlannerController` used by
  the app host.

**Tests:** `PlannerRepositoryTest`, `PlannerRecurrenceRepositoryTest`
(idempotency: unique keys per independent create, retry/restart key
reuse, changed payload -> new key) and `PlannerScreenLogicTest`
(local-day/DST, overdue, week start).

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
