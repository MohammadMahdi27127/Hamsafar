# :core/network

Retrofit/OkHttp boundary: transport DTOs, auth interceptor, error mapping, SSE transport. No endpoints called.

**Status:** Foundation transport boundary added (`ApiTransport.kt`) — interface only, no Retrofit/OkHttp implementation, no connections, no build file.

**B-08 approved (architect decision):** namespace/package finalized under `app.hamsafar.android`; versions in `gradle/libs.versions.toml`; module build file present.

**Architecture:** Appendix D §D.2. Dependency rule: Feature -> Core only; Core never depends on Feature; Features never depend on each other directly.
