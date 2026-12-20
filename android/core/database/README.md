# :core:database

Room database: shared entities, DAOs, and explicit migrations (`HamsafarDatabase`
version 7 in `PlannerRoom.kt`), covering Planner, Scanner, Calendar, and
conversation history. Schema export is configured under `schemas/`; production
schema changes use explicit versioned migrations, never destructive fallback.

**B-08 approved:** namespace/package `app.hamsafar.android`; versions in
`gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core
never depends on Feature; Features never depend on each other directly.
