# :core/network

Retrofit/OkHttp boundary: transport DTOs, auth interceptor, error mapping, SSE transport. No endpoints called.

**Status:** Foundation transport boundary added (`ApiTransport.kt`) — interface only, no Retrofit/OkHttp implementation, no connections, no build file.

**BLOCKED/TBD:** Gradle module build file intentionally not created with invented plugin/Kotlin/AGP/Compose versions or namespace/applicationId (F.12 #5 / B-08). Add `build.gradle.kts` only after the architect finalizes namespace and versions in the Version Catalog.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
