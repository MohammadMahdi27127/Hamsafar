# :app

Application/composition root boundary (Architecture Appendix D §D.2.1): Application class, main Activity, DI composition root, top-level navigation graph, Worker registration. No business logic here.

**Status:** Foundation source boundary added (`src/main/kotlin/HamsafarApplication.kt`, `MainActivity.kt`, `HamsafarAppContainer.kt`, `TopLevelNavigator.kt`) — no DI graph, navigation graph, or feature wiring yet; no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.
