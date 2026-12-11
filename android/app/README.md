# :app

Application/composition root boundary (Architecture Appendix D §D.2.1): Application class, main Activity, DI composition root, top-level navigation graph, Worker registration. No business logic here.

**Status:** Foundation source boundary added (`src/main/kotlin/HamsafarApplication.kt`, `MainActivity.kt`, `HamsafarAppContainer.kt`, `TopLevelNavigator.kt`) — no DI graph, navigation graph, or feature wiring yet; no build file.

**BLOCKED/TBD:** applicationId/namespace and all plugin/dependency versions are unresolved (F.12 #5). No `build.gradle.kts`, manifest package, or version was invented in this task.
