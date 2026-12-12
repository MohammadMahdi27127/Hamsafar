# :core/database

Room database boundary: shared entities/DAOs/migrations.

**Status (Phase 5 audit):** Planner schema implemented as sources —
`src/main/kotlin/PlannerRoom.kt` (entities for tasks/reminders/
proposals/items/outbox/conflicts/applied-changes/cursor, DAOs,
`HamsafarDatabase` v1). The feature-side adapter
`RoomPlannerLocalStore` (in :feature/planner) implements the planner
store contract over these DAOs with real Room transactions.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present. Schema export is configured (`room.schemaLocation` → `schemas/`); production schema changes use explicit versioned Room `Migration`s, never destructive fallback.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
