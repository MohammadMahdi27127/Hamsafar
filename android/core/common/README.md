# :core/common

Pure primitives: Result/Error, Clock, dispatchers, IDs. No Android-framework/domain logic.

**Status:** Foundation primitives added (`AppResult.kt`, `HamsafarClock.kt`) — no Android-framework types, no build file.

**BLOCKED/TBD:** Gradle module build file intentionally not created with invented plugin/Kotlin/AGP/Compose versions or namespace/applicationId (F.12 #5 / B-08). Add `build.gradle.kts` only after the architect finalizes namespace and versions in the Version Catalog.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
