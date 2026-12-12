# :feature/planner

Planner feature: Task/Reminder/Proposal local-first logic (Phase 5).

**Status (Phase 5):** pure-Kotlin implementation over the existing
core boundaries — no Gradle build file yet (B-08: namespace/library
versions still blocked; do not run Gradle until the architect
finalizes them).

- `PlannerModels.kt` — domain models with the canonical wire enums
  (Task/Reminder/Proposal statuses, validation, delivery channels).
- `PlannerJson.kt` — self-contained JSON codec + RFC3339 <-> epoch-ms
  wire-time helpers (no serialization dependency exists yet; swap
  behind the same two functions when the Version Catalog lands).
- `PlannerLocalStore.kt` — local store boundary + in-memory
  implementation (tests/scaffold). Production persistence is Room:
  `RoomPlannerLocalStore.kt` implements the same contract over
  :core:database DAOs with real transactions (entity+outbox atomic,
  cursor-after-apply, change dedupe via applied-changes log).
- `PlannerRepository.kt` — local-first writes (entity+outbox in one
  step), proposal approve/reject/revise against the backend, and the
  SYNC_CONTRACT push/pull coordinator (stable operation ids, explicit
  conflict surfacing, cursor advanced only after a page is applied).
  Tasks are never created locally from proposals — approval creates
  them server-side in one transaction and the response is applied.
- `PlannerUi.kt` — screen state contracts + controller (Compose
  screens arrive with the designsystem; states already expose
  editable proposal items and explicit conflict choices).

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
