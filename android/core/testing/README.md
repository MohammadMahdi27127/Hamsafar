# :core/testing

Test-only fakes/factories (Fake Clock, test dispatchers). Test dependency only.

**Status:** Foundation fake added (`FakeHamsafarClock.kt`) — test-only, no production use, no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
