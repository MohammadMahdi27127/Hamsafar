# :core/database

Room database boundary: shared entities/DAOs/migrations.

**Status (Phase 5 audit):** Planner schema implemented as sources —
`src/main/kotlin/PlannerRoom.kt` (entities for tasks/reminders/
proposals/items/outbox/conflicts/applied-changes/cursor, DAOs,
`HamsafarDatabase` v1). The feature-side adapter
`RoomPlannerLocalStore` (in :feature/planner) implements the planner
store contract over these DAOs with real Room transactions.

**BLOCKED/TBD (B-08):** no Gradle module build file exists anywhere in
android/ yet. Compiling this code requires the architect-finalized
Version Catalog entries for `androidx.room:room-runtime` and the Room
compiler (KSP) plus the namespace/applicationId decision — no version
is invented here. Schema export (`room.schemaLocation`) is likewise
deferred to that decision; production schema changes must use Room
`Migration`s, never destructive fallback.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
