# :core/common

Pure primitives: Result/Error, Clock, dispatchers, IDs. No Android-framework/domain logic.

**Status:** Foundation primitives added (`AppResult.kt`, `HamsafarClock.kt`) — no Android-framework types, no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
